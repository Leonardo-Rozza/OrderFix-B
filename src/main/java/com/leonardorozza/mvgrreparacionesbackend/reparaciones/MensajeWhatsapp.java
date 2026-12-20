package com.leonardorozza.mvgrreparacionesbackend.reparaciones;

import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Builds the WhatsApp text the workshop sends to its customer. Customer-facing copy, so every state
 * gets a plain sentence: never the enum name. The device is referred to as "lo" (el equipo), which
 * reads naturally whatever the brand or model.
 */
public final class MensajeWhatsapp {

    private MensajeWhatsapp() {
    }

    public static String armar(String cliente, String taller, String marca, String modelo,
                               EstadoReparacion estado, String linkSeguimiento) {
        return componer(cliente, taller, marca, modelo, frase(estado), linkSeguimiento);
    }

    /** The reminder for a ready device the customer was already told about: it is still waiting to be picked up. */
    public static String recordatorio(String cliente, String taller, String marca, String modelo,
                                      EstadoReparacion estado, String linkSeguimiento) {
        return componer(cliente, taller, marca, modelo, fraseRecordatorio(estado), linkSeguimiento);
    }

    private static String componer(String cliente, String taller, String marca, String modelo,
                                   String frase, String linkSeguimiento) {
        String equipo = Stream.of(marca, modelo)
                .filter(MensajeWhatsapp::tieneTexto)
                .map(String::trim)
                .collect(Collectors.joining(" "));
        String de = tieneTexto(taller) ? " de " + taller.trim() : "";
        return "Hola " + cliente + "! Te escribimos" + de + " por tu " + (equipo.isEmpty() ? "equipo" : equipo)
                + ": " + frase + " Seguí el estado acá: " + linkSeguimiento;
    }

    static String frase(EstadoReparacion estado) {
        return switch (estado) {
            case INGRESADO -> "ya lo recibimos en el taller.";
            case EN_DIAGNOSTICO -> "lo estamos revisando para pasarte un presupuesto.";
            case PRESUPUESTADO -> "tenemos el presupuesto y esperamos tu respuesta.";
            case EN_PROCESO -> "lo estamos reparando.";
            case ESPERANDO_REPUESTO -> "estamos esperando un repuesto para seguir.";
            case ESPERANDO_ADICIONAL -> "encontramos un trabajo adicional y necesitamos tu aprobación.";
            case NO_REPARABLE -> "lo revisamos y no tiene reparación.";
            case COMPLETADO -> "ya está reparado y lo podés retirar.";
            case LISTO_SIN_REPARAR -> "se devuelve sin reparar y ya lo podés retirar.";
            case ENTREGADO -> "ya lo retiraste. ¡Gracias por confiar en nosotros!";
            case ABANDONADO -> "venció el plazo para retirarlo; escribinos para coordinar.";
            case CANCELADO -> "la reparación quedó cancelada.";
        };
    }

    private static String fraseRecordatorio(EstadoReparacion estado) {
        return switch (estado) {
            case COMPLETADO -> "ya está reparado y sigue listo para que lo retires.";
            case LISTO_SIN_REPARAR -> "se devuelve sin reparar y sigue listo para que lo retires.";
            default -> throw new IllegalArgumentException("No hay recordatorio de retiro para " + estado);
        };
    }

    private static boolean tieneTexto(String valor) {
        return valor != null && !valor.isBlank();
    }
}
