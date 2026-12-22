package com.leonardorozza.mvgrreparacionesbackend.photos.storage;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;

/** The two published examples of "Signature Calculations for the Authorization Header" in the Amazon S3 API reference. */
class AwsSignatureV4Test {
    private static final Instant AT = Instant.parse("2013-05-24T00:00:00Z");
    private final AwsSignatureV4 signature = new AwsSignatureV4("AKIAIOSFODNN7EXAMPLE",
            "wJalrXUtnFEMI/K7MDENG/bPxRfiCYEXAMPLEKEY", "us-east-1");

    @Test
    void signsThePublishedGetExample() {
        String empty = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855";
        assertThat(AwsSignatureV4.sha256(new byte[0])).isEqualTo(empty);
        assertThat(signature.authorization("GET", "/test.txt", new TreeMap<>(Map.of(
                "host", "examplebucket.s3.amazonaws.com", "range", "bytes=0-9",
                "x-amz-content-sha256", empty, "x-amz-date", "20130524T000000Z")), empty, AT))
                .isEqualTo("AWS4-HMAC-SHA256 Credential=AKIAIOSFODNN7EXAMPLE/20130524/us-east-1/s3/aws4_request, "
                        + "SignedHeaders=host;range;x-amz-content-sha256;x-amz-date, "
                        + "Signature=f0e8bdb87c964420e857bd35b5d6ed310bd44f0170aba48dd91039c6036bdb41");
    }

    @Test
    void signsThePublishedPutExample() {
        String payload = AwsSignatureV4.sha256("Welcome to Amazon S3.".getBytes());
        assertThat(payload).isEqualTo("44ce7dd67c959e0d3524ffac1771dfbba87d2b6b4b4e99e42034a8b803f8b072");
        assertThat(signature.authorization("PUT", "/test%24file.text", new TreeMap<>(Map.of(
                "date", "Fri, 24 May 2013 00:00:00 GMT", "host", "examplebucket.s3.amazonaws.com",
                "x-amz-content-sha256", payload, "x-amz-date", "20130524T000000Z",
                "x-amz-storage-class", "REDUCED_REDUNDANCY")), payload, AT))
                .endsWith("Signature=98ad721746da40c64f1a55b78f14c238d841ea1380cd77a1b5971af0ece108bd");
    }
}
