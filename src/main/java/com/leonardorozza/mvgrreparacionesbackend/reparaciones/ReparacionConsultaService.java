package com.leonardorozza.mvgrreparacionesbackend.reparaciones;

import com.leonardorozza.mvgrreparacionesbackend.shared.TextoBusqueda;
import com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantService;
import com.leonardorozza.mvgrreparacionesbackend.equipos.EquipoService;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.http.ReparacionDetalleResponse;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.http.ReparacionResponse;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.http.WhatsappLinkResponse;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.Reparacion;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.ReparacionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static com.leonardorozza.mvgrreparacionesbackend.reparaciones.ReparacionErrores.reparacionNoEncontrada;

/** Lecturas de órdenes: detalle, listas y el link de WhatsApp. Nada de aquí escribe. */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ReparacionConsultaService {

    private final ReparacionRepository reparacionRepository;
    private final EquipoService equipoService;
    private final TenantService tenantService;
    private final ReparacionAssembler assembler;

    /** Tope de las listas sin paginar: las más recientes primero. Mantiene la forma de la respuesta (un arreglo). */
    static final int LIMITE_LISTAS = 200;
    private static final Pageable MAS_RECIENTES = PageRequest.of(0, LIMITE_LISTAS, Sort.by(Sort.Direction.DESC, "id"));

    @Value("${app.public-url:http://localhost:5173}")
    private String publicUrl;

    public ReparacionDetalleResponse obtenerPorId(Long id) {
        Reparacion reparacion = reparacionRepository.findByIdAndTallerId(id, tenantService.currentTallerId())
                .orElseThrow(() -> reparacionNoEncontrada(id));
        return assembler.detallar(reparacion);
    }

    public Page<ReparacionResponse> listar(String q, EstadoReparacion estado, Pageable pageable) {
        Page<Reparacion> page = reparacionRepository.search(
                tenantService.currentTallerId(), TextoBusqueda.patron(q), estado, pageable);
        return new PageImpl<>(assembler.responder(page.getContent()), pageable, page.getTotalElements());
    }

    /** Hasta {@value #LIMITE_LISTAS} órdenes del equipo, las más recientes primero. */
    public List<ReparacionResponse> listarPorEquipo(Long equipoId) {
        equipoService.exigirExistente(equipoId);
        return assembler.responder(
                reparacionRepository.findByEquipoIdAndTallerId(equipoId, tenantService.currentTallerId(), MAS_RECIENTES));
    }

    /** Hasta {@value #LIMITE_LISTAS} órdenes en ese estado, las más recientes primero. */
    public List<ReparacionResponse> listarPorEstado(EstadoReparacion estado) {
        return assembler.responder(
                reparacionRepository.findByEstadoAndTallerId(estado, tenantService.currentTallerId(), MAS_RECIENTES));
    }

    /** Arma un link de WhatsApp (wa.me) para avisar al cliente, con el link de seguimiento. */
    public WhatsappLinkResponse linkWhatsapp(Long id) {
        Reparacion r = reparacionRepository.findByIdAndTallerId(id, tenantService.currentTallerId())
                .orElseThrow(() -> reparacionNoEncontrada(id));

        var cliente = r.getEquipo().getCliente();
        String crudo = cliente.getTelefono() == null ? "" : cliente.getTelefono().replaceAll("[^0-9]", "");
        // Completed for Argentina when possible; otherwise the digits as typed (the UI asks for the area code).
        String tel = TelefonoWhatsapp.normalizar(cliente.getTelefono()).orElse(crudo);
        String track = publicUrl + "/seguimiento/" + r.getCodigoSeguimiento();

        String mensaje = MensajeWhatsapp.armar(cliente.getNombre(), r.getTaller().getNombre(),
                r.getEquipo().getMarca(), r.getEquipo().getModelo(), r.getEstado(), track);

        String url = "https://wa.me/" + tel + "?text=" + URLEncoder.encode(mensaje, StandardCharsets.UTF_8);
        return new WhatsappLinkResponse(url, tel, mensaje, track);
    }
}
