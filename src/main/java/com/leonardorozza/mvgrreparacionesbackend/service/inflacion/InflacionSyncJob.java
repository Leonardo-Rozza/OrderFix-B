package com.leonardorozza.mvgrreparacionesbackend.service.inflacion;

import com.leonardorozza.mvgrreparacionesbackend.observability.FailureCause;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.InflacionMensual;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.InflacionMensualRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * Daily upsert of the published monthly inflation. Requests never wait for the source: they read the table. A
 * failure keeps what is stored and logs one warning without the response body.
 */
@Component
@Slf4j
public class InflacionSyncJob {

    private final InflacionClient client;
    private final InflacionMensualRepository repository;
    private final Clock clock;

    @Autowired
    public InflacionSyncJob(InflacionMensualRepository repository, Clock clock) {
        this(new InflacionClient(), repository, clock);
    }

    InflacionSyncJob(InflacionClient client, InflacionMensualRepository repository, Clock clock) {
        this.client = client;
        this.repository = repository;
        this.clock = clock;
    }

    /**
     * 17:40 Argentine time; tests set the property to "-" so they never reach the real source. Deliberately not
     * transactional: no database connection is held during the HTTP call, and each month is saved on its own.
     */
    @Scheduled(cron = "${inflacion.sync.cron:0 40 17 * * *}", zone = "America/Argentina/Buenos_Aires")
    public void sincronizar() {
        try {
            Map<LocalDate, BigDecimal> values = client.fetch();
            LocalDateTime now = LocalDateTime.now(clock);
            int changed = 0;
            for (var entry : values.entrySet()) {
                BigDecimal value = entry.getValue().setScale(2, RoundingMode.HALF_UP); // the column's scale
                InflacionMensual row = repository.findById(entry.getKey()).orElse(null);
                if (row == null) {
                    repository.save(new InflacionMensual(entry.getKey(), value, now));
                    changed++;
                } else if (row.getValor().compareTo(value) != 0) {
                    row.setValor(value);
                    row.setActualizadoAt(now);
                    repository.save(row);
                    changed++;
                }
            }
            log.info("Inflation sync done: {} of {} months changed.", changed, values.size());
        } catch (InflacionUnavailableException unavailable) {
            log.warn("{} Stored values are kept.", unavailable.getMessage()); // its messages never carry the body
        } catch (RuntimeException failure) {
            log.warn("Inflation sync failed ({}); stored values are kept.", FailureCause.of(failure));
        }
    }
}
