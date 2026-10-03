package com.leonardorozza.mvgrreparacionesbackend.service.email;

import org.springframework.web.util.HtmlUtils;

import java.util.Objects;

/** Pure presentation; the dedicated transport validates the bearer-link destination. */
public final class RepairReadyEmailTemplate {
    private RepairReadyEmailTemplate() { }

    public static Content completed(String trackingUrl) {
        Objects.requireNonNull(trackingUrl, "Tracking URL is required");
        String subject = "Reparación completada · OrdenFix";
        String introduction = "Se registró la finalización de su reparación.";
        String currentState = "Consulte el estado actual y el presupuesto en el siguiente enlace.";
        String action = "Consultar reparación";
        String safety = "No comparta este enlace.";
        String plainText = """
                OrdenFix · Gestión de reparaciones

                %s

                %s

                %s:
                %s

                %s
                """.formatted(introduction, currentState, action, trackingUrl, safety);
        String escapedLink = HtmlUtils.htmlEscape(trackingUrl);
        String html = """
                <!doctype html>
                <html lang="es">
                <head>
                  <meta charset="UTF-8">
                  <meta name="viewport" content="width=device-width, initial-scale=1">
                  <title>%s</title>
                </head>
                <body style="margin:0;padding:0;background-color:#EEF2F6;color:#0E1726;font-family:Arial,Helvetica,sans-serif;">
                  <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" border="0">
                    <tr><td align="center" style="padding:32px 12px;">
                      <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" border="0" style="width:100%%;max-width:600px;">
                        <tr><td style="padding:0 8px 24px;font-size:24px;font-weight:bold;">Orden<span style="color:#0B8076;">Fix</span></td></tr>
                        <tr><td style="padding:28px 24px;background-color:#FFFFFF;border:1px solid #E3E8EF;border-top:4px solid #0D9488;">
                          <h1 style="margin:0 0 24px;font-size:28px;line-height:35px;">Reparación completada</h1>
                          <p style="margin:0 0 16px;font-size:16px;line-height:26px;">%s</p>
                          <p style="margin:0 0 24px;font-size:16px;line-height:26px;">%s</p>
                          <table role="presentation" cellpadding="0" cellspacing="0" border="0">
                            <tr><td bgcolor="#0B8076" style="background-color:#0B8076;padding:15px 22px;">
                              <a href="%s" style="font-size:16px;font-weight:bold;color:#FFFFFF;text-decoration:none;">%s</a>
                            </td></tr>
                          </table>
                          <p style="margin:24px 0 8px;font-size:13px;line-height:21px;">Si el botón no funciona, copie este enlace en su navegador:</p>
                          <a href="%s" style="font-size:12px;line-height:20px;color:#0B6F66;overflow-wrap:anywhere;word-break:break-all;">%s</a>
                          <p style="margin:24px 0 0;font-size:13px;line-height:21px;">%s</p>
                        </td></tr>
                        <tr><td align="center" style="padding:24px 12px;font-size:12px;color:#536175;">OrdenFix · Gestión de reparaciones</td></tr>
                      </table>
                    </td></tr>
                  </table>
                </body>
                </html>
                """.formatted(subject, introduction, currentState, escapedLink, action, escapedLink, escapedLink, safety);
        return new Content(subject, plainText, html);
    }

    public record Content(String subject, String plainText, String html) {
        @Override public String toString() { return "RepairReadyEmailContent[redacted]"; }
    }
}
