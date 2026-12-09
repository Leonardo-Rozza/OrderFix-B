package com.leonardorozza.mvgrreparacionesbackend.legal.manifest.persistence;

import com.leonardorozza.mvgrreparacionesbackend.legal.manifest.core.LegalManifestIssueCode;
import org.springframework.jdbc.core.JdbcTemplate;

/** Exact V42 delivery delta, independently measured without changing any historical profile. */
final class LegalV42RepairReadyDeliverySchema {
    static final String FLYWAY_SCRIPT = "V42__repair_ready_email_delivery.sql";
    static final int FLYWAY_CHECKSUM = -69752992;
    static final String MIGRATED = "a3470a2f4ded367c815fcea55c11c0186097a35c74489f266be30c8fb1c2dde2";
    static final String RESTORED = "e6be71a88b7236ae02533295c7e7e0eb76763ad1e11c9c90bb3dda1d3c514c41";

    private LegalV42RepairReadyDeliverySchema() { }

    static void verify(JdbcTemplate jdbc) {
        // The unchanged diagnostic projects every event column, constraint, index, ACL and trigger.
        String observed = LegalV41RepairReadySchema.snapshot(jdbc);
        if (!MIGRATED.equals(observed) && !RESTORED.equals(observed)) {
            throw new LegalEditorialOperationalException(LegalManifestIssueCode.SCHEMA_DRIFT, "database/schema");
        }
    }
}
