package com.leonardorozza.mvgrreparacionesbackend.solicitudes;

import com.leonardorozza.mvgrreparacionesbackend.solicitudes.ConsumerRequestMailer.Account;
import com.leonardorozza.mvgrreparacionesbackend.solicitudes.ConsumerRequestMailer.Notice;
import org.springframework.web.util.HtmlUtils;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Same look as the other emails of the application. The requester never reads back what the form received, except the code. */
final class ConsumerRequestEmailTemplate {
    private static final String MOMENT = "dd/MM/yyyy HH:mm";
    private static final String DAY = "dd/MM/yyyy";

    private ConsumerRequestEmailTemplate() { }

    record Content(String subject, String plainText, String html) {
        @Override public String toString() { return "ConsumerRequestEmail[redacted]"; }
    }

    static Content forRequester(Notice notice, String contact) {
        String next = switch (notice.type()) {
            case BAJA_PLAN -> "Vamos a comprobar que la cuenta sea tuya y a cancelar los próximos cobros. Si podés entrar a OrdenFix,"
                    + " también lo cancelás vos en el momento desde Planes.";
            case BAJA_CUENTA -> "Vamos a comprobar que la cuenta sea tuya antes de cerrarla. Mientras tanto podés entrar y"
                    + " descargar una copia de tus datos desde Cuenta.";
            case ARREPENTIMIENTO -> "Vamos a revisar tu contratación y te respondemos a este email.";
        };
        return render("Recibimos tu pedido de " + notice.type().label(), notice.code(),
                "Guardá este código: es tu comprobante.", List.of(next,
                        "Si hace falta comprobar que sos vos, te escribimos por acá. Nunca te vamos a pedir la contraseña.",
                        "Si no hiciste este pedido, avisanos a " + contact + " y lo descartamos."));
    }

    static Content forOperator(Notice notice, Optional<Account> account, ZoneId zone) {
        List<String> lines = new ArrayList<>();
        lines.add("Lo pidió: " + notice.email() + ", el " + format(MOMENT, notice.receivedAt(), zone) + ".");
        lines.add(account.map(found -> describe(found, zone)).orElse("No hay ninguna cuenta con ese email."));
        if (notice.reason() != null) lines.add("Comentario: " + notice.reason());
        lines.add("Cualquiera puede escribir un email ajeno: comprobá quién lo pide antes de hacer algo.");
        lines.add("Si respondés este email, le llega a esa persona. Poné el código y borrá el texto citado: tiene datos del taller"
                + " que quizá no le corresponde ver.");
        return render("Pedido de " + notice.type().label() + " · " + notice.code(), notice.code(),
                "Hay un pedido para responder.", lines);
    }

    private static String describe(Account account, ZoneId zone) {
        String plan = account.plan() == null ? "sin plan registrado" : "plan " + account.plan() + ' ' + account.status();
        return "Es " + (account.owner() ? "titular" : "empleado") + " del taller " + account.workshop() + " (n.º "
                + account.workshopId() + "), " + plan + ". "
                + (account.renews() ? "El taller tiene una suscripción en Mercado Pago." : "El taller no tiene ninguna suscripción que se cobre.")
                + (account.lastPaymentAt() == null ? " Nunca pagó." : " Último pago: " + format(DAY, account.lastPaymentAt(), zone) + ".");
    }

    private static String format(String pattern, Instant moment, ZoneId zone) {
        return DateTimeFormatter.ofPattern(pattern).format(moment.atZone(zone));
    }

    private static Content render(String subject, String code, String lead, List<String> paragraphs) {
        String text = "OrdenFix · Gestión de reparaciones\n\n" + subject + "\n\nCódigo: " + code + "\n" + lead + "\n\n"
                + String.join("\n\n", paragraphs) + "\n";
        StringBuilder body = new StringBuilder();
        for (String paragraph : paragraphs) {
            body.append("<p style=\"margin:0 0 16px;font-size:16px;line-height:26px;color:#3F4652;overflow-wrap:anywhere;\">")
                    .append(escape(paragraph).replace("\n", "<br>")).append("</p>");
        }
        String html = """
                <!doctype html>
                <html lang="es-AR">
                <head>
                  <meta charset="UTF-8">
                  <meta name="viewport" content="width=device-width, initial-scale=1">
                  <title>%1$s</title>
                </head>
                <body style="margin:0;padding:0;background-color:#F4F5F7;color:#14161A;font-family:Arial,Helvetica,sans-serif;">
                  <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" border="0" style="width:100%%;background-color:#F4F5F7;">
                    <tr><td align="center" style="padding:32px 12px;">
                      <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" border="0" style="width:100%%;max-width:600px;">
                        <tr><td style="padding:0 8px 24px;font-size:24px;line-height:30px;font-weight:bold;letter-spacing:-0.6px;">Orden<span style="color:#FF6A1A;">Fix</span></td></tr>
                        <tr><td style="padding:28px 24px 12px;background-color:#FFFFFF;border:1px solid #E5E7EB;border-top:4px solid #FF6A1A;border-radius:16px;">
                          <h1 style="margin:0 0 20px;font-size:26px;line-height:33px;letter-spacing:-0.5px;color:#14161A;">%1$s</h1>
                          <p style="margin:0 0 8px;padding:16px;background-color:#F4F5F7;border-radius:10px;font-family:Menlo,Consolas,monospace;font-size:20px;line-height:26px;font-weight:bold;">%2$s</p>
                          <p style="margin:0 0 24px;font-size:14px;line-height:22px;color:#536175;">%3$s</p>
                          %4$s
                        </td></tr>
                        <tr><td align="center" style="padding:24px 12px 0;font-size:13px;line-height:21px;color:#536175;">OrdenFix · Gestión de reparaciones</td></tr>
                      </table>
                    </td></tr>
                  </table>
                </body>
                </html>
                """.formatted(escape(subject), escape(code), escape(lead), body);
        return new Content(subject, text, html);
    }

    private static String escape(String value) {
        return HtmlUtils.htmlEscape(value, "UTF-8");
    }
}
