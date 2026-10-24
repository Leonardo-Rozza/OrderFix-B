package com.leonardorozza.mvgrreparacionesbackend.service.notification;

import com.leonardorozza.mvgrreparacionesbackend.service.email.EmailDeliveryGuard;
import com.leonardorozza.mvgrreparacionesbackend.service.email.ResendEmailClient;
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Isolated registration only: no Boot application, scheduling, database or provider connection. */
class RepairReadyEmailTransportConfigurationTest {
    private static final String CAPTURE = "ordenfix.reparaciones.email.enabled";
    private static final String DELIVERY = "ordenfix.reparaciones.email.delivery-enabled";
    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withBean(EmailDeliveryGuard.class, EmailDeliveryTestFixtures::admitting)
            .withInitializer(context -> {
                context.getEnvironment().getPropertySources().remove("systemEnvironment");
                context.getEnvironment().getPropertySources().remove("systemProperties");
            })
            .withUserConfiguration(ResendRepairReadyEmailTransport.class);

    @Test void absentFlagsDoNotRegisterTheAdapterOrRequireAnyTransportDependency() {
        runner.run(context -> assertThat(context).hasNotFailed()
                .doesNotHaveBean(ResendRepairReadyEmailTransport.class).doesNotHaveBean(JavaMailSender.class));
    }

    @Test void enabledRepairDeliveryUsesHttpsWithoutAnySmtpBean() {
        var client = mock(ResendEmailClient.class);
        var prepared = mock(ResendEmailClient.Prepared.class);
        when(client.prepare(any())).thenReturn(prepared);
        when(client.send(prepared)).thenReturn(ResendEmailClient.Result.ACCEPTED);
        runner.withBean(ResendEmailClient.class, () -> client)
                .withPropertyValues("mail.enabled=true", CAPTURE + "=true", DELIVERY + "=true",
                        "ordenfix.recovery.quarantine=false", "mail.from=OrdenFix <no-reply@synthetic.invalid>",
                        "app.public-url=https://repair.synthetic.invalid")
                .run(context -> {
                    assertThat(context).hasNotFailed().hasSingleBean(RepairReadyEmailTransport.class)
                            .doesNotHaveBean(JavaMailSender.class);
                    var transport = context.getBean(RepairReadyEmailTransport.class);
                    assertThat(transport.getClass().getSimpleName()).isEqualTo("ResendRepairReadyEmailTransport");
                    assertThat(transport.send(new RepairReadyEmailTransport.Request(
                            "private-recipient@synthetic.invalid", "ABCD2345"), () -> true))
                            .isEqualTo(RepairReadyEmailTransport.Result.ACCEPTED);
                    verify(client, times(1)).prepare(any());
                    verify(client, times(1)).send(prepared);
                });
    }

    @ParameterizedTest
    @CsvSource({"false,true,true", "true,false,true", "true,true,false", "false,false,false"})
    void noFlagCanBypassTheOtherOptIns(boolean mail, boolean capture, boolean delivery) {
        runner.withPropertyValues("mail.enabled=" + mail, CAPTURE + "=" + capture, DELIVERY + "=" + delivery)
                .run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(ResendRepairReadyEmailTransport.class));
    }

    @Test void publicDefaultsRemainOffWithoutLoadingDeveloperImportsOrSecrets() {
        runner.withInitializer(context -> {
            try {
                // Plain properties never follow spring.config.import or developer credentials.
                var properties = PropertiesLoaderUtils.loadProperties(new FileSystemResource("src/main/resources/application.properties"));
                context.getEnvironment().getPropertySources().addLast(new PropertiesPropertySource("repair-ready-mail-public", properties));
            } catch (IOException failure) { throw new UncheckedIOException(failure); }
        }).run(context -> {
            assertThat(context).hasNotFailed().doesNotHaveBean(ResendRepairReadyEmailTransport.class);
            assertThat(context.getEnvironment().getProperty("mail.enabled", Boolean.class)).isFalse();
            assertThat(context.getEnvironment().getProperty(CAPTURE, Boolean.class)).isFalse();
            assertThat(context.getEnvironment().getProperty(DELIVERY, Boolean.class)).isFalse();
            assertThat(context.getEnvironment().getProperty("spring.config.import")).isNull();
            assertThat(context.getEnvironment().getProperty("SPRING_CONFIG_IMPORT")).isNull();
            assertThat(context.getEnvironment().getProperty("spring.mail.password")).isEmpty();
        });
    }

    @Test void explicitRegistrationDoesNoWorkAndQuarantineStillBlocksDirectInvocation() {
        var client = mock(ResendEmailClient.class);
        runner.withBean(ResendEmailClient.class, () -> client)
                .withPropertyValues("mail.enabled=true", CAPTURE + "=true", DELIVERY + "=true",
                        "ordenfix.recovery.quarantine=true", "mail.from=OrdenFix <no-reply@synthetic.invalid>",
                        "app.public-url=https://repair.synthetic.invalid")
                .run(context -> {
                    assertThat(context).hasNotFailed().hasSingleBean(ResendRepairReadyEmailTransport.class)
                            .hasSingleBean(RepairReadyEmailTransport.class);
                    verifyNoInteractions(client);
                    assertThat(context.getBean(RepairReadyEmailTransport.class).send(
                            new RepairReadyEmailTransport.Request("private-recipient@synthetic.invalid", "ABCD2345"), () -> true))
                            .isEqualTo(RepairReadyEmailTransport.Result.DISABLED);
                    verifyNoInteractions(client);
                });
    }
}
