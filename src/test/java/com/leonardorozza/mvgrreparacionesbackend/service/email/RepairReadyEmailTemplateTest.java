package com.leonardorozza.mvgrreparacionesbackend.service.email;

import org.junit.jupiter.api.Test;
import org.springframework.web.util.HtmlUtils;

import java.util.List;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/** Presentation only; no application context, database or mail transport. */
class RepairReadyEmailTemplateTest {
    private static final String LINK = "https://repair.synthetic.invalid/seguimiento/ABCD2345";

    @Test void bothAlternativesDescribeCompletionAndPointToTheCurrentBudgetAndStatus() {
        var content = RepairReadyEmailTemplate.completed(LINK);
        assertThat(content.subject()).isEqualTo("Reparación completada · OrdenFix");
        for (String alternative : List.of(content.plainText(), content.html())) {
            assertThat(alternative).contains("Se registró la finalización de su reparación.",
                    "Consulte el estado actual y el presupuesto en el siguiente enlace.", LINK,
                    "No comparta este enlace.");
        }
        assertThat(content.plainText()).doesNotContain("<html", "<table", "<a ");
    }

    @Test void htmlUsesEmailSafeStructureWithoutExternalAssetsOrExtraPersonalData() {
        String html = RepairReadyEmailTemplate.completed(LINK).html();
        assertThat(html).contains("lang=\"es\"", "charset=\"UTF-8\"", "role=\"presentation\"", "max-width:600px")
                .doesNotContain("<img", "<script", "<iframe", "<form", "src=", "@import", "url(", "mailto:",
                        "cliente@", "precio", "factura", "token=", "vence en");
        assertThat(Pattern.compile("href=\"([^\"]+)\"").matcher(html).results()
                .map(match -> match.group(1)).toList()).containsExactly(LINK, LINK);
    }

    @Test void escapesAttributeAndVisibleHtmlWhileKeepingTheTextAlternativePlain() {
        // Presentation remains safe even if called outside the strict transport boundary.
        String unsafe = "https://repair.synthetic.invalid/seguimiento/x?x=\"<tag>\"&y='value'";
        var content = RepairReadyEmailTemplate.completed(unsafe);
        String escaped = HtmlUtils.htmlEscape(unsafe);
        assertThat(content.html()).contains("href=\"" + escaped + "\"", ">" + escaped + "</a>")
                .doesNotContain(unsafe, "<tag>");
        assertThat(content.plainText()).contains(unsafe).doesNotContain("&amp;y");
    }

    @Test void contentRepresentationNeverExposesTheBearerLinkOrMessage() {
        var content = RepairReadyEmailTemplate.completed(LINK);
        assertThat(content.toString()).isEqualTo("RepairReadyEmailContent[redacted]")
                .doesNotContain("ABCD2345", "synthetic.invalid", content.subject());
    }
}
