package com.leonardorozza.mvgrreparacionesbackend.exceptions;

import org.junit.jupiter.api.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Two people acting on the same record at once: the loser gets a conflict it can act on, not an internal error. */
class SimultaneousChangeTest {
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new Racing())
            .setControllerAdvice(new GlobalExceptionHandler()).build();

    @Test
    void theRequestThatLosesTheRaceGetsAConflict() throws Exception {
        for (String cause : new String[]{"deleted", "locked"}) {
            mvc.perform(delete("/race/" + cause)).andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("CAMBIO_SIMULTANEO"))
                    .andExpect(jsonPath("$.message").value(
                            "Alguien cambió estos datos al mismo tiempo. Actualizá la pantalla e intentá nuevamente."));
        }
    }

    @RestController
    static class Racing {
        @DeleteMapping("/race/{cause}")
        void race(@PathVariable String cause) {
            if (cause.equals("deleted")) throw new ObjectOptimisticLockingFailureException(Object.class, 1L);
            throw new CannotAcquireLockException("deadlock");
        }
    }
}
