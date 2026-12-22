package com.leonardorozza.mvgrreparacionesbackend.photos.storage;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.SortedMap;

/** AWS Signature Version 4 for S3 requests without a query string. */
final class AwsSignatureV4 {
    private static final DateTimeFormatter TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);
    private final String accessKeyId;
    private final String secret;
    private final String region;

    AwsSignatureV4(String accessKeyId, String secret, String region) {
        this.accessKeyId = accessKeyId;
        this.secret = secret;
        this.region = region;
    }

    /**
     * @param path    already URI-encoded
     * @param headers every signed header, with lowercase names and the values that go on the wire
     */
    String authorization(String method, String path, SortedMap<String, String> headers, String payloadHash, Instant at) {
        String timestamp = timestamp(at);
        String date = timestamp.substring(0, 8);
        String scope = date + "/" + region + "/s3/aws4_request";
        var canonical = new StringBuilder(method).append('\n').append(path).append("\n\n");
        headers.forEach((name, value) -> canonical.append(name).append(':').append(value).append('\n'));
        String signed = String.join(";", headers.keySet());
        canonical.append('\n').append(signed).append('\n').append(payloadHash);
        String toSign = "AWS4-HMAC-SHA256\n" + timestamp + "\n" + scope + "\n" + sha256(utf8(canonical.toString()));
        byte[] key = hmac(hmac(hmac(hmac(utf8("AWS4" + secret), date), region), "s3"), "aws4_request");
        return "AWS4-HMAC-SHA256 Credential=" + accessKeyId + "/" + scope + ", SignedHeaders=" + signed
                + ", Signature=" + HexFormat.of().formatHex(hmac(key, toSign));
    }

    static String timestamp(Instant at) { return TIMESTAMP.format(at); }

    static String sha256(byte[] content) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException("SHA-256 is required", impossible);
        }
    }

    private static byte[] hmac(byte[] key, String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(utf8(value));
        } catch (GeneralSecurityException impossible) {
            throw new IllegalStateException("HmacSHA256 is required", impossible);
        }
    }

    private static byte[] utf8(String value) { return value.getBytes(StandardCharsets.UTF_8); }

    @Override public String toString() { return "AwsSignatureV4[redacted]"; }
}
