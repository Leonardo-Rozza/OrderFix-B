package com.leonardorozza.mvgrreparacionesbackend.reparaciones;

import com.leonardorozza.mvgrreparacionesbackend.reparaciones.http.WhatsappLinkResponse;
import com.leonardorozza.mvgrreparacionesbackend.reparaciones.persistence.Reparacion;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/** Builds the wa.me link and the message the workshop sends its customer: one place for every way of notifying. */
@Component
public class WhatsappLinks {

    @Value("${app.public-url:http://localhost:5173}")
    private String publicUrl;

    /**
     * The number as wa.me needs it: completed for Argentina when possible, otherwise the digits as typed (the UI
     * asks for the area code). Empty when the customer has no digits at all.
     */
    public static String telefono(String telefonoDelCliente) {
        String crudo = telefonoDelCliente == null ? "" : telefonoDelCliente.replaceAll("[^0-9]", "");
        return TelefonoWhatsapp.normalizar(telefonoDelCliente).orElse(crudo);
    }

    /** Link with the message for the order's current state, or the pickup reminder when {@code recordatorio}. */
    public WhatsappLinkResponse armar(Reparacion r, boolean recordatorio) {
        var cliente = r.getEquipo().getCliente();
        String tel = telefono(cliente.getTelefono());
        String track = publicUrl + "/seguimiento/" + r.getCodigoSeguimiento();

        String mensaje = recordatorio
                ? MensajeWhatsapp.recordatorio(cliente.getNombre(), r.getTaller().getNombre(),
                        r.getEquipo().getMarca(), r.getEquipo().getModelo(), r.getEstado(), track)
                : MensajeWhatsapp.armar(cliente.getNombre(), r.getTaller().getNombre(),
                        r.getEquipo().getMarca(), r.getEquipo().getModelo(), r.getEstado(), track);

        String url = "https://wa.me/" + tel + "?text=" + URLEncoder.encode(mensaje, StandardCharsets.UTF_8);
        return new WhatsappLinkResponse(url, tel, mensaje, track);
    }
}
