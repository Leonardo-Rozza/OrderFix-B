package com.leonardorozza.mvgrreparacionesbackend.service.email;

import org.springframework.web.util.HtmlUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Objects;

/** One layout for the plan emails; pure presentation, no network or external assets. */
public final class SubscriptionEmailTemplate {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final String FOOTER = "Correo automático sobre el plan de tu taller en OrdenFix.";
    private static final String NOT_AN_INVOICE = "Este aviso no es una factura.";

    private SubscriptionEmailTemplate() { }

    /**
     * @param fecha the Argentine date the email talks about. For COBRO_RECHAZADO it is the end of the margin, or
     *              null when there is no paid term.
     */
    public record Notice(SubscriptionEmailType tipo, String taller, BigDecimal monto, String moneda,
                         LocalDate fecha, int limiteGratis) {
        @Override public String toString() { return "SubscriptionEmailNotice[" + tipo + "]"; }
    }

    private record Copy(String subject, String body, String button, boolean payment) { }

    public static Content render(Notice notice, String link) {
        Objects.requireNonNull(notice, "Notice is required");
        Objects.requireNonNull(link, "Plan URL is required");
        Copy copy = copy(notice);
        String subject = singleLine(copy.subject()).replace('\u00A0', ' ');
        String note = copy.payment() ? NOT_AN_INVOICE : "";
        String plainText = """
                OrdenFix · Gestión de reparaciones

                %s

                %s

                %s:
                %s

                %s
                %s
                """.formatted(subject, copy.body().replace('\u00A0', ' '), copy.button(), link, FOOTER, note).stripTrailing() + "\n";
        String escapedLink = escape(link);
        String noteHtml = copy.payment()
                ? "<p style=\"margin:24px 0 0;font-size:13px;line-height:21px;color:#536175;\">" + note + "</p>" : "";
        String html = """
                <!doctype html>
                <html lang="es-AR">
                <head>
                  <meta charset="UTF-8">
                  <meta name="viewport" content="width=device-width, initial-scale=1">
                  <title>%s</title>
                </head>
                <body style="margin:0;padding:0;background-color:#F4F5F7;color:#14161A;font-family:Arial,Helvetica,sans-serif;">
                  <div style="display:none;font-size:1px;line-height:1px;max-height:0;max-width:0;opacity:0;overflow:hidden;mso-hide:all;">%s</div>
                  <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" border="0" style="width:100%%;background-color:#F4F5F7;">
                    <tr><td align="center" style="padding:32px 12px;">
                      <!--[if mso]><table role="presentation" width="600" cellpadding="0" cellspacing="0" border="0"><tr><td><![endif]-->
                      <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" border="0" style="width:100%%;max-width:600px;">
                        <tr><td style="padding:0 8px 24px;font-size:24px;line-height:30px;font-weight:bold;letter-spacing:-0.6px;color:#14161A;">Orden<span style="color:#FF6A1A;">Fix</span></td></tr>
                        <tr><td style="padding:28px 24px;background-color:#FFFFFF;border:1px solid #E5E7EB;border-top:4px solid #FF6A1A;border-radius:16px;">
                          <h1 style="margin:0 0 20px;font-size:26px;line-height:33px;letter-spacing:-0.5px;color:#14161A;">%s</h1>
                          <p style="margin:0 0 24px;font-size:16px;line-height:26px;color:#3F4652;overflow-wrap:anywhere;word-break:break-word;">%s</p>
                          <table role="presentation" cellpadding="0" cellspacing="0" border="0" style="margin:0 0 24px;">
                            <tr><td align="center" bgcolor="#FF6A1A" style="background-color:#FF6A1A;border-radius:10px;mso-padding-alt:15px 22px;">
                              <a href="%s" style="display:inline-block;padding:15px 22px;border:1px solid #FF6A1A;border-radius:10px;font-size:16px;line-height:22px;font-weight:bold;color:#14161A;text-decoration:none;">%s</a>
                            </td></tr>
                          </table>
                          <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" border="0" style="width:100%%;table-layout:fixed;">
                            <tr><td style="padding-top:20px;border-top:1px solid #E5E7EB;">
                              <p style="margin:0 0 8px;font-size:13px;line-height:21px;color:#536175;">Si el botón no funciona, copiá y pegá este enlace en tu navegador:</p>
                              <a href="%s" style="font-size:12px;line-height:20px;color:#B8430A;text-decoration:underline;overflow-wrap:anywhere;word-break:break-all;">%s</a>
                              %s
                            </td></tr>
                          </table>
                        </td></tr>
                        <tr><td align="center" style="padding:24px 12px 0;">
                          <p style="margin:0 0 6px;font-size:13px;line-height:21px;font-weight:bold;color:#536175;">OrdenFix · Gestión de reparaciones</p>
                          <p style="margin:0;font-size:12px;line-height:20px;color:#536175;">%s</p>
                        </td></tr>
                      </table>
                      <!--[if mso]></td></tr></table><![endif]-->
                    </td></tr>
                  </table>
                </body>
                </html>
                """.formatted(escape(subject), escape(copy.body()), escape(subject), escape(copy.body()),
                escapedLink, copy.button(), escapedLink, escapedLink, noteHtml, FOOTER);
        return new Content(subject, plainText, html);
    }

