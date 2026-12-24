package com.leonardorozza.mvgrreparacionesbackend.shared;

/** Normalisation of free-text input before it is stored or compared. */
public final class Textos {

    private Textos() {
    }

    /** Trimmed text, or null when it is null or blank (so optional fields are never stored as ""). */
    public static String limpiarOpcional(String valor) {
        if (valor == null) return null;
        String limpio = valor.strip();
        return limpio.isEmpty() ? null : limpio;
    }

    /** Like {@link #limpiarOpcional}, and with the inner runs of spaces reduced to one. */
    public static String limpiarEspacios(String valor) {
        String limpio = limpiarOpcional(valor);
        return limpio == null ? null : limpio.replaceAll("\\s+", " ");
    }

    /** Trimmed text for a required field; null stays null (bean validation already refused it). */
    public static String limpiar(String valor) {
        return valor == null ? null : valor.strip();
    }

    /** Only the digits of a phone, so "11 4000-2222" and "1140002222" compare equal. */
    public static String soloDigitos(String valor) {
        return valor == null ? "" : valor.replaceAll("[^0-9]", "");
    }
}
