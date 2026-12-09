package com.leonardorozza.mvgrreparacionesbackend.service.email;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MailFromValidatorTest {

    @ParameterizedTest
    @ValueSource(strings = {"OrdenFix <onboarding@resend.dev>", "onboarding@resend.dev", "Taller Ñandú <no-reply@synthetic.invalid>"})
    void validSingleMailboxesStartUp(String from) {
        assertThatCode(() -> MailFromValidator.requireValid(true, from)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\"OrdenFix <sender@synthetic.invalid>\"",
            "a@synthetic.invalid, b@synthetic.invalid", "Team:a@synthetic.invalid;", "not-an-address",
            "OrdenFix <sender@synthetic.invalid>\r\nBcc: x@synthetic.invalid"})
    void invalidSenderFailsFastWithoutPrintingTheValue(String from) {
        assertThatThrownBy(() -> MailFromValidator.requireValid(true, from))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("MAIL_FROM")
                .hasMessageContaining("sin comillas")
                .hasMessageContaining("Nombre <email@dominio>")
                .satisfies(failure -> assertThat(failure.getMessage()).doesNotContain("synthetic.invalid", "not-an-address"));
    }

    @Test
    void disabledMailNeverValidatesTheSender() {
        assertThatCode(() -> MailFromValidator.requireValid(false, "\"broken")).doesNotThrowAnyException();
    }
}
