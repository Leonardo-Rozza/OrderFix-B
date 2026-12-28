package com.leonardorozza.mvgrreparacionesbackend.observability;

import java.security.SecureRandom;

/** Short enough to dictate, without letters or digits that look alike: {@code K7M2-9QXD}. */
public final class SupportCode {

    private static final String ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";
    private static final SecureRandom RANDOM = new SecureRandom();

    private SupportCode() { }

    public static String next() {
        var code = new StringBuilder(9);
        for (int index = 0; index < 8; index++) {
            if (index == 4) code.append('-');
            code.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return code.toString();
    }
}
