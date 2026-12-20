package com.leonardorozza.mvgrreparacionesbackend.auth.google;

import com.leonardorozza.mvgrreparacionesbackend.consent.ClientEvidence;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ConflictException;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ForbiddenException;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.ResourceNotFoundException;
import com.leonardorozza.mvgrreparacionesbackend.exceptions.TooManyLoginAttemptsException;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.AuthToken;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.Taller;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.User;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.EstadoSuscripcion;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.TipoAuthToken;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.UserRole;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.AuthTokenRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.SuscripcionRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.TallerRepository;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.UserRepository;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.AccountSessionPolicy;
import com.leonardorozza.mvgrreparacionesbackend.service.impl.AuthService;
import com.leonardorozza.mvgrreparacionesbackend.utils.jwt.JwtUtils;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static com.leonardorozza.mvgrreparacionesbackend.auth.google.FakeGoogleTokenVerifier.credential;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Real JPA (H2), JWT and session policy; only Google's token verification is faked. */
@SpringBootTest
@Import(GoogleLoginServiceIT.FakeVerifierConfiguration.class)
class GoogleLoginServiceIT {

    @TestConfiguration
    static class FakeVerifierConfiguration {
        @Bean @Primary GoogleTokenVerifier fakeGoogleTokenVerifier() { return new FakeGoogleTokenVerifier(); }
    }

    private static final String ADDRESS = "203.0.113.9";

    @Autowired GoogleLoginService service;
    @Autowired GoogleAuthProperties properties;
    @Autowired AuthService authService;
    @Autowired AccountSessionPolicy sessionPolicy;
    @Autowired JwtUtils jwt;
    @Autowired UserRepository users;
    @Autowired TallerRepository talleres;
    @Autowired SuscripcionRepository suscripciones;
    @Autowired AuthTokenRepository tokens;
    @Autowired PasswordEncoder encoder;

    private static String unique() { return UUID.randomUUID().toString().substring(0, 8); }

    private User existing(String email, UserRole role, boolean verified, boolean active, String hash) {
        Taller taller = talleres.save(Taller.builder().nombre("Taller " + unique()).activo(true).build());
        return users.save(User.builder().username("Existing").email(email).role(role).password(hash)
                .emailVerificado(verified).active(active).taller(taller).build());
    }

    private GoogleLoginRequest signIn(String sub, String email) {
        return new GoogleLoginRequest(credential(sub, email, "Nombre Google"), null, null, null, List.of());
    }

    private GoogleLoginResponse login(GoogleLoginRequest request) {
        return service.login(request, ADDRESS, ClientEvidence.NONE);
    }

    @Test
    void anUnknownGoogleUserGetsARegistrationPendingAnswerAndNothingIsCreated() {
        String email = "new-" + unique() + "@example.test";
        GoogleLoginResponse response = login(signIn("sub-" + unique(), email));

        assertThat(response.estado()).isEqualTo("REGISTRO_PENDIENTE");
        assertThat(response.email()).isEqualTo(email);
        assertThat(response.nombreSugerido()).isEqualTo("Nombre Google");
        assertThat(response.token()).isNull();
        assertThat(users.findByEmail(email)).isEmpty();
    }

    @Test
    void anUnknownGoogleUserWithAWorkshopNameIsRegisteredVerifiedWithoutPasswordAndSignedIn() {
        String email = "new-" + unique() + "@example.test";
        String sub = "sub-" + unique();
        GoogleLoginResponse response = login(new GoogleLoginRequest(credential(sub, email, "Ana Titular"),
                "Taller Ana", null, "1155550000", List.of()));

        assertThat(response.estado()).isEqualTo("SESION");
        assertThat(response.type()).isEqualTo("Bearer");
        assertThat(response.email()).isEqualTo(email);
        assertThat(response.emailVerificado()).isTrue();
        assertThat(jwt.verifyToken(response.token()).getSubject()).isEqualTo(email);
        User user = users.findByEmail(email).orElseThrow();
        assertThat(user.getGoogleSub()).isEqualTo(sub);
        assertThat(user.getPassword()).isNull();
        assertThat(user.getEmailVerificado()).isTrue();
        assertThat(user.getRole()).isEqualTo(UserRole.ADMIN);
        assertThat(user.getUsername()).isEqualTo("Ana Titular");
        assertThat(user.getTaller().getNombre()).isEqualTo("Taller Ana");
        assertThat(suscripciones.findByTallerId(user.getTaller().getId()).orElseThrow().getEstado())
                .isEqualTo(EstadoSuscripcion.TRIAL);
    }

