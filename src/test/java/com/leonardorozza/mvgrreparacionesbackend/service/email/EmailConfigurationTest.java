package com.leonardorozza.mvgrreparacionesbackend.service.email;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.mail.autoconfigure.MailSenderAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.PropertiesPropertySource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;
import org.springframework.mail.javamail.JavaMailSender;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

class EmailConfigurationTest {
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(MailSenderAutoConfiguration.class))
            .withInitializer(app -> {
                // Load only the public contract, without developer imports or credentials.
                app.getEnvironment().getPropertySources().remove("systemEnvironment");
                app.getEnvironment().getPropertySources().remove("systemProperties");
                app.getEnvironment().getPropertySources()
                        .addLast(new PropertiesPropertySource("mail-contract", publicProperties()));
            });

    @Test
    void defaultsKeepEveryDeliveryGateOffWithoutLoadingLocalSecrets() {
        context.run(app -> {
            assertThat(app).hasNotFailed().doesNotHaveBean(JavaMailSender.class);
            for (String gate : new String[]{"mail.enabled", "ordenfix.reparaciones.email.enabled",
                    "ordenfix.reparaciones.email.delivery-enabled", "ordenfix.reparaciones.email.scheduler-enabled",
                    "ordenfix.cuenta.cierre.notifications-enabled", "ordenfix.cuenta.cierre.notifications-scheduled"}) {
                assertThat(app.getEnvironment().getProperty(gate, Boolean.class)).as(gate).isFalse();
            }
            assertThat(app.getEnvironment().getProperty("ordenfix.email.daily-attempt-limit", Integer.class)).isEqualTo(80);
            assertThat(app.getEnvironment().getProperty("ordenfix.email.recipient-cooldown-seconds", Integer.class)).isEqualTo(60);
            assertThat(app.getEnvironment().getProperty("management.health.mail.enabled", Boolean.class)).isFalse();
            assertThat(app.getEnvironment().getProperty("spring.config.import")).isNull();
            assertThat(app.getEnvironment().getProperty("SPRING_CONFIG_IMPORT")).isNull();
            assertThat(app.getEnvironment().getProperty("API_KEY_RESEND")).isNull();
            assertThat(app.getEnvironment().getProperty("MAIL_PASSWORD")).isNull();
        });
    }

    @Test
    void publicConfigurationContainsNoSmtpSettings() {
        assertThat(publicProperties().stringPropertyNames()).noneMatch(name -> name.startsWith("spring.mail."));
    }

    @Test
    void enabledHttpsConfigurationNeverAutoConfiguresASmtpSender() {
        context.withPropertyValues("API_KEY_RESEND=synthetic-resend-key", "MAIL_ENABLED=true",
                "MAIL_PASSWORD=synthetic-obsolete-password").run(app -> {
            assertThat(app).hasNotFailed().doesNotHaveBean(JavaMailSender.class);
            assertThat(app.getEnvironment().getProperty("mail.enabled", Boolean.class)).isTrue();
            assertThat(app.getEnvironment().getProperty("spring.mail.password")).isNull();
        });
    }

    @Test
    void explicitSenderAndPublicOriginOverridesRemainIndependentOfDeliveryGates() {
        context.withPropertyValues("MAIL_FROM=OrdenFix <sender@synthetic.invalid>",
                "APP_PUBLIC_URL=https://frontend.synthetic.invalid").run(app -> {
            assertThat(app).hasNotFailed();
            assertThat(app.getEnvironment().getProperty("mail.from")).isEqualTo("OrdenFix <sender@synthetic.invalid>");
            assertThat(app.getEnvironment().getProperty("app.public-url")).isEqualTo("https://frontend.synthetic.invalid");
            assertThat(app.getEnvironment().getProperty("mail.enabled", Boolean.class)).isFalse();
        });
    }

    private static Properties publicProperties() {
        try {
            return PropertiesLoaderUtils.loadProperties(new FileSystemResource("src/main/resources/application.properties"));
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }
}
