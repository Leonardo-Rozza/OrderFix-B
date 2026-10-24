package com.leonardorozza.mvgrreparacionesbackend.service.email;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.FilterType;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

/** Scans the real email wiring, without database, developer credentials or provider requests. */
class ResendEmailConfigurationTest {
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withInitializer(app -> {
                app.getEnvironment().getPropertySources().remove("systemEnvironment");
                app.getEnvironment().getPropertySources().remove("systemProperties");
            })
            .withBean(EmailDeliveryGuard.class, () -> mock(EmailDeliveryGuard.class))
            .withUserConfiguration(EmailComponents.class);

    @Test void accountRuntimeUsesOnlyTheHttpsSender() {
        context.run(app -> {
            assertThat(app).hasNotFailed().hasSingleBean(EmailSender.class).hasSingleBean(ResendEmailClient.class);
            assertThat(app.getBean(EmailSender.class).getClass().getSimpleName()).isEqualTo("ResendEmailSender");
            assertThat(app.getBean(EmailSender.class)).hasFieldOrPropertyWithValue("enabled", false);
        });
    }

    @Test void missingApiKeyKeepsDisabledStartupHealthyButCannotPrepareDelivery() {
        context.withPropertyValues("MAIL_PASSWORD=synthetic-legacy-smtp-password").run(app -> {
            assertThat(app).hasNotFailed().hasSingleBean(ResendEmailClient.class);
            assertThatThrownBy(() -> app.getBean(ResendEmailClient.class).prepare(message()))
                    .isInstanceOf(IllegalStateException.class).hasMessage("Email transport is not configured.");
        });
    }

    @Test void apiKeyIsIndependentOfAnEmptyOrInvalidLegacySmtpPassword() {
        for (String legacy : new String[]{"", "invalid legacy SMTP password"}) {
            context.withPropertyValues("API_KEY_RESEND=synthetic-resend-key", "MAIL_PASSWORD=" + legacy).run(app -> {
                assertThat(app).hasNotFailed().hasSingleBean(ResendEmailClient.class);
                assertThatCode(() -> app.getBean(ResendEmailClient.class).prepare(message())).doesNotThrowAnyException();
            });
        }
    }

    private static ResendEmailClient.Message message() {
        return new ResendEmailClient.Message("sender@synthetic.invalid", "recipient@synthetic.invalid",
                "Verification", "text", "<p>Verification</p>");
    }

    @TestConfiguration(proxyBeanMethods = false)
    @ComponentScan(basePackageClasses = EmailSender.class,
            excludeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = EmailDeliveryGuard.class))
    static class EmailComponents { }
}
