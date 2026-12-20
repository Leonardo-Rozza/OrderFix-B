package com.leonardorozza.mvgrreparacionesbackend.auth.google;

import com.leonardorozza.mvgrreparacionesbackend.config.security.AuthenticatedUserPrincipal;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.BadRequestException;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.AuthToken;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Taller;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.TipoAuthToken;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.UserRole;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.AuthTokenRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.TallerRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.UserRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.AccountAccessExitService;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.AuthService;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.CambioPasswordService;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.CuentaService;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.PerfilService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.UUID;

import static com.leonardorozza.mvgrreparacionesbackend.auth.google.FakeGoogleTokenVerifier.credential;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** What an account without a password can and cannot do, with real JPA (H2) and only Google's verification faked. */
@SpringBootTest
@Import(GoogleAccountIT.FakeVerifierConfiguration.class)
class GoogleAccountIT {

    @TestConfiguration
    static class FakeVerifierConfiguration {
        @Bean @Primary GoogleTokenVerifier fakeGoogleTokenVerifier() { return new FakeGoogleTokenVerifier(); }
    }

    @Autowired UserRepository users;
    @Autowired TallerRepository talleres;
    @Autowired AuthTokenRepository tokens;
    @Autowired PasswordEncoder encoder;
    @Autowired CambioPasswordService cambioPassword;
    @Autowired CuentaService cuenta;
    @Autowired AuthService authService;
    @Autowired PerfilService perfil;
    @Autowired AccountAccessExitService accessExit;

    private User user(UserRole role, String sub, String hash) {
        Taller taller = talleres.save(Taller.builder().nombre("Taller").activo(true).build());
        return users.save(User.builder().username("Google User").email(UUID.randomUUID() + "@example.test").role(role)
                .password(hash).googleSub(sub).emailVerificado(true).active(true).taller(taller).build());
    }

    private com.leonardorozza.mvgrreparacionesbackend.service.dto.perfil.PerfilResponseDTO profileOf(User user) {
        var principal = new AuthenticatedUserPrincipal(user);
        com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantContext.setTallerId(user.getTaller().getId());
        try {
            return perfil.obtener(principal);
        } finally {
            com.leonardorozza.mvgrreparacionesbackend.config.tenant.TenantContext.clear();
        }
    }

    private static String sha256(String value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void theProfileTellsWhetherTheAccountHasAPassword() {
        User google = user(UserRole.ADMIN, "sub-" + UUID.randomUUID(), null);
        User regular = user(UserRole.ADMIN, null, encoder.encode("secret-123"));

        assertThat(profileOf(google).usuario().tienePassword()).isFalse();
        assertThat(profileOf(regular).usuario().tienePassword()).isTrue();
    }

    @Test
    void changingThePasswordWithoutHavingOneSaysSoWithAStableCode() {
        User google = user(UserRole.ADMIN, "sub-" + UUID.randomUUID(), null);

        assertThatThrownBy(() -> cambioPassword.cambiar(new AuthenticatedUserPrincipal(google), "whatever", "new-password-1"))
                .isInstanceOfSatisfying(BadRequestException.class, e -> {
                    assertThat(e.getCode()).isEqualTo("SIN_PASSWORD");
                    assertThat(e.getMessage()).contains("Olvidé mi contraseña");
                });
        assertThat(users.findById(google.getId()).orElseThrow().tienePassword()).isFalse();
    }

    @Test
    void forgotPasswordCreatesAPasswordForAGoogleOnlyAccount() throws Exception {
        User google = user(UserRole.ADMIN, "sub-" + UUID.randomUUID(), null);
        String rawToken = UUID.randomUUID().toString();
        tokens.save(AuthToken.builder().user(google).tipo(TipoAuthToken.RESET_PASSWORD).tokenHash(sha256(rawToken))
                .expiraEn(LocalDateTime.now().plusHours(1)).build());

        cuenta.resetPassword(rawToken, "brand-new-password");

        User updated = users.findById(google.getId()).orElseThrow();
        assertThat(updated.tienePassword()).isTrue();
        assertThat(updated.getGoogleSub()).isEqualTo(google.getGoogleSub());
        assertThat(updated.getTokenVersion()).isEqualTo(1L);
        assertThat(authService.login(google.getEmail(), "brand-new-password", "203.0.113.1").emailVerificado()).isTrue();
    }

    @Test
    void anEmployeeWithoutPasswordConfirmsTheAccessExitWithGoogle() {
        String sub = "sub-" + UUID.randomUUID();
        User employee = user(UserRole.USER, sub, null);

        assertThatThrownBy(() -> accessExit.deactivate(new AuthenticatedUserPrincipal(employee), "any-password", null))
                .isInstanceOfSatisfying(BadRequestException.class, e -> assertThat(e.getCode()).isEqualTo("PASSWORD_ACTUAL_INVALIDA"));
        assertThatThrownBy(() -> accessExit.deactivate(new AuthenticatedUserPrincipal(employee), null, credential("other-sub", employee.getEmail(), null)))
                .isInstanceOfSatisfying(BadRequestException.class, e -> assertThat(e.getCode()).isEqualTo("GOOGLE_CONFIRMACION_INVALIDA"));
        assertThat(users.findById(employee.getId()).orElseThrow().getActive()).isTrue();

        accessExit.deactivate(new AuthenticatedUserPrincipal(employee), null, credential(sub, employee.getEmail(), null));

        assertThat(users.findById(employee.getId()).orElseThrow().getActive()).isFalse();
    }

    @Test
    void aPasswordLoginForAGoogleOnlyAccountStaysIndistinguishableFromWrongCredentials() {
        User google = user(UserRole.ADMIN, "sub-" + UUID.randomUUID(), null);
        User regular = user(UserRole.ADMIN, null, encoder.encode("secret-123"));

        var onlyGoogle = org.junit.jupiter.api.Assertions.assertThrows(BadCredentialsException.class,
                () -> authService.login(google.getEmail(), "secret-123", "203.0.113.2"));
        var wrong = org.junit.jupiter.api.Assertions.assertThrows(BadCredentialsException.class,
                () -> authService.login(regular.getEmail(), "not-the-password", "203.0.113.2"));
        assertThat(onlyGoogle.getMessage()).isEqualTo(wrong.getMessage());
    }
}
