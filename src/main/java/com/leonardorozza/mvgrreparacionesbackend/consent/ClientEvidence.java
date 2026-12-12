package com.leonardorozza.mvgrreparacionesbackend.consent;

/** Network evidence stored next to an acceptance. Values are bounded and free of control characters. */
public record ClientEvidence(String ip, String userAgent) {
    public static final ClientEvidence NONE = new ClientEvidence(null, null);
    private static final int MAX_IP = 45;
    private static final int MAX_USER_AGENT = 512;

    public static ClientEvidence of(String ip, String userAgent) {
        return new ClientEvidence(clean(ip, MAX_IP), clean(userAgent, MAX_USER_AGENT));
    }

    private static String clean(String value, int max) {
        if (value == null) return null;
        String cleaned = value.replaceAll("\\p{Cc}", "").trim();
        if (cleaned.length() > max) {
            int end = max;
            if (Character.isHighSurrogate(cleaned.charAt(end - 1))) end--;
            cleaned = cleaned.substring(0, end);
        }
        return cleaned.isEmpty() ? null : cleaned;
    }

    @Override
    public String toString() {
        return "ClientEvidence[redacted]";
    }
}
