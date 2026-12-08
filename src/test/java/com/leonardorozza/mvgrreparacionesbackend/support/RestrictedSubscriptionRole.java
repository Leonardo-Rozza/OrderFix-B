package com.leonardorozza.mvgrreparacionesbackend.support;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.List;

/**
 * Fixture grants for an application role that may use the ordinary subscription columns only.
 * The protected paid columns (pro_paid_through, pro_paid_provider_link_id) and table-wide DELETE
 * are deliberately never granted: those privileges belong to the exact production ACL contract.
 */
public final class RestrictedSubscriptionRole {
    /** Fixed inventory of ordinary columns; protected paid-period columns are excluded on purpose. */
    public static final List<String> ORDINARY_COLUMNS = List.of(
            "id", "taller_id", "plan", "estado", "fecha_inicio", "fecha_fin_trial", "proximo_cobro",
            "consumo_mes", "reparaciones_mes", "mp_preapproval_id", "mp_payer_id", "mp_status",
            "mp_external_reference", "mp_checkout_init_point", "mp_next_payment_at", "mp_last_payment_at",
            "mp_last_authorized_payment_id", "created_at", "updated_at");
    public static final List<String> PROTECTED_COLUMNS = List.of("pro_paid_through", "pro_paid_provider_link_id");

    private RestrictedSubscriptionRole() { }

    /** Grants fixed ordinary-column SELECT/INSERT/UPDATE on public.suscripciones to an existing role. */
    public static void grant(JdbcTemplate owner, String role) {
        String columns = String.join(",", ORDINARY_COLUMNS);
        owner.execute("GRANT SELECT (" + columns + "), INSERT (" + columns + "), UPDATE (" + columns
                + ") ON TABLE public.suscripciones TO " + role);
    }
}
