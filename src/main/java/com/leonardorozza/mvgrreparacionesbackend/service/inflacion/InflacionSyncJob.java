package com.leonardorozza.mvgrreparacionesbackend.service.inflacion;

import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.InflacionMensual;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.InflacionMensualRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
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

    /** 17:40 Argentine time; tests set the property to "-" so they never reach the real source. */
    @Scheduled(cron = "${inflacion.sync.cron:0 40 17 * * *}", zone = "America/Argentina/Buenos_Aires")
    @Transactional
    public void sincronizar() {
        try {
            Map<LocalDate, BigDecimal> values = client.fetch();
            LocalDateTime now = LocalDateTime.now(clock);
            int changed = 0;
            for (var entry : values.entrySet()) {
                InflacionMensual row = repository.findById(entry.getKey()).orElse(null);
                if (row == null) {
                    repository.save(new InflacionMensual(entry.getKey(), entry.getValue(), now));
                    changed++;
                } else if (row.getValor().compareTo(entry.getValue()) != 0) {
                    row.setValor(entry.getValue());
                    row.setActualizadoAt(now);
                    repository.save(row);
                    changed++;
                }
            }
            log.info("Inflation sync done: {} of {} months changed.", changed, values.size());
        } catch (RuntimeException failure) {
            // Never the body: the exception types carry none, and only the class name is logged.
            log.warn("Inflation sync failed ({}); stored values are kept.", failure.getClass().getSimpleName());
        }
    }
}