    @Test
    void aGoogleOnlyUserCanComeBackBySubEvenIfTheirGoogleEmailChanged() {
        String email = "new-" + unique() + "@example.test";
        String sub = "sub-" + unique();
        login(new GoogleLoginRequest(credential(sub, email, "Ana"), "Taller", null, null, List.of()));

        GoogleLoginResponse again = login(signIn(sub, "renamed-" + unique() + "@example.test"));

        assertThat(again.estado()).isEqualTo("SESION");
        assertThat(again.email()).isEqualTo(email);
    }

    @Test
    void aSessionOfAPasswordlessAccountCanBeRefreshed() {
        String email = "new-" + unique() + "@example.test";
        GoogleLoginResponse first = login(new GoogleLoginRequest(credential("sub-" + unique(), email, "Ana"),
                "Taller", null, null, List.of()));
        User user = users.findByEmail(email).orElseThrow();

        var refreshed = sessionPolicy.refreshSession(user.getId(), user.getTaller().getId(), first.token());

        assertThat(refreshed.email()).isEqualTo(email);
    }

    @Test
    void anExistingVerifiedAccountIsLinkedKeepingItsPasswordAndSessions() {
        String email = "owner-" + unique() + "@example.test";
        User owner = existing(email, UserRole.ADMIN, true, true, encoder.encode("secret-123"));
        String sub = "sub-" + unique();

        GoogleLoginResponse response = login(signIn(sub, email));

        assertThat(response.estado()).isEqualTo("SESION");
        User linked = users.findById(owner.getId()).orElseThrow();
        assertThat(linked.getGoogleSub()).isEqualTo(sub);
        assertThat(encoder.matches("secret-123", linked.getPassword())).isTrue();
        assertThat(linked.getTokenVersion()).isZero();
    }

    @Test
    void anExistingUnverifiedAccountIsLinkedRemovingItsPasswordAndRevokingSessions() {
        String email = "squat-" + unique() + "@example.test";
        User squatted = existing(email, UserRole.ADMIN, false, true, encoder.encode("squatter-pass"));

        GoogleLoginResponse response = login(signIn("sub-" + unique(), email));

        assertThat(response.estado()).isEqualTo("SESION");
        User linked = users.findById(squatted.getId()).orElseThrow();
        assertThat(linked.getPassword()).isNull();
        assertThat(linked.getEmailVerificado()).isTrue();
        assertThat(linked.getTokenVersion()).isEqualTo(1L);
        // The squatter's password no longer opens anything.
        assertThatThrownBy(() -> authService.login(email, "squatter-pass", ADDRESS)).isInstanceOf(BadCredentialsException.class);
    }

    @Test
    void anAccountLinkedToAnotherGoogleIdentityIsNeverRelinked() {
        String email = "owner-" + unique() + "@example.test";
        User owner = existing(email, UserRole.ADMIN, true, true, encoder.encode("secret-123"));
        owner.setGoogleSub("sub-original");
        users.save(owner);

        assertThatThrownBy(() -> login(signIn("sub-other", email)))
                .isInstanceOfSatisfying(ConflictException.class, e -> assertThat(e.getCode()).isEqualTo("GOOGLE_CUENTA_YA_VINCULADA"));
        assertThat(users.findById(owner.getId()).orElseThrow().getGoogleSub()).isEqualTo("sub-original");
    }

