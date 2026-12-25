package com.leonardorozza.mvgrreparacionesbackend.service.dolar;

import com.leonardorozza.mvgrreparacionesbackend.observability.FailureCause;
import com.leonardorozza.mvgrreparacionesbackend.persistence.entity.CotizacionDolar;
import com.leonardorozza.mvgrreparacionesbackend.persistence.repository.CotizacionDolarRepository;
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
 * Daily upsert of the published dollar rate. Requests never wait for the source: they read the table. A failure
 * keeps what is stored and logs one warning without the response body; it never reaches startup or a request.
 */
@Component
@Slf4j
public class DolarSyncJob {

    private final DolarClient client;
    private final CotizacionDolarRepository repository;
    private final Clock clock;

    @Autowired
    public DolarSyncJob(CotizacionDolarRepository repository, Clock clock) {
        this(new DolarClient(), repository, clock);
    }

    DolarSyncJob(DolarClient client, CotizacionDolarRepository repository, Clock clock) {
        this.client = client;
        this.repository = repository;
        this.clock = clock;
    }

    /**
     * 20:15 Argentine time every day: the rate is published on weekday evenings, and a late publication is picked
     * up the next evening. Tests set the property to "-" so they never reach the real source. Deliberately not
     * transactional: no database connection is held during the HTTP call, and each day is saved on its own.
     */
    @Scheduled(cron = "${dolar.sync.cron:0 15 20 * * *}", zone = "America/Argentina/Buenos_Aires")
    public void sincronizar() {
        try {
            Map<LocalDate, BigDecimal> values = client.fetch();
            LocalDateTime now = LocalDateTime.now(clock);
            int changed = 0;
            for (var entry : values.entrySet()) {
                BigDecimal value = entry.getValue().setScale(2, RoundingMode.HALF_UP); // the column's scale
                CotizacionDolar row = repository.findById(entry.getKey()).orElse(null);
                if (row == null) {
                    repository.save(new CotizacionDolar(entry.getKey(), value, now));
                    changed++;
                } else if (row.getValor().compareTo(value) != 0) {
                    row.setValor(value);
                    row.setActualizadoAt(now);
                    repository.save(row);
                    changed++;
                }
            }
            log.info("Dollar rate sync done: {} of {} days changed.", changed, values.size());
        } catch (DolarUnavailableException unavailable) {
            log.warn("{} Stored values are kept.", unavailable.getMessage()); // its messages never carry the body
        } catch (RuntimeException failure) {
            log.warn("Dollar rate sync failed ({}); stored values are kept.", FailureCause.of(failure));
        }
    }
}
