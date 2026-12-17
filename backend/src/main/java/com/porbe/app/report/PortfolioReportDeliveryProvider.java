package com.porbe.app.report;

import com.porbe.app.config.WhatsAppProperties;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Locale;
import org.springframework.stereotype.Component;

/** Entrega informes mediante el servicio interno de WhatsApp Web. */
@Component
public class PortfolioReportDeliveryProvider {

    private static final String DISABLED_MESSAGE = "El servicio de WhatsApp Web está desactivado.";
    private static final DateTimeFormatter CAPTION_DATE =
            DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(Locale.forLanguageTag("es-CO"));

    private final WhatsAppWebClient client;
    private final WhatsAppProperties properties;

    public PortfolioReportDeliveryProvider(WhatsAppWebClient client, WhatsAppProperties properties) {
        this.client = client;
        this.properties = properties;
    }

    public Result deliver(PortfolioReport report, String recipient) {
        if (!configured()) {
            return new Result("NOT_CONFIGURED", DISABLED_MESSAGE);
        }
        if (recipient == null || recipient.isBlank()) {
            return new Result("NOT_CONFIGURED", "Configura al menos un destinatario activo.");
        }
        if (report.getImageData() == null || report.getImageData().length == 0) {
            throw new WhatsAppDeliveryException("El informe todavía no tiene una imagen lista para enviar.");
        }
        var caption = "Informe de " + report.getPortfolioName() + " · "
                + report.getFrom().format(CAPTION_DATE) + " al " + report.getTo().format(CAPTION_DATE);
        client.send(recipient.trim(), caption, report.filename("png"), report.getImageData());
        return new Result("SENT", "Informe enviado por WhatsApp Web.");
    }

    public boolean configured() {
        return properties.enabled();
    }

    public WhatsAppConnectionStatus connectionStatus() {
        return configured()
                ? client.status()
                : new WhatsAppConnectionStatus("DISABLED", false, null, null, DISABLED_MESSAGE, null);
    }

    public String channel() {
        return "WHATSAPP_WEB";
    }

    public WhatsAppConnectionStatus resetSession() {
        if (!configured()) throw new WhatsAppDeliveryException(DISABLED_MESSAGE);
        return client.resetSession();
    }

    /** Resultado de la entrega a un destinatario: SENT o NOT_CONFIGURED con su mensaje. */
    public record Result(String status, String message) {
    }
}
