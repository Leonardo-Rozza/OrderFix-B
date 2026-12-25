package com.leonardorozza.mvgrreparacionesbackend.observability;

import org.slf4j.MDC;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.TaskDecorator;

import java.util.HashMap;

@Configuration
public class LogContextConfiguration {

    /** A payment notice is answered first and processed later: both parts keep the same code. */
    @Bean
    public TaskDecorator logContextTaskDecorator() {
        return task -> {
            var context = new HashMap<String, String>();
            for (String key : LogContext.KEYS) if (MDC.get(key) != null) context.put(key, MDC.get(key));
            return () -> {
                context.forEach(MDC::put);
                try { task.run(); } finally { LogContext.clear(); }
            };
        };
    }
}
