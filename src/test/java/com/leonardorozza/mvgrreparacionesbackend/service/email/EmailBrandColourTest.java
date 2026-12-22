package com.leonardorozza.mvgrreparacionesbackend.service.email;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.Instant;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** Every email uses the palette of the application: orange accents, dark text on the button, readable links. */
class EmailBrandColourTest {
    private static final String LINK = "https://ordenfix.example.test/enlace";
    private static final Instant NOW = Instant.parse("2026-12-22T15:00:00Z");

    static Stream<Arguments> emails() {
        return Stream.of(
                Arguments.of("verification", AccountEmailTemplate.verification("Ana", LINK, 48).html(), true),
                Arguments.of("password", AccountEmailTemplate.passwordReset("Ana", LINK, 1).html(), true),
                Arguments.of("invitation", AccountEmailTemplate.invitation("Ana", LINK, 168).html(), true),
                Arguments.of("closed", WorkshopClosureEmailTemplate.closed(NOW, NOW.plusSeconds(86_400), LINK).html(), true),
                Arguments.of("restored", WorkshopClosureEmailTemplate.restored(NOW, LINK).html(), true),
                Arguments.of("ready", RepairReadyEmailTemplate.completed(LINK).html(), true),
                Arguments.of("quote", PresupuestoRespondidoEmailTemplate.content("OF-1", "Moto G", true, "22/12", LINK).html(), false));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("emails")
    void usesTheBrandPalette(String name, String html, boolean hasButton) {
        assertThat(html).contains("border-top:4px solid #FF6A1A", "color:#B8430A")
                .doesNotContain("#0D9488", "#0B8076", "#0B6F66", "#0E1726", "color:#FFFFFF;text-decoration");
        if (hasButton) assertThat(html).contains("bgcolor=\"#FF6A1A\"").containsPattern("font-weight:bold;color:#14161A;text-decoration:none");
    }
}
