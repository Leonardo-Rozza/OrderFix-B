package com.leonardorozza.mvgrreparacionesbackend.shared;

import java.util.regex.Pattern;

/** Normalisation of free-text input before it is stored or compared. */
public final class Textos {

    /** Zero-width marks, byte order marks and text direction controls: they take part in no word and nobody sees them. */
    private static final Pattern INVISIBLES = Pattern.compile("[\\p{Cf}\\uFE0E\\uFE0F]");
    private static final Pattern CORTES = Pattern.compile("\\R");
    private static final Pattern BLANCOS = Pattern.compile("[\\p{Cc}\\p{Z}]+");
    private static final Pattern BLANCOS_DEL_RENGLON = Pattern.compile("[\\p{Cc}\\p{Z}&&[^\\n]]+");

    /** Pictures instead of text: symbols that are not signs of writing, and halves or privately assigned characters. */
    private static final Pattern EMOJIS = Pattern.compile(
            "[[\\p{So}\\p{Cs}\\p{Co}\\p{Cn}\\p{IsEmoji_Presentation}\\x{1F3FB}-\\x{1F3FF}\\u20E3]&&[^°©®™№]]");

    private Textos() {
    }

    /** Trimmed text, or null when it is null or blank (so optional fields are never stored as ""). */
    public static String limpiarOpcional(String valor) {
        if (valor == null) return null;
        String limpio = valor.strip();
        return limpio.isEmpty() ? null : limpio;
    }

    /** {@link #enUnRenglon}, or null when nothing is left. */
    public static String limpiarEspacios(String valor) {
        return limpiarOpcional(enUnRenglon(valor));
    }

    /** One line: no invisible characters, and any run of spaces, line breaks or control characters is one space. */
    public static String enUnRenglon(String valor) {
        if (valor == null) return null;
        return BLANCOS.matcher(INVISIBLES.matcher(valor).replaceAll("")).replaceAll(" ").strip();
    }

    /** Like {@link #enUnRenglon} in each line, and with at most one empty line in a row. */
    public static String enRenglones(String valor) {
        if (valor == null) return null;
        String conCortes = CORTES.matcher(INVISIBLES.matcher(valor).replaceAll("")).replaceAll("\n");
        return BLANCOS_DEL_RENGLON.matcher(conCortes).replaceAll(" ")
                .replaceAll(" ?\n ?", "\n").replaceAll("\n{3,}", "\n\n").strip();
    }

    public static boolean tieneEmojis(String valor) {
        return valor != null && EMOJIS.matcher(valor).find();
    }

    /** One line without its pictures, for lists that come from a file; null when nothing is left. */
    public static String sinEmojis(String valor) {
        return valor == null ? null : limpiarEspacios(EMOJIS.matcher(valor).replaceAll(" "));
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
