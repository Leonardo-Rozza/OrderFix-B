package com.leonardorozza.mvgrreparacionesbackend.photos;

import com.leonardorozza.mvgrreparacionesbackend.observability.HiddenFailure;
import com.leonardorozza.mvgrreparacionesbackend.config.security.AuthenticatedUserPrincipal;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.EstadoReparacion;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.MomentoFoto;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.UserRole;
import com.leonardorozza.mvgrreparacionesbackend.photos.storage.PrivatePhotoStorage;
import com.leonardorozza.mvgrreparacionesbackend.photos.storage.PrivatePhotoStorage.StoredAsset;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import static com.leonardorozza.mvgrreparacionesbackend.photos.PrivatePhotoDtos.*;

/**
 * Private repair photos on the application's own datasource. The attestation is a confirmation stored on the
 * photo row. Storage effects occur between, never inside, the short read-committed transactions below.
 */
public final class PrivatePhotoServiceImpl implements PrivatePhotoService {
    static final int MAX_PHOTOS_PER_REPAIR = 100;
    private static final Duration CONTINUE = Duration.ofSeconds(5);
    private static final Duration FIRST_BACKOFF = Duration.ofSeconds(60);
    private static final Duration MAX_BACKOFF = Duration.ofHours(6);
    private static final Duration FAILED_DELETION_RETRY = Duration.ofSeconds(60);
    /** The intention lifetime set by {@code create}, plus the margin that keeps the pass from arriving early. */
    private static final Duration EXPIRY_PASS = Duration.ofMinutes(15).plusSeconds(1);
    /** The single eligibility rule, shared by the pass and by the planning of the next one. */
    private static final String ELIGIBLE = "(lease_hasta IS NULL OR lease_hasta<statement_timestamp()) AND "
            + "(estado IN ('EXPIRADA','FALLIDA','LIMPIEZA_PENDIENTE') OR (estado IN ('AUTORIZADA','SUBIDA') AND expira_en<=statement_timestamp()) OR retener_hasta<=statement_timestamp())";
    private static final Pattern SHA256 = Pattern.compile("^[0-9a-f]{64}$");
    private static final Pattern MIME = Pattern.compile("^image/(jpeg|png)$");

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final PrivatePhotoStorage storage;
    private final PrivatePhotoDeletionStore deletions;
    private final long retentionSeconds;
    private CleanupCursor cleanupCursor;
    private volatile Consumer<Duration> cleanupPlanner = delay -> { };
    // Cleanup pacing, kept in memory and guarded by this instance: a restart simply looks again.
    private boolean passToEvaluate, passBroke, roundCleaned;
    private int idleRounds;
    private Duration pause = CONTINUE;

    public PrivatePhotoServiceImpl(JdbcTemplate jdbc, PlatformTransactionManager manager, PrivatePhotoStorage storage, long retentionSeconds) {
        if (retentionSeconds <= 900 || retentionSeconds > 315_360_000) throw new IllegalArgumentException("La configuración de fotos privadas es inválida.");
        this.jdbc = Objects.requireNonNull(jdbc);
        this.storage = Objects.requireNonNull(storage);
        this.retentionSeconds = retentionSeconds;
        this.deletions = new PrivatePhotoDeletionStore(jdbc);
        var template = new TransactionTemplate(Objects.requireNonNull(manager));
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        template.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        template.setTimeout(15);
        template.setReadOnly(false);
        this.transactions = template;
    }

    @Override public Requirements requirements(AuthenticatedUserPrincipal principal, long repair) {
        return tx(principal, repair, actor -> {
            lockActor(actor, false);
            lockRepair(actor, repair, false);
            return new Requirements(ATTESTATION_TEXT, new Limits(PrivatePhotoImageValidator.MAX_BYTES, PrivatePhotoImageValidator.MIME_TYPES, MAX_PHOTOS_PER_REPAIR));
        });
    }

