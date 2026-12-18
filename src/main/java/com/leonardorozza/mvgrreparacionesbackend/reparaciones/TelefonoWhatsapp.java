package com.leonardorozza.mvgrreparacionesbackend.reparaciones;

import java.util.Optional;

/**
 * Completes a phone typed the Argentine way ("11 4555-0199", "011 15 4555-0199") into the
 * international digits wa.me needs ("5491145550199"). Same rule as the frontend's
 * {@code whatsappNumber}: keep both in sync.
 */
public final class TelefonoWhatsapp {

    private static final String MOVIL_15 = "15";

    private TelefonoWhatsapp() {
    }

    /** International digits for wa.me, or empty when the number cannot be completed. */
    public static Optional<String> normalizar(String telefono) {
        String raw = telefono == null ? "" : telefono.trim();
        String digits = raw.replaceAll("\\D", "");
        if (digits.isEmpty()) {
            return Optional.empty();
        }
        if (raw.startsWith("+")) {
            return Optional.of(digits);
        }
        if (digits.startsWith("00")) {
            String rest = digits.substring(2);
            return rest.isEmpty() ? Optional.empty() : Optional.of(rest);
        }
        if (digits.startsWith("54")) {
            return Optional.of(digits);
        }
        String local = digits.startsWith("0") ? digits.substring(1) : digits;
        if (local.length() == 12) {
            local = sinMovil15(local);
        }
        return local.length() == 10 ? Optional.of("549" + local) : Optional.empty();
    }

    private static String sinMovil15(String local) {
        for (int areaCode = 2; areaCode <= 4; areaCode++) {
            if (local.startsWith(MOVIL_15, areaCode)) {
                return local.substring(0, areaCode) + local.substring(areaCode + 2);
            }
        }
        return local;
    }
}
