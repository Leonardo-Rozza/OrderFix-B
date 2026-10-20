package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import com.leonardorozza.mvgrreparacionesbackend.service.email.EmailDeliveryGuard;
import com.leonardorozza.mvgrreparacionesbackend.support.EmailDeliveryTestFixtures;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.PropertiesPropertySource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;
import org.springframework.mail.javamail.JavaMailSender;

import java.io.IOException;
import java.io.UncheckedIOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/** Isolated registration only: no Boot application, scheduling, database or SMTP connection. */
class RepairReadyEmailTransportConfigurationTest {
    private static final String CAPTURE = "ordenfix.reparaciones.email.enabled";
    private static final String DELIVERY = "ordenfix.reparaciones.email.delivery-enabled";
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(EmailDeliveryGuard.class, EmailDeliveryTestFixtures::admitting)
            .withInitializer(context -> {
                context.getEnvironment().getPropertySources().remove("systemEnvironment");
                context.getEnvironment().getPropertySources().remove("systemProperties");
            })
            .withUserConfiguration(SmtpRepairReadyEmailTransport.class);

    @Test void absentFlagsDoNotRegisterTheAdapterOrRequireAnyTransportDependency() {
        runner.run(context -> assertThat(context).hasNotFailed()
                .doesNotHaveBean(SmtpRepairReadyEmailTransport.class).doesNotHaveBean(JavaMailSender.class));
    }

    @ParameterizedTest
    @CsvSource({"false,true,true", "true,false,true", "true,true,false", "false,false,false"})
    void noFlagCanBypassTheOtherOptIns(boolean mail, boolean capture, boolean delivery) {
        runner.withPropertyValues("mail.enabled=" + mail, CAPTURE + "=" + capture, DELIVERY + "=" + delivery)
                .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(SmtpRepairReadyEmailTransport.class));
    }

    @Test void publicDefaultsRemainOffWithoutLoadingDeveloperImportsOrSecrets() {
        runner.withInitializer(context -> {
            try {
                // Plain properties never follow spring.config.import or developer credentials.
                var properties = PropertiesLoaderUtils.loadProperties(new FileSystemResource("src/main/resources/application.properties"));
                context.getEnvironment().getPropertySources().addLast(new PropertiesPropertySource("repair-ready-mail-public", properties));
            } catch (IOException failure) { throw new UncheckedIOException(failure); }
        }).run(context -> {
            assertThat(context).hasNotFailed().doesNotHaveBean(SmtpRepairReadyEmailTransport.class);
            assertThat(context.getEnvironment().getProperty("mail.enabled", Boolean.class)).isFalse();
            assertThat(context.getEnvironment().getProperty(CAPTURE, Boolean.class)).isFalse();
            assertThat(context.getEnvironment().getProperty(DELIVERY, Boolean.class)).isFalse();
            assertThat(context.getEnvironment().getProperty("spring.config.import")).isNull();
            assertThat(context.getEnvironment().getProperty("SPRING_CONFIG_IMPORT")).isNull();
            assertThat(context.getEnvironment().getProperty("spring.mail.password")).isEmpty();
        });
    }

    @Test void explicitRegistrationDoesNoWorkAndQuarantineStillBlocksDirectInvocation() {
        var mail = mock(JavaMailSender.class);
        runner.withBean(JavaMailSender.class, () -> mail)
                .withPropertyValues("mail.enabled=true", CAPTURE + "=true", DELIVERY + "=true",
                        "ordenfix.recovery.quarantine=true", "mail.from=OrdenFix <no-reply@synthetic.invalid>",
                        "app.public-url=https://repair.synthetic.invalid")
                .run(context -> {
                    assertThat(context).hasNotFailed().hasSingleBean(SmtpRepairReadyEmailTransport.class)
                            .hasSingleBean(RepairReadyEmailTransport.class);
                    verifyNoInteractions(mail);
                    assertThat(context.getBean(RepairReadyEmailTransport.class).send(
                            new RepairReadyEmailTransport.Request("private-recipient@synthetic.invalid", "ABCD2345"), () -> true))
                            .isEqualTo(RepairReadyEmailTransport.Result.DISABLED);
                    verifyNoInteractions(mail);
                });
    }
}