    @Override public Result<Intention> create(AuthenticatedUserPrincipal principal, long repair, String key, Create input) {
        if (input == null) throw PrivatePhotoException.invalid();
        UUID idempotency = idempotencyKey(key);
        if (input.atestacion() == null || !input.atestacion().confirmada()) throw PrivatePhotoException.required();
        requireShape(input);
        try {
            Result<Intention> result = tx(principal, repair, actor -> {
                lockActor(actor, true);
                lockRepair(actor, repair, true);
                List<Row> replay = jdbc.query(SELECT + " WHERE taller_id=? AND idempotency_key=?", (rs, n) -> row(rs), actor.tallerId(), idempotency.toString());
                if (!replay.isEmpty()) {
                    Row row = replay.getFirst();
                    if (row.user() != actor.userId() || row.repair() != repair || !row.name().equals(input.nombre()) || !row.mime().equals(input.mimeType())
                            || row.bytes() != input.bytes() || !row.sha().equals(input.sha256()) || row.moment() != input.momento())
                        throw PrivatePhotoException.of(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUTILIZADA");
                    return new Result<>(view(row), true);
                }
                // After the replay: a retry of a creation that already succeeded still answers with it.
                requirePhotoChange(actor, repair, input.momento());
                Long count = jdbc.queryForObject("SELECT count(*) FROM public.reparacion_fotos_privadas WHERE reparacion_id=? AND taller_id=? AND estado<>'ELIMINADA'", Long.class, repair, actor.tallerId());
                if (count == null) throw PrivatePhotoException.unavailable();
                if (count >= MAX_PHOTOS_PER_REPAIR) throw PrivatePhotoException.of(HttpStatus.CONFLICT, "FOTO_LIMITE_ALCANZADO");
                UUID id = UUID.randomUUID();
                // The object identity is stored before any external side effect, including an uncertain upload ACK.
                jdbc.update("""
                        INSERT INTO public.reparacion_fotos_privadas
                        (id,reparacion_id,reparacion_original_id,taller_id,user_id,rol_wire,nombre,mime_type,bytes,sha256,momento,
                         estado,expira_en,retener_hasta,object_key,idempotency_key,atestacion_confirmada_en)
                        VALUES(?,?,?,?,?,?,?,?,?,?,?,'AUTORIZADA',statement_timestamp()+interval '15 minutes',
                               statement_timestamp()+?*interval '1 second',?,?,statement_timestamp())
                        """, id, repair, repair, actor.tallerId(), actor.userId(), actor.role().name(), input.nombre(), input.mimeType(), input.bytes(),
                        input.sha256(), input.momento().name(), retentionSeconds, "ordenfix-private/" + id, idempotency.toString());
                jdbc.execute("SET CONSTRAINTS ALL IMMEDIATE");
                return new Result<>(view(load(id, actor, repair, false)), false);
            });
            if (!result.reused()) planCleanup(EXPIRY_PASS);
            return result;
        } catch (DuplicateKeyException race) {
            // A concurrent actor of the same workshop used the same key.
            throw PrivatePhotoException.of(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUTILIZADA");
        }
    }

    @Override public Intention intention(AuthenticatedUserPrincipal principal, long repair, UUID id) {
        return tx(principal, repair, actor -> { lockActor(actor, false); return view(load(id, actor, repair, false)); });
    }

    @Override public Intention upload(AuthenticatedUserPrincipal principal, long repair, UUID id, String mime, byte[] bytes) {
        Lease lease = claim(principal, repair, id, true);
        Row row = lease.row();
        try {
            if (!row.mime().equals(mime)) throw PrivatePhotoException.invalid();
            PrivatePhotoImageValidator.validate(mime, bytes, row.bytes(), row.sha());
            StoredAsset asset = storage.find(row.key()).orElseGet(() -> storage.upload(row.key(), row.mime(), bytes));
            accredit(asset, row);
            byte[] actual = storage.read(asset, PrivatePhotoImageValidator.MAX_BYTES);
            PrivatePhotoImageValidator.validate(row.mime(), actual, row.bytes(), row.sha());
            return tx(principal, repair, actor -> {
                lockActor(actor, false);
                lockRepair(actor, repair, false); // lock order: repair row first, then the photo row
                Row locked = load(id, actor, repair, true);
                requireLease(locked, lease);
                requireLive(locked);
                jdbc.update("UPDATE public.reparacion_fotos_privadas SET estado='SUBIDA',asset_id=?,asset_version=?,lease_id=NULL,lease_hasta=NULL WHERE id=?",
                        asset.assetId(), asset.version(), id);
                return view(load(id, actor, repair, false));
            });
        } catch (RuntimeException failure) {
            release(principal, repair, lease);
            if (failure instanceof PrivatePhotoException typed) throw typed;
            HiddenFailure.note("Subir una foto", failure);
            throw PrivatePhotoException.unavailable();
        }
    }

    @Override public Result<Photo> finish(AuthenticatedUserPrincipal principal, long repair, UUID id) {
        Result<Photo> existing = tx(principal, repair, actor -> {
            lockActor(actor, false);
            Row row = load(id, actor, repair, false);
            requireContext(row, actor, repair, true);
            return new Result<>(row.state().equals("ASOCIADA") ? photo(row) : null, row.state().equals("ASOCIADA"));
        });
        if (existing.reused()) return existing;
        Lease lease = claim(principal, repair, id, false);
        Row row = lease.row();
        try {
            StoredAsset asset = storage.find(row.key()).orElseThrow(PrivatePhotoException::unavailable);
            accredit(asset, row);
            if (!Objects.equals(asset.assetId(), row.assetId()) || !Objects.equals(asset.version(), row.version())) throw PrivatePhotoException.unavailable();
            PrivatePhotoImageValidator.validate(row.mime(), storage.read(asset, PrivatePhotoImageValidator.MAX_BYTES), row.bytes(), row.sha());
            return tx(principal, repair, actor -> {
                lockActor(actor, false);
                lockRepair(actor, repair, false); // lock order: repair row first, then the photo row
                Row locked = load(id, actor, repair, true);
                requireLease(locked, lease);
                requireLive(locked);
                if (!locked.state().equals("SUBIDA")) throw PrivatePhotoException.unavailable();
                jdbc.update("UPDATE public.reparacion_fotos_privadas SET estado='ASOCIADA',asociada_en=statement_timestamp(),lease_id=NULL,lease_hasta=NULL WHERE id=?", id);
                return new Result<>(photo(load(id, actor, repair, false)), false);
            });
        } catch (RuntimeException failure) {
            release(principal, repair, lease);
            if (failure instanceof PrivatePhotoException typed) throw typed;
            HiddenFailure.note("Guardar una foto", failure);
            throw PrivatePhotoException.unavailable();
        }
    }

    @Override public List<Photo> photos(AuthenticatedUserPrincipal principal, long repair) {
        return tx(principal, repair, actor -> {
            lockActor(actor, false);
            var rows = jdbc.query(SELECT + " WHERE taller_id=? AND reparacion_id=? AND estado IN ('ASOCIADA','LIMPIEZA_PENDIENTE') AND asociada_en IS NOT NULL AND retener_hasta>statement_timestamp() ORDER BY asociada_en,id LIMIT 101",
                    (rs, n) -> row(rs), actor.tallerId(), repair);
            if (rows.size() > MAX_PHOTOS_PER_REPAIR) throw PrivatePhotoException.unavailable();
            return rows.stream().map(PrivatePhotoServiceImpl::photo).toList();
        });
    }

    @Override public Content content(AuthenticatedUserPrincipal principal, long repair, UUID id) {
        Row row = tx(principal, repair, actor -> { lockActor(actor, false); Row found = load(id, actor, repair, false); requireAssociated(found); return found; });
        try {
            var found = storage.find(row.key());
            if (found.isEmpty()) {
                // A deletion in progress also removes the file: only a photo that is still associated has lost it.
                tx(principal, repair, actor -> { lockActor(actor, false); requireAssociated(load(id, actor, repair, false)); return Boolean.TRUE; });
                throw PrivatePhotoException.fileMissing();
            }
            StoredAsset asset = found.get();
            accredit(asset, row);
            if (!Objects.equals(asset.assetId(), row.assetId()) || !Objects.equals(asset.version(), row.version())) throw PrivatePhotoException.unavailable();
            byte[] bytes = storage.read(asset, PrivatePhotoImageValidator.MAX_BYTES);
            PrivatePhotoImageValidator.validate(row.mime(), bytes, row.bytes(), row.sha());
            // Revocation or concurrent deletion before delivery vetoes the bytes.
            tx(principal, repair, actor -> { lockActor(actor, false); requireAssociated(load(id, actor, repair, false)); return Boolean.TRUE; });
            return new Content(row.mime(), bytes);
        } catch (RuntimeException failure) {
            if (failure instanceof PrivatePhotoException typed) throw typed;
            HiddenFailure.note("Abrir una foto", failure);
            throw PrivatePhotoException.unavailable();
        }
    }

    @Override public void delete(AuthenticatedUserPrincipal principal, long repair, UUID id) {
        DeletionWork work = tx(principal, repair, actor -> {
            deletions.admit(actor.tallerId());
            lockActor(actor, false);
            lockRepair(actor, repair, false); // lock order: repair row first, then the photo row
            Row found = load(id, actor, repair, true);
            if (found.state().equals("ELIMINADA")) return new DeletionWork(found, null);
            requirePhotoChange(actor, repair, found.moment());
            requireNoLease(found);
            if (!found.state().equals("LIMPIEZA_PENDIENTE")) jdbc.update(
                    "UPDATE public.reparacion_fotos_privadas SET estado='LIMPIEZA_PENDIENTE',lease_id=NULL,lease_hasta=NULL WHERE id=?", id);
            var target = deletions.prepare(deletionPhoto(found));
            jdbc.execute("SET CONSTRAINTS ALL IMMEDIATE");
            return new DeletionWork(found, target);
        });
        if (work.target() == null) return; // Historical ELIMINADA rows are never given invented receipts.
        try {
            Removal observation = removeObject(work);
            tx(principal, repair, actor -> {
                deletions.admit(actor.tallerId());
                lockActor(actor, false);
                completeDeletion(work.row(), observation);
                return Boolean.TRUE;
            });
        } catch (RuntimeException failure) {
            // The durable target is committed: the cleanup has to retry it.
            planCleanup(FAILED_DELETION_RETRY);
            throw failure;
        }
    }

    @Override public void onCleanupNeeded(Consumer<Duration> planner) { cleanupPlanner = Objects.requireNonNull(planner); }

    private void planCleanup(Duration delay) {
        try { cleanupPlanner.accept(delay); }
        catch (RuntimeException failure) {
            // Planning never fails the request; the startup pass recovers it.
            HiddenFailure.note("Planear la limpieza de fotos", failure);
        }
    }

    /**
     * Rows eligible now are either failures or pages not reached yet: keep moving while some remain ahead of the
     * cursor, and back off once a whole round cleaned nothing. A row due later is never delayed by that backoff.
     */
    @Override public synchronized Optional<Duration> nextCleanupIn() {
        CleanupCursor cursor = cleanupCursor;
        Pending pending = system(() -> jdbc.queryForObject("""
                SELECT statement_timestamp() AS ahora, bool_or(lista) AS listas,
                       bool_or(lista AND (confirmado_en,id)>(?,?)) AS por_delante, min(momento) FILTER (WHERE NOT lista) AS proximo
                FROM (SELECT confirmado_en, id, (%s) AS lista,
                             GREATEST(CASE WHEN estado IN ('EXPIRADA','FALLIDA','LIMPIEZA_PENDIENTE') THEN NULL
                                           WHEN estado IN ('AUTORIZADA','SUBIDA') THEN LEAST(expira_en,retener_hasta)
                                           ELSE retener_hasta END, lease_hasta) AS momento
                      FROM public.reparacion_fotos_privadas WHERE estado<>'ELIMINADA') filas
                """.formatted(ELIGIBLE),
                (rs, n) -> new Pending(instant(rs, "ahora"), rs.getBoolean("listas"), rs.getBoolean("por_delante"), instant(rs, "proximo")),
                OffsetDateTime.ofInstant(cursor == null ? Instant.EPOCH : cursor.confirmedAt(), ZoneOffset.UTC),
                cursor == null ? new UUID(0, 0) : cursor.id()));
        Optional<Duration> later = Optional.ofNullable(pending.next())
                // One second of margin, so the pass does not arrive just before the row becomes eligible.
                .map(moment -> Duration.between(pending.now(), moment).plusSeconds(1))
                .map(delay -> delay.isNegative() ? Duration.ZERO : delay);
        if (!pending.ready()) return later;
        if (passToEvaluate) {
            passToEvaluate = false;
            if (passBroke || (!pending.ahead() && !roundCleaned)) {
                Duration backoff = FIRST_BACKOFF.multipliedBy(1L << idleRounds);
                if (backoff.compareTo(MAX_BACKOFF) < 0) { pause = backoff; idleRounds++; }
                else pause = MAX_BACKOFF;
            } else pause = CONTINUE;
        }
        Duration retry = pause;
        return Optional.of(later.filter(delay -> delay.compareTo(retry) < 0).orElse(retry));
    }

    @Override public synchronized int cleanup() {
        passToEvaluate = true;
        passBroke = true;
        CleanupCursor previous = cleanupCursor;
        List<Row> candidates = system(() -> {
            if (previous != null) {
                List<Row> page = cleanupPage(previous);
                if (!page.isEmpty()) return page;
            }
            roundCleaned = false; // the cursor starts over: a new round of pages
            return cleanupPage(null);
        });
        if (candidates.isEmpty()) {
            cleanupCursor = null;
            passBroke = false;
            idleRounds = 0;
            pause = CONTINUE;
            return 0;
        }
        // Advance even when every storage operation fails. A process restart safely begins at the first page.
        Row last = candidates.getLast();
        cleanupCursor = new CleanupCursor(last.confirmedAt(), last.id());
        int cleaned = 0;
        for (Row candidate : candidates) {
            try {
                DeletionWork work = system(() -> {
                    deletions.admit(candidate.workshop());
                    Row current = lockDeletionRow(candidate);
                    if (current.state().equals("ELIMINADA")) return new DeletionWork(current, null);
                    requireNoLease(current);
                    if (!Set.of("EXPIRADA", "FALLIDA", "LIMPIEZA_PENDIENTE").contains(current.state())
                            && current.retention().isAfter(now()) && (current.state().equals("ASOCIADA") || current.expires().isAfter(now())))
                        throw PrivatePhotoException.unavailable();
                    if (!current.state().equals("LIMPIEZA_PENDIENTE")) jdbc.update(
                            "UPDATE public.reparacion_fotos_privadas SET estado='LIMPIEZA_PENDIENTE',lease_id=NULL,lease_hasta=NULL WHERE id=?", current.id());
                    var target = deletions.prepare(deletionPhoto(current));
                    jdbc.execute("SET CONSTRAINTS ALL IMMEDIATE");
                    return new DeletionWork(current, target);
                });
                if (work.target() != null) {
                    Removal observation = removeObject(work);
                    system(() -> { completeDeletion(work.row(), observation); return Boolean.TRUE; });
                }
                cleaned++;
            } catch (RuntimeException failure) {
                // Retain the durable target and exact identity for the next bounded pass.
                HiddenFailure.note("Borrar el archivo de una foto", failure);
            }
        }
        if (cleaned > 0) {
            roundCleaned = true;
            idleRounds = 0;
            pause = CONTINUE;
        }
        passBroke = false;
        return cleaned;
    }

    private List<Row> cleanupPage(CleanupCursor after) {
        String eligible = SELECT + " WHERE estado<>'ELIMINADA' AND " + ELIGIBLE;
        String order = " ORDER BY confirmado_en,id LIMIT 10";
        return after == null ? jdbc.query(eligible + order, (rs, n) -> row(rs))
                : jdbc.query(eligible + " AND (confirmado_en,id)>(?,?)" + order, (rs, n) -> row(rs),
                    OffsetDateTime.ofInstant(after.confirmedAt(), ZoneOffset.UTC), after.id());
    }

    /** All external deletion paths use this committed target; no storage I/O occurs in a JDBC transaction. */
    private Removal removeObject(DeletionWork work) {
        Row row = work.row();
        var target = work.target();
        try {
            if (!target.knownIdentity()) {
                var found = storage.find(target.key());
                if (found.isPresent()) {
                    StoredAsset actual = found.get();
                    accredit(actual, row);
                    byte[] original = storage.read(actual, PrivatePhotoImageValidator.MAX_BYTES);
                    try { PrivatePhotoImageValidator.validate(row.mime(), original, row.bytes(), row.sha()); }
                    finally { if (original != null) Arrays.fill(original, (byte) 0); }
                    var expected = target;
                    target = system(() -> {
                        deletions.admit(row.workshop());
                        Row current = lockDeletionRow(row);
                        var identified = deletions.identify(deletionPhoto(current), expected, actual);
                        jdbc.execute("SET CONSTRAINTS ALL IMMEDIATE");
                        return identified;
                    });
                } else {
                    // A point-in-time absent key does not rule out an uncertain or delayed upload.
                    if (storage.find(target.key()).isPresent()) throw PrivatePhotoException.unavailable();
                    return new Removal(target, PrivatePhotoDeletionStore.Result.AUSENCIA_OBSERVADA_SIN_IDENTIDAD);
                }
            }
            if (target.terminal()) return new Removal(target, target.result());
            // A missing public key never substitutes for deleting/checking the known immutable asset identity.
            storage.delete(target.key(), target.assetId());
            if (storage.find(target.key()).isPresent()) throw PrivatePhotoException.unavailable();
            return new Removal(target, PrivatePhotoDeletionStore.Result.IDENTIDAD_ELIMINADA);
        } catch (RuntimeException failure) {
            HiddenFailure.note("Borrar el archivo de una foto", failure);
            throw PrivatePhotoException.unavailable();
        }
    }

    private Row lockDeletionRow(Row expected) {
        var rows = jdbc.query(SELECT + " WHERE id=? AND taller_id=? FOR UPDATE", (rs, n) -> row(rs), expected.id(), expected.workshop());
        if (rows.size() != 1) throw PrivatePhotoException.unavailable();
        Row current = rows.getFirst();
        if (current.user() != expected.user() || !current.key().equals(expected.key())) throw PrivatePhotoException.unavailable();
        return current;
    }

    private void completeDeletion(Row expected, Removal observation) {
        deletions.admit(expected.workshop());
        Row current = lockDeletionRow(expected);
        if (!Set.of("LIMPIEZA_PENDIENTE", "ELIMINADA").contains(current.state())) throw PrivatePhotoException.unavailable();
        requireNoLease(current);
        deletions.complete(deletionPhoto(current), observation.target(), observation.result());
        if (!current.state().equals("ELIMINADA") && jdbc.update("""
                UPDATE public.reparacion_fotos_privadas SET estado='ELIMINADA',asset_id=NULL,asset_version=NULL,lease_id=NULL,lease_hasta=NULL
                WHERE id=? AND estado='LIMPIEZA_PENDIENTE'
                """, current.id()) != 1) throw PrivatePhotoException.unavailable();
        jdbc.execute("SET CONSTRAINTS ALL IMMEDIATE");
    }

    private static PrivatePhotoDeletionStore.Photo deletionPhoto(Row row) {
        return new PrivatePhotoDeletionStore.Photo(row.id(), row.user(), row.workshop(), row.key(), row.assetId(), row.version());
    }

    private Lease claim(AuthenticatedUserPrincipal principal, long repair, UUID id, boolean upload) {
        return tx(principal, repair, actor -> {
            lockActor(actor, false);
            lockRepair(actor, repair, false); // lock order: repair row first, then the photo row
            Row row = load(id, actor, repair, true);
            requireContext(row, actor, repair, true);
            requirePhotoChange(actor, repair, row.moment());
            requireLive(row);
            if (upload ? !Set.of("AUTORIZADA", "SUBIDA").contains(row.state()) : !row.state().equals("SUBIDA")) throw PrivatePhotoException.invalid();
            requireNoLease(row);
            UUID token = UUID.randomUUID();
            jdbc.update("UPDATE public.reparacion_fotos_privadas SET lease_id=?,lease_hasta=statement_timestamp()+interval '2 minutes' WHERE id=?", token, id);
            return new Lease(row, token);
        });
    }

    private void release(AuthenticatedUserPrincipal principal, long repair, Lease lease) {
        try {
            tx(principal, repair, actor -> {
                jdbc.update("UPDATE public.reparacion_fotos_privadas SET lease_id=NULL,lease_hasta=NULL WHERE id=? AND lease_id=?", lease.row().id(), lease.token());
                return Boolean.TRUE;
            });
        } catch (RuntimeException failure) {
            // Lease expiration preserves recovery after revocation or connection loss.
            HiddenFailure.note("Liberar una foto en curso", failure);
        }
    }

    private void requireLive(Row row) { if (!row.expires().isAfter(now())) throw PrivatePhotoException.expired(); }
    private void requireNoLease(Row row) {
        if (row.lease() != null && row.leaseUntil().isAfter(now())) throw PrivatePhotoException.of(HttpStatus.CONFLICT, "OPERACION_EN_PROGRESO");
    }
    private void requireLease(Row row, Lease expected) {
        if (!expected.token().equals(row.lease()) || row.leaseUntil() == null || !row.leaseUntil().isAfter(now())) throw PrivatePhotoException.unavailable();
    }
    private void requireAssociated(Row row) {
        if (!row.state().equals("ASOCIADA") || !row.retention().isAfter(now())) throw PrivatePhotoException.missing();
    }
    private static void accredit(StoredAsset asset, Row row) {
        if (asset == null || !row.key().equals(asset.objectKey()) || !row.mime().equals(asset.mimeType()) || row.bytes() != asset.bytes()
                || asset.assetId() == null || asset.assetId().isBlank() || asset.version() == null || asset.version().isBlank()) throw PrivatePhotoException.unavailable();
    }

    private static UUID idempotencyKey(String key) {
        try { return UUID.fromString(Objects.requireNonNull(key)); }
        catch (RuntimeException invalid) { throw PrivatePhotoException.invalid(); }
    }
    private static void requireShape(Create input) {
        if (input.nombre() == null || input.nombre().isBlank() || input.nombre().length() > 255
                || input.nombre().chars().anyMatch(Character::isISOControl)
                || input.mimeType() == null || !MIME.matcher(input.mimeType()).matches()
                || input.bytes() < 12 || input.bytes() > PrivatePhotoImageValidator.MAX_BYTES
                || input.sha256() == null || !SHA256.matcher(input.sha256()).matches() || input.momento() == null) throw PrivatePhotoException.invalid();
    }

    /** Runs the work as the authenticated, enabled actor on an existing repair of the actor's workshop. */
    private <T> T tx(AuthenticatedUserPrincipal principal, long repair, Work<T> work) {
        return system(() -> {
            Actor actor = identify(principal);
            observe(actor);
            if (repair <= 0 || !Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM public.reparaciones WHERE id=? AND taller_id=?)", Boolean.class, repair, actor.tallerId())))
                throw PrivatePhotoException.missing();
            return work.run(actor);
        });
    }

    private <T> T system(SystemWork<T> work) {
        try { return transactions.execute(status -> work.run()); }
        catch (PrivatePhotoException typed) { throw typed; }
        catch (DuplicateKeyException duplicate) { throw duplicate; }
        catch (RuntimeException failure) {
            HiddenFailure.note("Fotos", failure);
            throw PrivatePhotoException.unavailable();
        }
    }

    private static Actor identify(AuthenticatedUserPrincipal principal) {
        if (principal == null || principal.getUserId() == null || principal.getUserId() <= 0 || principal.getTallerId() == null || principal.getTallerId() <= 0
                || !principal.isEnabled() || principal.getAuthorities().size() != 1 || principal.getTokenVersion() < 0)
            throw PrivatePhotoException.of(HttpStatus.UNAUTHORIZED, "FOTO_ACTOR_NO_VALIDO");
        UserRole role = switch (principal.getAuthorities().iterator().next().getAuthority()) {
            case "ROLE_ADMIN" -> UserRole.ADMIN;
            case "ROLE_USER" -> UserRole.USER;
            default -> throw PrivatePhotoException.of(HttpStatus.UNAUTHORIZED, "FOTO_ACTOR_NO_VALIDO");
        };
        return new Actor(principal.getUserId(), principal.getTallerId(), role, principal.getTokenVersion());
    }

    private void observe(Actor actor) {
        Boolean valid = jdbc.queryForObject("""
                SELECT EXISTS(SELECT 1 FROM public.users u JOIN public.talleres t ON t.id=u.taller_id
                  WHERE u.id=? AND u.taller_id=? AND u.role=? AND u.active AND t.activo AND t.cierre_estado='ABIERTO' AND u.token_version=?)
                """, Boolean.class, actor.userId(), actor.tallerId(), actor.role().name(), actor.tokenVersion());
        if (!Boolean.TRUE.equals(valid)) throw PrivatePhotoException.of(HttpStatus.UNAUTHORIZED, "FOTO_ACTOR_NO_VALIDO");
    }

    private void lockActor(Actor actor, boolean exclusive) {
        jdbc.queryForList("SELECT pg_catalog.pg_advisory_xact_lock" + (exclusive ? "" : "_shared")
                + "(pg_catalog.hashtextextended(pg_catalog.jsonb_build_array('ordenfix:photo-actor:v1',?::bigint,?::bigint)::text,0))", actor.tallerId(), actor.userId());
        jdbc.queryForList("SELECT id FROM public.talleres WHERE id=? FOR SHARE", actor.tallerId());
        jdbc.queryForList("SELECT id FROM public.users WHERE id=? AND taller_id=? FOR SHARE", actor.userId(), actor.tallerId());
        observe(actor);
    }

    private void lockRepair(Actor actor, long repair, boolean exclusive) {
        if (jdbc.queryForList("SELECT id FROM public.reparaciones WHERE id=? AND taller_id=? FOR " + (exclusive ? "UPDATE" : "SHARE"), repair, actor.tallerId()).size() != 1)
            throw PrivatePhotoException.missing();
    }

    /**
     * Closed orders accept no photo changes, except delivery photos on a delivered one: they are taken as the
     * device is handed back. Reading stays allowed.
     */
    private void requirePhotoChange(Actor actor, long repair, MomentoFoto moment) {
        // FOR SHARE: a concurrent close (which needs the row's write lock) waits for this transaction, and a
        // close already in flight is waited for, so the state read here cannot change before commit.
        String state = jdbc.queryForObject("SELECT estado FROM public.reparaciones WHERE id=? AND taller_id=? FOR SHARE", String.class, repair, actor.tallerId());
        EstadoReparacion current = EstadoReparacion.valueOf(Objects.requireNonNull(state));
        if (current == EstadoReparacion.ENTREGADO && moment == MomentoFoto.POST_REPARACION) return;
        if (current.esCerrado()) throw PrivatePhotoException.closed(current.mensajeOrdenCerrada());
    }

    private Row load(UUID id, Actor actor, long repair, boolean lock) {
        if (id == null) throw PrivatePhotoException.missing();
        var rows = jdbc.query(SELECT + " WHERE id=? AND taller_id=? AND reparacion_id=?" + (lock ? " FOR UPDATE" : ""), (rs, n) -> row(rs), id, actor.tallerId(), repair);
        if (rows.size() != 1) throw PrivatePhotoException.missing();
        return rows.getFirst();
    }

    private static void requireContext(Row row, Actor actor, long repair, boolean creator) {
        if (row.repair() != repair || row.workshop() != actor.tallerId()) throw PrivatePhotoException.missing();
        if (creator && row.user() != actor.userId()) throw PrivatePhotoException.forbidden();
    }

    private Instant now() { return Objects.requireNonNull(jdbc.queryForObject("SELECT statement_timestamp()", OffsetDateTime.class)).toInstant(); }

    private static final String SELECT = "SELECT id,reparacion_original_id,taller_id,user_id,nombre,mime_type,bytes,sha256,momento,estado,expira_en,retener_hasta,asociada_en,object_key,asset_id,asset_version,lease_id,lease_hasta,confirmado_en FROM public.reparacion_fotos_privadas";

    private static Row row(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Row(rs.getObject("id", UUID.class), rs.getLong("reparacion_original_id"), rs.getLong("taller_id"), rs.getLong("user_id"), rs.getString("nombre"),
                rs.getString("mime_type"), rs.getLong("bytes"), rs.getString("sha256"), MomentoFoto.valueOf(rs.getString("momento")), rs.getString("estado"),
                instant(rs, "expira_en"), instant(rs, "retener_hasta"), instant(rs, "asociada_en"), rs.getString("object_key"), rs.getString("asset_id"),
                rs.getString("asset_version"), rs.getObject("lease_id", UUID.class), instant(rs, "lease_hasta"), instant(rs, "confirmado_en"));
    }
    private static Instant instant(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
        var value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private Intention view(Row row) {
        if (Set.of("AUTORIZADA", "SUBIDA").contains(row.state()) && !row.expires().isAfter(now())) return new Intention(row.id(), "EXPIRADA", row.expires(), null);
        Upload upload = Set.of("AUTORIZADA", "SUBIDA").contains(row.state()) ? new Upload("PUT", "/api/reparaciones/" + row.repair() + "/cargas-foto/" + row.id() + "/contenido") : null;
        return new Intention(row.id(), row.state(), row.expires(), upload);
    }
    private static Photo photo(Row row) { return new Photo(row.id(), row.moment(), row.mime(), row.bytes(), row.sha(), row.associated()); }

    private record Actor(long userId, long tallerId, UserRole role, long tokenVersion) { }
    private record Row(UUID id, long repair, long workshop, long user, String name, String mime, long bytes, String sha, MomentoFoto moment, String state,
                       Instant expires, Instant retention, Instant associated, String key, String assetId, String version, UUID lease, Instant leaseUntil, Instant confirmedAt) { }
    private record DeletionWork(Row row, PrivatePhotoDeletionStore.Target target) {
        @Override public String toString() { return "PrivatePhotoDeletionWork[redacted]"; }
    }
    private record Removal(PrivatePhotoDeletionStore.Target target, PrivatePhotoDeletionStore.Result result) {
        @Override public String toString() { return "PrivatePhotoRemovalObservation[redacted]"; }
    }
    private record CleanupCursor(Instant confirmedAt, UUID id) { }
    private record Lease(Row row, UUID token) { }
    private record Pending(Instant now, boolean ready, boolean ahead, Instant next) { }
    @FunctionalInterface private interface Work<T> { T run(Actor actor); }
    @FunctionalInterface private interface SystemWork<T> { T run(); }

    @Override public void close() { /* the datasource belongs to the application */ }
}
