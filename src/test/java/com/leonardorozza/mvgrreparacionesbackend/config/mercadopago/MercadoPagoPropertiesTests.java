package com.leonardorozza.mvgrreparacionesbackend.config.mercadopago;

import org.junit.jupiter.api.Test;
import org.springframework.boot.env.PropertiesPropertySourceLoader;
import org.springframework.core.io.FileSystemResource;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MercadoPagoPropertiesTests {

    @Test
    void integracionActivaAceptaSoloEndpointsSegurosYNormalizaMoneda() {
        MercadoPagoProperties properties = validProperties();
        properties.setCurrency(" ars ");

        properties.validateProductionConfiguration();

        assertThat(properties.getCurrency()).isEqualTo("ARS");
        assertThat(properties.getApiUrl()).isEqualTo("https://api.mercadopago.com");
    }

    /** Mercado Pago shows this text on the payment page, and Spring does not read .properties files as UTF-8. */
    @Test
    void elNombreDeLaSuscripcionLlegaConSusAcentos() throws IOException {
        var source = new PropertiesPropertySourceLoader()
                .load("main", new FileSystemResource("src/main/resources/application.properties")).getFirst();

        assertThat(String.valueOf(source.getProperty("mercadopago.reason")))
                .isEqualTo("${MP_REASON:OrdenFix PRO - Suscripción mensual}");
    }

    @Test
    void rechazaApiNoOficialParaNoFiltrarElAccessToken() {
        MercadoPagoProperties properties = validProperties();
        properties.setApiUrl("https://api.mercadopago.example");

        assertThatThrownBy(properties::validateProductionConfiguration)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("endpoint HTTPS oficial");
    }

    @Test
    void rechazaBackUrlSinHttps() {
        MercadoPagoProperties properties = validProperties();
        properties.setBackUrl("http://app.ordenfix.test/resultado");

        assertThatThrownBy(properties::validateProductionConfiguration)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("MP_BACK_URL");
    }

    @Test
    void laOfertaFundadoraTieneQueSerMasBarataYTenerPlazo() {
        MercadoPagoProperties properties = validProperties();
        founder(properties, "14900", 6, 20);
        properties.validateProductionConfiguration();

        founder(properties, "24900", 6, 20);
        rejectsFounder(properties);
        founder(properties, "14900", 0, 20);
        rejectsFounder(properties);
        founder(properties, "14900", 25, 20);
        rejectsFounder(properties);
        founder(properties, "14900", 6, -1);
        rejectsFounder(properties);

        // Sin cupo está apagada y lo demás no importa.
        founder(properties, "99999", 0, 0);
        properties.validateProductionConfiguration();
    }

    private static void founder(MercadoPagoProperties properties, String amount, int months, int quota) {
        properties.getFounder().setAmount(new java.math.BigDecimal(amount));
        properties.getFounder().setMonths(months);
        properties.getFounder().setQuota(quota);
    }

    private static void rejectsFounder(MercadoPagoProperties properties) {
        assertThatThrownBy(properties::validateProductionConfiguration)
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("MP_FOUNDER");
    }

    private MercadoPagoProperties validProperties() {
        MercadoPagoProperties properties = new MercadoPagoProperties();
        properties.setEnabled(true);
        properties.setAccessToken("TEST-token");
        properties.setWebhookSecret("webhook-secret");
        properties.setCollectorId(100200300L);
        properties.setApplicationId(12345678L);
        properties.setBackUrl("https://app.ordenfix.test/suscripcion/resultado");
        return properties;
    }
}