    private static Copy copy(Notice notice) {
        String taller = singleLine(notice.taller() == null ? "" : notice.taller());
        if (taller.isEmpty()) taller = "tu taller";
        String libre = notice.limiteGratis()
                + " reparaciones por mes, inventario y cobros en solo lectura, y solo entra el titular";
        return switch (notice.tipo()) {
            case PRO_ACTIVADO -> new Copy("Ya tenés PRO en OrdenFix",
                    "Recibimos tu pago de " + amount(notice) + ". " + taller + " tiene PRO hasta el " + date(notice)
                            + ". Se renueva solo todos los meses; podés cancelarlo cuando quieras desde Planes.",
                    "Ver mi plan", true);
            case PAGO_RECIBIDO -> new Copy("Recibimos tu pago de PRO",
                    "Se renovó el PRO de " + taller + " por " + amount(notice) + ". Lo tenés hasta el "
                            + date(notice) + ".", "Ver mi plan", true);
            case PRO_RECUPERADO -> new Copy("Tu PRO está al día",
                    "Recibimos tu pago de " + amount(notice) + ". " + taller + " tiene PRO hasta el " + date(notice)
                            + ". No tenés que hacer nada más.", "Ver mi plan", true);
            case COBRO_RECHAZADO -> new Copy("No pudimos cobrar tu PRO", notice.fecha() != null
                    ? "Mercado Pago rechazó el cobro de " + amount(notice) + ". Seguís con PRO hasta el " + date(notice)
                            + ". Revisá que tu medio de pago tenga saldo o cambialo desde Mercado Pago: "
                            + "el cobro se vuelve a intentar solo."
                    : "Mercado Pago rechazó el pago de " + amount(notice) + ", así que PRO todavía no está activo en "
                            + taller + ". Revisá tu medio de pago en Mercado Pago.", "Ver mi plan", false);
            case RENOVACION_CANCELADA -> new Copy("Se canceló la renovación de tu PRO",
                    "No se te vuelve a cobrar. " + taller + " sigue con PRO hasta el " + date(notice)
                            + " y después pasa al plan gratis. Tus datos quedan guardados.", "Ver mi plan", false);
            case PRO_POR_TERMINAR -> new Copy("Tu PRO termina el " + date(notice),
                    "Cancelaste la renovación, así que ese día " + taller + " pasa al plan gratis: " + libre
                            + ". Si querés seguir con PRO, suscribite de nuevo cuando termine.", "Ver planes", false);
            case PRO_TERMINADO -> new Copy("Tu PRO terminó",
                    taller + " pasó al plan gratis: " + libre
                            + ". Tus datos siguen guardados y podés volver a PRO cuando quieras.", "Volver a PRO", false);
            case PRUEBA_POR_TERMINAR -> new Copy("Tu prueba de PRO termina el " + date(notice),
                    "Después " + taller + " pasa al plan gratis: " + libre + ". Tus datos quedan guardados.",
                    "Ver planes", false);
            case PRECIO_POR_CAMBIAR -> new Copy("Tu PRO pasa a " + amount(notice) + " por mes",
                    "Ya pagaste todos los meses al precio fundador. Desde el cobro del " + date(notice) + ", " + taller
                            + " paga " + amount(notice) + " por mes. No tenés que hacer nada; si no querés seguir, "
                            + "podés cancelar la renovación antes desde Planes.", "Ver mi plan", false);
        };
    }

    private static String date(Notice notice) {
        return DATE.format(Objects.requireNonNull(notice.fecha(), "Notice date is required"));
    }

    /** "$ 24.900" with a no-break space, so the HTML never splits it; cents only when there are any. */
    private static String amount(Notice notice) {
        BigDecimal value = Objects.requireNonNull(notice.monto(), "Notice amount is required")
                .setScale(2, RoundingMode.HALF_UP);
        var symbols = DecimalFormatSymbols.getInstance(Locale.ROOT);
        symbols.setGroupingSeparator('.');
        symbols.setDecimalSeparator(',');
        String number = new DecimalFormat(value.stripTrailingZeros().scale() <= 0 ? "#,##0" : "#,##0.00", symbols)
                .format(value);
        return ("ARS".equals(notice.moneda()) ? "$" : notice.moneda()) + "\u00A0" + number;
    }

    private static String singleLine(String value) {
        return value.replaceAll("[\\p{Cc}\\p{Zl}\\p{Zp}\\s]+", " ").strip();
    }

    private static String escape(String value) {
        return HtmlUtils.htmlEscape(value, "UTF-8");
    }

    public record Content(String subject, String plainText, String html) {
        @Override public String toString() { return "SubscriptionEmailContent[redacted]"; }
    }
}
