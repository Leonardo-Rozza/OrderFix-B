package com.leonardorozza.mvgrreparacionesbackend.service.email;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EmptySource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountEmailLinksTest {
    private static final String TOKEN = "AZaz09_-";
    private static final String ORIGIN = "https://app.synthetic.invalid";

    @ParameterizedTest
    @CsvSource({"https://app.synthetic.invalid,https://app.synthetic.invalid", "https://app.synthetic.invalid/,https://app.synthetic.invalid",
            "https://app.synthetic.invalid:8443/,https://app.synthetic.invalid:8443", "https://app.synthetic.invalid:65535,https://app.synthetic.invalid:65535",
            "http://localhost:5173,http://localhost:5173", "http://localhost:5173/,http://localhost:5173",
            "http://127.0.0.1:5173,http://127.0.0.1:5173", "http://127.0.0.1:5173/,http://127.0.0.1:5173",
            "http://[::1]:5173,http://[::1]:5173", "http://[::1]:5173/,http://[::1]:5173", "http://LOCALHOST/,http://LOCALHOST",
            "HTTPS://app.synthetic.invalid/,HTTPS://app.synthetic.invalid", "https://[::1]/,https://[::1]"})
    void normalizesOnlyTheFinalOriginSlashAndUsesTheTwoExistingRoutes(String origin, String normalized) {
        assertThat(AccountEmailLinks.verification(origin, TOKEN)).isEqualTo(normalized + "/verificar-email?token=" + TOKEN);
        assertThat(AccountEmailLinks.passwordReset(origin, TOKEN)).isEqualTo(normalized + "/reset-password?token=" + TOKEN);
    }

    @ParameterizedTest @NullSource @EmptySource
    @ValueSource(strings = {" ", " https://app.synthetic.invalid", "https://app.synthetic.invalid ", "https://", "https:private-origin.invalid",
            "//private-origin.invalid", "http://private-origin.invalid", "http://localhost.private-origin.invalid", "http://localhost.",
            "http://127.1", "http://127.0.0.2", "http://[::2]", "ftp://localhost", "javascript:private-token",
            "https://private-origin.invalid/path", "https://private-origin.invalid//", "https://private-origin.invalid/%2f",
            "https://private-origin.invalid/./", "https://private-origin.invalid?", "https://private-origin.invalid?private-token=value",
            "https://private-origin.invalid#", "https://private-origin.invalid#private-token", "https://private:credential@synthetic.invalid",
            "https://private-origin.invalid:0", "https://private-origin.invalid:65536", "https://private-origin.invalid:-1",
            "https://private-origin.invalid:private", "https://private-origin.invalid/\r\nprivate-token", "https://private-origin.invalid/\u007f",
            "https://private-origin.invalid/\"private-token\"", "https://private-origin.invalid\\private-token"})
    void rejectsUnsafeOrMalformedOriginsWithoutRetainingTheirValuesOrParserCause(String origin) {
        assertInvalid(origin, TOKEN);
    }

    @ParameterizedTest @NullSource @EmptySource
    @ValueSource(strings = {" ", "private token", "private/token", "private?token", "private#token", "private&token", "private=token",
            "private.token", "private%20token", "private+token", "private\r\ntoken", "private\ttoken", "private\"token", "prívate-token"})
    void acceptsOnlyNonemptyUrlSafeTokens(String token) {
        assertInvalid(ORIGIN, token);
    }

    @Test void preservesTheRealIssuerTokenAlphabetAndLengthWithoutEncodingOrTruncating() {
        String token = "abcdefghijklmnopqrstuvwxyz0123456789-_ABCDE";
        assertThat(token).hasSize(43);
        assertThat(AccountEmailLinks.verification(ORIGIN, token)).endsWith("?token=" + token);
        assertThat(AccountEmailLinks.passwordReset(ORIGIN, token)).endsWith("?token=" + token);
    }

    private static void assertInvalid(String origin, String token) {
        assertThatThrownBy(() -> AccountEmailLinks.verification(origin, token))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Invalid account email link").hasNoCause();
        assertThatThrownBy(() -> AccountEmailLinks.passwordReset(origin, token))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Invalid account email link").hasNoCause();
    }
}
