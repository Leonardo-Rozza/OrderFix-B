package com.leonardorozza.mvgrreparacionesbackend.persistence.entity.enums;

/**
 * Estados del ciclo de vida de una reparación.
 *
 * <p>Las transiciones permitidas entre estados las define {@code TransicionesEstado};
 * el enum solo enumera los valores posibles. Los 5 estados originales
 * (INGRESADO, EN_PROCESO, ESPERANDO_REPUESTO, COMPLETADO, ENTREGADO) se conservan
 * para no romper datos existentes; el resto modela los caminos reales del rubro
 * ("no salió", "el cliente no aceptó", "qué hago con el equipo").
 */
public enum EstadoReparacion {
    INGRESADO("Ingresado"),                    // entró, sin diagnóstico
    EN_DIAGNOSTICO("En diagnóstico"),          // se está revisando para presupuestar
    PRESUPUESTADO("Presupuestado"),            // hay presupuesto, esperando que el cliente acepte/rechace
    EN_PROCESO("En proceso"),                  // presupuesto aprobado (o arreglo simple), reparando
    ESPERANDO_REPUESTO("Esperando repuesto"),  // falta una parte
    ESPERANDO_ADICIONAL("Esperando adicional"),// apareció trabajo extra, esperando aprobación
    NO_REPARABLE("No reparable"),              // diagnosticado, no tiene arreglo / no conviene
    COMPLETADO("Completado"),                  // reparado, listo para retirar
    LISTO_SIN_REPARAR("Listo sin reparar"),    // listo para devolver sin arreglo (rechazó presup. o no reparable)
    ENTREGADO("Entregado"),                    // el cliente lo retiró
    ABANDONADO("Abandonado"),                  // no lo retiró en el plazo definido
    CANCELADO("Cancelado");                    // anulado

    private final String etiqueta;

    EstadoReparacion(String etiqueta) {
        this.etiqueta = etiqueta;
    }

    /** Nombre para mostrar al usuario (único lugar donde se define). */
    public String etiqueta() {
        return etiqueta;
    }

    /**
     * Una orden cerrada ya no se edita: solo admite cobros y reclamos en garantía.
     * Coincide con los estados terminales de {@code TransicionesEstado}.
     */
    public boolean esCerrado() {
        return this == ENTREGADO || this == CANCELADO || this == ABANDONADO;
    }

    /**
     * Rechaza con 409 {@code REPARACION_CERRADA} cualquier cambio sobre una orden cerrada. Llamar con la
     * fila de la orden ya bloqueada, para que un cierre concurrente no se intercale con el cambio.
     */
    public void exigirAbierta() {
        if (esCerrado()) {
            throw new com.leonardorozza.mvgrreparacionesbackend.exceptions.ConflictException(
                    "REPARACION_CERRADA", mensajeOrdenCerrada());
        }
    }

    /** Mensaje para el usuario cuando se intenta modificar una orden cerrada. */
    public String mensajeOrdenCerrada() {
        return "La orden está en estado " + etiqueta + " y ya no se puede modificar. "
                + "Solo admite cobros y reclamos en garantía.";
    }
}
