package com.leonardorozza.mvgrreparacionesbackend.persistence.entity;

import com.leonardorozza.mvgrreparacionesbackend.config.security.AuthenticatedUserPrincipal;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums.UserRole;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UserGoogleLinkTest {
    private static User user(boolean verified, String password) {
        return User.builder().username("u").email("a@x.test").role(UserRole.ADMIN).password(password)
                .emailVerificado(verified).taller(Taller.builder().id(1L).nombre("T").activo(true).build()).build();
    }

    @Test
    void linkingAVerifiedAccountKeepsItsPasswordAndSessions() {
        User user = user(true, "hash");
        user.vincularGoogle("sub-1");
        assertThat(user.getGoogleSub()).isEqualTo("sub-1");
        assertThat(user.getPassword()).isEqualTo("hash");
        assertThat(user.getTokenVersion()).isZero();
        assertThat(user.getEmailVerificado()).isTrue();
    }

    @Test
    void linkingAnUnverifiedAccountRemovesThePasswordAndRevokesSessions() {
        User user = user(false, "hash");
        user.vincularGoogle("sub-1");
        assertThat(user.getPassword()).isNull();
        assertThat(user.tienePassword()).isFalse();
        assertThat(user.getTokenVersion()).isEqualTo(1L);
        assertThat(user.getEmailVerificado()).isTrue();
    }

    @Test
    void aBlankIdentityIsRejected() {
        assertThatThrownBy(() -> user(true, "hash").vincularGoogle(" ")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void anAccountWithoutPasswordStillBuildsAPrincipalThatCannotMatchAnyPassword() {
        User user = user(true, null);
        AuthenticatedUserPrincipal principal = new AuthenticatedUserPrincipal(user);
        assertThat(principal.getPassword()).isEmpty();
        assertThat(new BCryptPasswordEncoder().matches("anything", principal.getPassword())).isFalse();
    }
}
