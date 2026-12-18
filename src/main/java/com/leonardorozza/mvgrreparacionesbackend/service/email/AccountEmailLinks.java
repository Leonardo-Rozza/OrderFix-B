package com.leonardorozza.mvgrreparacionesbackend.service.email;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.regex.Pattern;

/** Pure account destinations; neither token issuance nor email delivery belongs here. */
public final class AccountEmailLinks {
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9_-]+");

    private AccountEmailLinks() { }

    public static String verification(String origin, String token) {
        return build(origin, token, "/verificar-email");
    }

    public static String invitacion(String origin, String token) {
        return build(origin, token, "/invitacion");
    }

    public static String passwordReset(String origin, String token) {
        return build(origin, token, "/reset-password");
    }

    private static String build(String origin, String token, String route) {
        if (origin == null || origin.chars().anyMatch(Character::isISOControl)
                || token == null || !TOKEN.matcher(token).matches()) throw invalidLink();
        final URI uri;
        try {
            uri = new URI(origin);
        } catch (URISyntaxException malformed) {
            // Parser messages include the configured value; never retain that cause.
            throw invalidLink();
        }
        String host = uri.getHost();
        boolean loopback = "localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host) || "[::1]".equals(host);
        String originPath = uri.getRawPath();
        if (host == null || uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null
                || !("".equals(originPath) || "/".equals(originPath))
                || !("https".equalsIgnoreCase(uri.getScheme()) || (loopback && "http".equalsIgnoreCase(uri.getScheme())))
                || uri.getPort() == 0 || uri.getPort() > 65535) throw invalidLink();
        String normalized = "/".equals(originPath) ? origin.substring(0, origin.length() - 1) : origin;
        return normalized + route + "?token=" + token;
    }

    private static IllegalArgumentException invalidLink() {
        return new IllegalArgumentException("Invalid account email link");
    }
}
