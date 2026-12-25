package com.leonardorozza.mvgrreparacionesbackend.service.email;

import com.leonardorozza.mvgrreparacionesbackend.service.email.SubscriptionEmailTemplate.Notice;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class SubscriptionEmailTemplateTest {
    private static final String LINK = "https://app.synthetic.invalid/planes";
    private static final LocalDate DATE = LocalDate.of(2026, 12, 9);
    private static final String FREE = "25 reparaciones por mes, inventario y cobros en solo lectura, y solo entra el titular";

    private static Notice notice(SubscriptionEmailType type, String workshop, LocalDate date) {
        return new Notice(type, workshop, new BigDecimal("24900.00"), "ARS", date, 25);
    }

    private static SubscriptionEmailTemplate.Content render(SubscriptionEmailType type) {
        return SubscriptionEmailTemplate.render(notice(type, "Taller Sur", DATE), LINK);
    }

    private static void is(SubscriptionEmailType type, String subject, String body, String button, boolean receipt) {
        var content = render(type);
        assertThat(content.subject()).isEqualTo(subject);
        assertThat(content.plainText()).contains(body).contains(button + ":\n" + LINK);
        // The amount never splits across lines in the HTML.
        assertThat(content.html()).contains(body.replace("$ ", "$\u00A0")).contains(">" + button + "</a>");
        assertThat(content.plainText().contains("Este aviso no es una factura.")).isEqualTo(receipt);
        assertThat(content.html().contains("Este aviso no es una factura.")).isEqualTo(receipt);
    }

    @Test
    void theCopyIsTheApprovedOne() {
        is(SubscriptionEmailType.PRO_ACTIVADO, "Ya tenés PRO en OrdenFix",
                "Recibimos tu pago de $ 24.900. Taller Sur tiene PRO hasta el 09/12/2026. Se renueva solo todos los meses; podés cancelarlo cuando quieras desde Planes.",
                "Ver mi plan", true);
        is(SubscriptionEmailType.PAGO_RECIBIDO, "Recibimos tu pago de PRO",
                "Se renovó el PRO de Taller Sur por $ 24.900. Lo tenés hasta el 09/12/2026.", "Ver mi plan", true);
        is(SubscriptionEmailType.PRO_RECUPERADO, "Tu PRO está al día",
                "Recibimos tu pago de $ 24.900. Taller Sur tiene PRO hasta el 09/12/2026. No tenés que hacer nada más.",
                "Ver mi plan", true);
        is(SubscriptionEmailType.COBRO_RECHAZADO, "No pudimos cobrar tu PRO",
                "Mercado Pago rechazó el cobro de $ 24.900. Seguís con PRO hasta el 09/12/2026. Revisá que tu medio de pago tenga saldo o cambialo desde Mercado Pago: el cobro se vuelve a intentar solo.",
                "Ver mi plan", false);
        is(SubscriptionEmailType.RENOVACION_CANCELADA, "Se canceló la renovación de tu PRO",
                "No se te vuelve a cobrar. Taller Sur sigue con PRO hasta el 09/12/2026 y después pasa al plan gratis. Tus datos quedan guardados.",
                "Ver mi plan", false);
        is(SubscriptionEmailType.PRO_POR_TERMINAR, "Tu PRO termina el 09/12/2026",
                "Cancelaste la renovación, así que ese día Taller Sur pasa al plan gratis: " + FREE
                        + ". Si querés seguir con PRO, suscribite de nuevo cuando termine.", "Ver planes", false);
        is(SubscriptionEmailType.PRO_TERMINADO, "Tu PRO terminó",
                "Taller Sur pasó al plan gratis: " + FREE + ". Tus datos siguen guardados y podés volver a PRO cuando quieras.",
                "Volver a PRO", false);
        is(SubscriptionEmailType.PRUEBA_POR_TERMINAR, "Tu prueba de PRO termina el 09/12/2026",
                "Después Taller Sur pasa al plan gratis: " + FREE + ". Tus datos quedan guardados.", "Ver planes", false);
        is(SubscriptionEmailType.PRECIO_POR_CAMBIAR, "Tu PRO pasa a $ 24.900 por mes",
                "Ya pagaste todos los meses al precio fundador. Desde el cobro del 09/12/2026, Taller Sur paga $ 24.900 por mes. No tenés que hacer nada; si no querés seguir, podés cancelar la renovación antes desde Planes.",
                "Ver mi plan", false);
    }

    @Test
    void aRejectedChargeWithoutAPaidTermPromisesNoAccess() {
        var content = SubscriptionEmailTemplate.render(
                notice(SubscriptionEmailType.COBRO_RECHAZADO, "Taller Sur", null), LINK);
        assertThat(content.subject()).isEqualTo("No pudimos cobrar tu PRO");
        assertThat(content.plainText()).contains("Mercado Pago rechazó el pago de $ 24.900, así que PRO todavía no está activo en Taller Sur. Revisá tu medio de pago en Mercado Pago.")
                .doesNotContain("Seguís con PRO");
    }

    @ParameterizedTest
    @EnumSource(SubscriptionEmailType.class)
    void everyEmailSharesTheAccessibleBrandLayout(SubscriptionEmailType type) {
        var content = render(type);
        assertThat(content.html()).contains("Orden<span style=\"color:#FF6A1A;\">Fix</span>")
                .contains("bgcolor=\"#FF6A1A\"").contains("color:#14161A").contains("color:#B8430A")
                .contains("role=\"presentation\"").contains("max-width:600px").contains("display:none")
                .contains("Si el botón no funciona").contains("plan de tu taller")
                .doesNotContain("#0D9488", "#0B8076", "<img", "<script");
        assertThat(content.plainText()).contains("plan de tu taller");
        assertThat((content.subject() + content.plainText() + content.html()).toLowerCase()).doesNotContainPattern("\\bplata\\b");
        assertThat(content.toString()).isEqualTo("SubscriptionEmailContent[redacted]");
    }

    @Test
    void theWorkshopNameIsEscapedAndCannotBreakLines() {
        var content = SubscriptionEmailTemplate.render(notice(SubscriptionEmailType.PAGO_RECIBIDO,
                "Sur\r\nBcc: x <script>\"&", DATE), LINK + "?a=1&b=2");
        assertThat(content.html()).contains("Sur Bcc: x &lt;script&gt;&quot;&amp;").doesNotContain("<script>")
                .contains("href=\"" + LINK + "?a=1&amp;b=2\"");
        assertThat(content.plainText()).contains("Sur Bcc: x <script>\"&");
        assertThat(content.subject().chars()).noneMatch(Character::isISOControl);
    }

    @Test
    void amountsAndMissingNamesStayReadable() {
        var content = SubscriptionEmailTemplate.render(new Notice(SubscriptionEmailType.PAGO_RECIBIDO, " ",
                new BigDecimal("1234567.50"), "ARS", DATE, 25), LINK);
        assertThat(content.plainText()).contains("Se renovó el PRO de tu taller por $ 1.234.567,50.");
    }
}
