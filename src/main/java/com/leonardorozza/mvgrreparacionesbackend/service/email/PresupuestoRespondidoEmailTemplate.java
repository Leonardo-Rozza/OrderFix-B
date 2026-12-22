package com.leonardorozza.mvgrreparacionesbackend.service.email;

import org.springframework.web.util.HtmlUtils;

/** Short notice to the workshop owner: the customer answered a budget from the tracking page. */
public final class PresupuestoRespondidoEmailTemplate {
    private PresupuestoRespondidoEmailTemplate() { }

    public static Content content(String codigo, String equipo, boolean aprobado, String cuando, String link) {
        String decision = aprobado ? "aprobó" : "rechazó";
        String subject = "Tu cliente " + decision + " el presupuesto · " + codigo;
        String line = "Tu cliente " + decision + " el presupuesto de la reparación " + codigo + " (" + equipo
                + ") el " + cuando + ".";
        String plain = line + "\n\nVer la reparación: " + link + "\n";
        String html = """
                <!doctype html>
                <html lang="es"><head><meta charset="UTF-8"><title>%s</title></head>
                <body style="margin:0;padding:24px;background-color:#F4F5F7;color:#14161A;font-family:Arial,Helvetica,sans-serif;">
                  <div style="max-width:560px;margin:0 auto;padding:24px;background-color:#FFFFFF;border-top:4px solid #FF6A1A;">
                    <p style="margin:0 0 16px;font-size:16px;line-height:26px;">%s</p>
                    <p style="margin:0;"><a href="%s" style="font-size:16px;font-weight:bold;color:#B8430A;">Ver la reparación</a></p>
                  </div>
                </body></html>
                """.formatted(HtmlUtils.htmlEscape(subject), HtmlUtils.htmlEscape(line), HtmlUtils.htmlEscape(link));
        return new Content(subject, plain, html);
    }

    public record Content(String subject, String plainText, String html) { }
}