    @Test
    void anEmployeeWithAPendingInvitationMustAcceptItFromTheEmail() {
        String email = "staff-" + unique() + "@example.test";
        User invited = existing(email, UserRole.USER, false, true, encoder.encode(UUID.randomUUID().toString()));
        tokens.save(AuthToken.builder().user(invited).tipo(TipoAuthToken.INVITACION).tokenHash(unique() + unique() + unique() + unique())
                .expiraEn(LocalDateTime.now().plusDays(3)).build());

        assertThatThrownBy(() -> login(signIn("sub-" + unique(), email)))
                .isInstanceOfSatisfying(ForbiddenException.class, e -> assertThat(e.getCode()).isEqualTo("INVITACION_PENDIENTE"));
        User untouched = users.findById(invited.getId()).orElseThrow();
        assertThat(untouched.getGoogleSub()).isNull();
        assertThat(untouched.getTokenVersion()).isZero();
    }

    @Test
    void anActiveEmployeeWhoAlreadyAcceptedCanSignInWithGoogle() {
        String email = "staff-" + unique() + "@example.test";
        existing(email, UserRole.USER, true, true, encoder.encode("secret-123"));

        assertThat(login(signIn("sub-" + unique(), email)).estado()).isEqualTo("SESION");
    }

    @Test
    void aDeactivatedUserIsRejectedLikeAPasswordLoginAndStaysUntouched() {
        String email = "gone-" + unique() + "@example.test";
        User gone = existing(email, UserRole.USER, true, false, encoder.encode("secret-123"));

        assertThatThrownBy(() -> login(signIn("sub-" + unique(), email))).isInstanceOf(BadCredentialsException.class);
        assertThat(users.findById(gone.getId()).orElseThrow().getGoogleSub()).isNull();
    }

    @Test
    void aWorkshopInClosureIsRejectedLikeAPasswordLogin() {
        String email = "closed-" + unique() + "@example.test";
        User owner = existing(email, UserRole.ADMIN, true, true, encoder.encode("secret-123"));
        Taller taller = owner.getTaller();
        taller.setActivo(false);
        talleres.save(taller);

        assertThatThrownBy(() -> login(signIn("sub-" + unique(), email))).isInstanceOf(BadCredentialsException.class);
    }

    @Test
    void anInvalidCredentialIsAnOpaque401() {
        assertThatThrownBy(() -> login(new GoogleLoginRequest("garbage", null, null, null, List.of())))
                .isInstanceOfSatisfying(GoogleCredentialInvalidException.class, e -> {
                    assertThat(e.getCode()).isEqualTo("GOOGLE_CREDENCIAL_INVALIDA");
                });
    }

    @Test
    void whenDisabledTheEndpointDoesNotExist() {
        properties.setEnabled(false);
        try {
            assertThatThrownBy(() -> login(signIn("sub-1", "x@example.test"))).isInstanceOf(ResourceNotFoundException.class);
        } finally {
            properties.setEnabled(true);
        }
    }

    @Test
    void repeatedFailuresForTheSameEmailAndAddressAreThrottled() {
        String email = "gone-" + unique() + "@example.test";
        existing(email, UserRole.USER, true, false, encoder.encode("secret-123"));
        GoogleLoginRequest request = signIn("sub-" + unique(), email);
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> login(request)).isInstanceOf(BadCredentialsException.class);
        }
        assertThatThrownBy(() -> login(request)).isInstanceOf(TooManyLoginAttemptsException.class);
    }

    @Test
    void aPasswordLoginForAnAccountWithoutPasswordAnswersLikeWrongCredentials() {
        String email = "google-" + unique() + "@example.test";
        login(new GoogleLoginRequest(credential("sub-" + unique(), email, "Ana"), "Taller", null, null, List.of()));

        assertThatThrownBy(() -> authService.login(email, "any-password", ADDRESS)).isInstanceOf(BadCredentialsException.class);
    }
}
