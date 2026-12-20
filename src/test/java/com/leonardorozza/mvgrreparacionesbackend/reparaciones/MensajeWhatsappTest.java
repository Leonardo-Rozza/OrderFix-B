package com.leonardorozza.mvgrreparacionesbackend.reparaciones;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;

class MensajeWhatsappTest {

    private static final String TRACK = "https://orden-fix.com.ar/seguimiento/abc123";

    @ParameterizedTest
    @EnumSource(EstadoReparacion.class)
    void everyStateReadsAsPlainSpanishWithoutTheEnumName(EstadoReparacion estado) {
        String mensaje = MensajeWhatsapp.armar("Ana", "Taller Sur", "Motorola", "Moto G84", estado, TRACK);

        assertThat(mensaje)
                .doesNotContain(estado.name())
                .doesNotContain("_")
                .doesNotContain("en estado")
                .doesNotContain("la orden")
                .startsWith("Hola Ana! Te escribimos de Taller Sur por tu Motorola Moto G84: ")
                .endsWith("Seguí el estado acá: " + TRACK);
    }

    @Test
    void readyAndDeliveredStatesTellTheCustomerWhatToDo() {
        assertThat(MensajeWhatsapp.armar("Ana", "Taller Sur", "Motorola", "Moto G84", EstadoReparacion.COMPLETADO, TRACK))
                .contains("ya está reparado y lo podés retirar.");
        assertThat(MensajeWhatsapp.armar("Ana", "Taller Sur", "Motorola", "Moto G84", EstadoReparacion.LISTO_SIN_REPARAR, TRACK))
                .contains("se devuelve sin reparar y ya lo podés retirar.");
        assertThat(MensajeWhatsapp.armar("Ana", "Taller Sur", "Motorola", "Moto G84", EstadoReparacion.PRESUPUESTADO, TRACK))
                .contains("tenemos el presupuesto y esperamos tu respuesta.");
    }

    @Test
    void missingWorkshopNameOrDeviceDataIsLeftOutInsteadOfPrintingNull() {
        String mensaje = MensajeWhatsapp.armar("Ana", "  ", null, "Moto G84", EstadoReparacion.EN_PROCESO, TRACK);

        assertThat(mensaje)
                .doesNotContain("null")
                .doesNotContain("  ")
                .startsWith("Hola Ana! Te escribimos por tu Moto G84: lo estamos reparando.");
    }

    @Test
    void missingDeviceFallsBackToAGenericWord() {
        assertThat(MensajeWhatsapp.armar("Ana", "Taller Sur", null, " ", EstadoReparacion.INGRESADO, TRACK))
                .startsWith("Hola Ana! Te escribimos de Taller Sur por tu equipo: ya lo recibimos en el taller.");
    }

    @Test
    void thePickupReminderSaysTheDeviceIsStillWaiting() {
        assertThat(MensajeWhatsapp.recordatorio("Ana", "Taller Sur", "Motorola", "Moto G84", EstadoReparacion.COMPLETADO, TRACK))
                .isEqualTo("Hola Ana! Te escribimos de Taller Sur por tu Motorola Moto G84: ya está reparado y sigue listo para que lo retires."
                        + " Seguí el estado acá: " + TRACK);
        assertThat(MensajeWhatsapp.recordatorio("Ana", "Taller Sur", "Motorola", "Moto G84", EstadoReparacion.LISTO_SIN_REPARAR, TRACK))
                .isEqualTo("Hola Ana! Te escribimos de Taller Sur por tu Motorola Moto G84: se devuelve sin reparar y sigue listo para que lo retires."
                        + " Seguí el estado acá: " + TRACK);
    }

    @ParameterizedTest
    @EnumSource(value = EstadoReparacion.class, mode = EnumSource.Mode.EXCLUDE, names = {"COMPLETADO", "LISTO_SIN_REPARAR"})
    void onlyReadyStatesHaveAPickupReminder(EstadoReparacion estado) {
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> MensajeWhatsapp.recordatorio("Ana", "Taller Sur", "Motorola", "Moto G84", estado, TRACK))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
