package com.leonardorozza.mvgrreparacionesbackend.shared;

import java.text.Normalizer;
import java.util.Locale;

/**
 * Builds the LIKE pattern used by the free-text searches (repairs, customers, devices).
 *
 * <p>Matching ignores case and Spanish diacritics. The pattern is normalized here and the SQL side applies
 * {@code translate(column, 'áéíóúüñ...', 'aeiouun...')} (see the repository queries), so it needs no database
 * extension and behaves the same on H2 and PostgreSQL. Wildcards typed by the user are escaped with {@link #ESCAPE}.
 */
public final class TextoBusqueda {

    /** Character declared in the queries as {@code LIKE ... ESCAPE '!'}. */
    public static final char ESCAPE = '!';

    private TextoBusqueda() {
    }

    /** Lowercase, trimmed, without diacritics ({@code ñ} becomes {@code n}). */
    public static String normalizar(String texto) {
        String sinMarcas = Normalizer.normalize(texto.trim(), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "");
        return sinMarcas.toLowerCase(Locale.ROOT);
    }

    /** {@code %text%} ready for LIKE, or {@code null} when there is nothing to search. */
    public static String patron(String q) {
        if (Textos.limpiarEspacios(q) == null) {
            return null;
        }
        String escapado = normalizar(Textos.enUnRenglon(q))
                .replace("!", "!!")
                .replace("%", "!%")
                .replace("_", "!_");
        return "%" + escapado + "%";
    }
}
