package com.leonardorozza.mvgrreparacionesbackend.consent;

import com.leonardorozza.mvgrreparacionesbackend.config.security.AuthenticatedUserPrincipal;
import com.leonardorozza.mvgrreparacionesbackend.config.security.RateLimitProperties;
import com.leonardorozza.mvgrreparacionesbackend.consent.ConsentDtos.AcceptRequest;
import com.leonardorozza.mvgrreparacionesbackend.consent.ConsentDtos.AcceptanceView;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mock.web.MockHttpServletRequest;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** A double click races on the unique (user, document) key; the loser must still see the acceptance. */
class ConsentControllerRetryTest {
    private final ConsentService service = mock(ConsentService.class);
    private final ConsentController controller = new ConsentController(service, new RateLimitProperties());
    private final AuthenticatedUserPrincipal actor = mock(AuthenticatedUserPrincipal.class);
    private final AcceptRequest request = new AcceptRequest(List.of(7L));

    @Test
    void losingAConcurrentAcceptanceReturnsTheExistingOne() {
        var existing = List.of(new AcceptanceView(1, 7, "TERMINOS", "1.0", "Términos", "a".repeat(64),
                "REACEPTACION", Instant.EPOCH));
        when(service.accept(anyLong(), anyLong(), any(), any()))
                .thenThrow(new DataIntegrityViolationException("duplicate")).thenReturn(existing);

        var response = controller.accept(actor, request, new MockHttpServletRequest());

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).isEqualTo(existing);
    }

    @Test
    void aPersistentViolationIsRetriedOnlyOnce() {
        when(service.accept(anyLong(), anyLong(), any(), any()))
                .thenThrow(new DataIntegrityViolationException("other"));

        assertThatThrownBy(() -> controller.accept(actor, request, new MockHttpServletRequest()))
                .isInstanceOf(DataIntegrityViolationException.class);
        verify(service, times(2)).accept(anyLong(), anyLong(), any(), any());
    }
}
