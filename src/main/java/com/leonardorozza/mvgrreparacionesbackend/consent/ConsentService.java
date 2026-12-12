package com.leonardorozza.mvgrreparacionesbackend.consent;

import com.leonardorozza.mvgrreparacionesbackend.consent.ConsentDtos.AcceptanceView;
import com.leonardorozza.mvgrreparacionesbackend.consent.ConsentDtos.DocumentView;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ConflictException;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ResourceNotFoundException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Legal consent rules. While nothing is published every operation is a no-op, so the application
 * behaves exactly as it did before the module existed.
 */
@Service
public class ConsentService {
    public static final String OUTDATED = "DOCUMENTOS_LEGALES_DESACTUALIZADOS";
    private static final String OUTDATED_MESSAGE =
            "Los documentos legales cambiaron. Volvé a leerlos y aceptá las versiones vigentes.";

    private final ConsentDocumentRepository documents;
    private final ConsentAcceptanceRepository acceptances;
    private final Clock clock;

    ConsentService(ConsentDocumentRepository documents, ConsentAcceptanceRepository acceptances, Clock clock) {
        this.documents = documents;
        this.acceptances = acceptances;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<DocumentView> current() {
        return documents.current().stream().map(ConsentService::view).toList();
    }

    @Transactional(readOnly = true)
    public DocumentView document(long id) {
        return documents.published(id).map(ConsentService::view)
                .orElseThrow(() -> new ResourceNotFoundException("Documento legal no encontrado."));
    }

    @Transactional(readOnly = true)
    public List<DocumentView> pending(long userId) {
        var current = documents.current();
        if (current.isEmpty()) return List.of();
        var accepted = Set.copyOf(acceptances.acceptedDocuments(userId, current.stream().map(ConsentDocument::getId).toList()));
        return current.stream().filter(document -> !accepted.contains(document.getId())).map(ConsentService::view).toList();
    }

    @Transactional(readOnly = true)
    public List<AcceptanceView> history(long userId) {
        return acceptances.findByUserIdOrderByAceptadoEnDescIdDesc(userId).stream().map(this::view).toList();
    }

    /** Re-acceptance of current documents; already accepted ones are kept as they are (idempotent). */
    @Transactional
    public List<AcceptanceView> accept(long userId, long tallerId, List<Long> requested, ClientEvidence evidence) {
        Set<Long> ids = new HashSet<>(requested);
        if (!currentIds().containsAll(ids)) throw outdated();
        insert(userId, tallerId, ids, "REACEPTACION", evidence);
        return acceptances.findByUserIdOrderByAceptadoEnDescIdDesc(userId).stream()
                .filter(row -> ids.contains(row.getDocumentId())).map(this::view).toList();
    }

    /**
     * Registration check, before any account row exists: when documents are published the request must
     * list exactly all of them. Returns the ids to record, empty when nothing is published.
     */
    @Transactional(propagation = Propagation.MANDATORY, readOnly = true)
    public Set<Long> requiredAtRegistration(List<Long> accepted) {
        Set<Long> current = currentIds();
        if (current.isEmpty()) return Set.of();
        if (accepted == null || !current.equals(new HashSet<>(accepted))) throw outdated();
        return current;
    }

    /** Must run inside the account transaction so an account never exists without its evidence. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void recordRegistration(long userId, long tallerId, Set<Long> ids, ClientEvidence evidence) {
        insert(userId, tallerId, ids, "REGISTRO", evidence);
    }

    private void insert(long userId, long tallerId, Set<Long> ids, String context, ClientEvidence evidence) {
        if (ids.isEmpty()) return;
        var existing = Set.copyOf(acceptances.acceptedDocuments(userId, ids));
        var now = clock.instant();
        for (long id : ids) {
            if (!existing.contains(id)) acceptances.save(new ConsentAcceptance(userId, tallerId, id, now, context, evidence));
        }
        acceptances.flush();
    }

    private Set<Long> currentIds() {
        return documents.current().stream().map(ConsentDocument::getId).collect(Collectors.toSet());
    }

    private static DocumentView view(ConsentDocument d) {
        return new DocumentView(d.getId(), d.getTipo(), d.getVersion(), d.getTitulo(), d.getSha256(), d.getPublicadoEn(), d.getContenido());
    }

    private AcceptanceView view(ConsentAcceptance a) {
        var d = documents.getReferenceById(a.getDocumentId());
        return new AcceptanceView(a.getId(), d.getId(), d.getTipo(), d.getVersion(), d.getTitulo(), d.getSha256(),
                a.getContexto(), a.getAceptadoEn());
    }

    private static ConflictException outdated() {
        return new ConflictException(OUTDATED, OUTDATED_MESSAGE);
    }
}
