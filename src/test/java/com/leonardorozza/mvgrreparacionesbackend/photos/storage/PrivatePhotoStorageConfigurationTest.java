package com.leonardorozza.mvgrreparacionesbackend.photos.storage;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.MapPropertySource;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;

class PrivatePhotoStorageConfigurationTest {
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withUserConfiguration(PrivatePhotoStorageConfiguration.class);

    @Test
    void absentOrDisabledFeatureNeverRequiresCredentialsOrCreatesStorage() {
        context.run(app -> assertThat(app).hasNotFailed().doesNotHaveBean(PrivatePhotoStorage.class));
        context.withPropertyValues("photos.private.enabled=false").run(app ->
                assertThat(app).hasNotFailed().doesNotHaveBean(PrivatePhotoStorage.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"TRUE", "False", "1", "", " true "})
    void invalidFlagsCannotSilentlyDisableProtection(String value) {
        context.withInitializer(app -> app.getEnvironment().getPropertySources().addFirst(
                new MapPropertySource("raw-flag", Map.of("photos.private.enabled", value))))
                .run(app -> assertThat(app).hasFailed());
    }

    @Test
    void enabledProviderRequiresItsOwnCompleteSafeConfiguration() {
        context.withPropertyValues("photos.private.enabled=true").run(app -> {
            assertThat(app).hasFailed();
            assertThat(app.getStartupFailure()).hasRootCauseInstanceOf(IllegalArgumentException.class)
                    .hasRootCauseMessage("La configuración de almacenamiento privado no es válida.");
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"account-id=evil.example/x", "account-id=0123", "bucket=Bad_Bucket", "bucket=a/b", "bucket=",
            "access-key-id=bad key", "secret-access-key=bad secret", "secret-access-key="})
    void anInvalidValueStopsTheStartWithoutRevealingIt(String property) {
        validContext().withPropertyValues("photos.private.r2." + property).run(app -> {
            assertThat(app).hasFailed();
            assertThat(app.getStartupFailure()).hasRootCauseMessage("La configuración de almacenamiento privado no es válida.");
            assertThat(app.getStartupFailure().toString()).doesNotContain("bad secret", "bad key", "evil.example");
        });
    }

    @Test
    void enabledStorageIsCreatedWithoutNetworkAndClosedWithTheContext() {
        R2PrivatePhotoStorage[] created = new R2PrivatePhotoStorage[1];
        validContext().run(app -> {
            assertThat(app).hasNotFailed().hasSingleBean(PrivatePhotoStorage.class);
            created[0] = app.getBean(R2PrivatePhotoStorage.class);
            assertThat(created[0].toString()).isEqualTo("R2PrivatePhotoStorage[redacted]");
        });
        assertThatThrownBy(() -> created[0].find("opaque-key"))
                .isInstanceOfSatisfying(PrivatePhotoStorageException.class,
                        error -> assertThat(error.reason()).isEqualTo(PrivatePhotoStorageException.Reason.UNAVAILABLE));
    }

    @Test
    void explicitFixtureStorageDoesNotCreateAnR2ClientOrRequireItsCredentials() {
        PrivatePhotoStorage fake = mock(PrivatePhotoStorage.class);
        context.withBean(PrivatePhotoStorage.class, () -> fake).withPropertyValues("photos.private.enabled=true").run(app -> {
            assertThat(app).hasNotFailed().hasSingleBean(PrivatePhotoStorage.class);
            assertThat(app.getBean(PrivatePhotoStorage.class)).isSameAs(fake);
            assertThat(app).doesNotHaveBean(R2PrivatePhotoStorage.class);
        });
    }

    private ApplicationContextRunner validContext() {
        return context.withPropertyValues("photos.private.enabled=true",
                "photos.private.r2.account-id=0123456789abcdef0123456789abcdef", "photos.private.r2.bucket=synthetic-photos",
                "photos.private.r2.access-key-id=synthetic0access0key", "photos.private.r2.secret-access-key=synthetic-private-secret");
    }
}
