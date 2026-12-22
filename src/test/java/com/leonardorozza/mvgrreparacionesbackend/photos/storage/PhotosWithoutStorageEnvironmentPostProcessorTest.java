package com.leonardorozza.mvgrreparacionesbackend.photos.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.logging.DeferredLogs;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.core.io.support.SpringFactoriesLoader;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(OutputCaptureExtension.class)
class PhotosWithoutStorageEnvironmentPostProcessorTest {
    private static final String FLAG = "photos.private.enabled";
    private static final String R2 = "photos.private.r2.";

    @Test
    void withoutAnyStorageSettingTheApplicationStartsWithPhotosOffAndSaysSo(CapturedOutput output) {
        var environment = process(blankStorage().withProperty(FLAG, "true"));
        assertThat(environment.getProperty(FLAG)).isEqualTo("false");
        assertThat(output).contains("R2_ACCOUNT_ID");
    }

    @ParameterizedTest
    @ValueSource(strings = {"account-id", "bucket", "access-key-id", "secret-access-key"})
    void anIncompleteStorageKeepsStoppingTheStart(String property) {
        var environment = process(blankStorage().withProperty(FLAG, "true").withProperty(R2 + property, "private-value"));
        assertThat(environment.getProperty(FLAG)).isEqualTo("true");
    }

    @ParameterizedTest
    @ValueSource(strings = {"false", "TRUE", " true "})
    void otherFlagsAreLeftForTheirOwnValidation(String flag) {
        assertThat(process(blankStorage().withProperty(FLAG, flag)).getProperty(FLAG)).isEqualTo(flag);
    }

    @Test
    void isRegisteredForTheApplicationStart() {
        assertThat(SpringFactoriesLoader.forDefaultResourceLocation()
                .load(EnvironmentPostProcessor.class,
                        SpringFactoriesLoader.ArgumentResolver.of(org.springframework.boot.logging.DeferredLogFactory.class, new DeferredLogs())
                                .and(org.springframework.boot.bootstrap.ConfigurableBootstrapContext.class, null)))
                .hasAtLeastOneElementOfType(PhotosWithoutStorageEnvironmentPostProcessor.class);
    }

    private static MockEnvironment blankStorage() {
        return new MockEnvironment().withProperty(R2 + "account-id", "").withProperty(R2 + "bucket", "")
                .withProperty(R2 + "access-key-id", "").withProperty(R2 + "secret-access-key", "");
    }

    private static MockEnvironment process(MockEnvironment environment) {
        var logs = new DeferredLogs();
        new PhotosWithoutStorageEnvironmentPostProcessor(logs).postProcessEnvironment(environment, new SpringApplication());
        logs.switchOverAll();
        return environment;
    }
}
