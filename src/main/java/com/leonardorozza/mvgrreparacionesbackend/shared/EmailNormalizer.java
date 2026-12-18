package com.leonardorozza.mvgrreparacionesbackend.shared;

import java.util.Locale;

/** One email is one account: every entry point trims and lower-cases before comparing or storing. */
public final class EmailNormalizer {

    private EmailNormalizer() {
    }

    /** Returns the canonical form of an email, or {@code null} when none was given. */
    public static String normalize(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }
}
