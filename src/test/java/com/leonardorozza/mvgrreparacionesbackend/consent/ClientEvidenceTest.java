package com.leonardorozza.mvgrreparacionesbackend.consent;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ClientEvidenceTest {
    @Test
    void stripsControlCharactersAndBoundsBothValues() {
        var evidence = ClientEvidence.of("203.0.113.9\u0000\r\n", "Agent\u0007\t/1.0\n" + "x".repeat(600));
        assertThat(evidence.ip()).isEqualTo("203.0.113.9");
        assertThat(evidence.userAgent()).hasSize(512).startsWith("Agent/1.0x").doesNotContainPattern("\\p{Cntrl}");
        assertThat(ClientEvidence.of("2001:0db8:85a3:0000:0000:8a2e:0370:7334-extra-junk", "a").ip()).hasSize(45);
    }

    @Test
    void doesNotSplitASurrogatePairWhenTruncating() {
        String agent = "x".repeat(511) + "😀";
        assertThat(ClientEvidence.of(null, agent).userAgent()).isEqualTo("x".repeat(511));
    }

    @Test
    void blankOrMissingValuesBecomeNullAndNeverLeakInToString() {
        assertThat(ClientEvidence.of("  ", null)).isEqualTo(ClientEvidence.NONE);
        assertThat(ClientEvidence.of("203.0.113.9", "agent").toString()).doesNotContain("203.0.113.9", "agent");
    }
}
