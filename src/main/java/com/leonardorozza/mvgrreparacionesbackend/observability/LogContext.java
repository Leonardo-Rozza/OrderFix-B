package com.leonardorozza.mvgrreparacionesbackend.observability;

import org.slf4j.MDC;

import java.util.List;

/** What every line of a request says besides its text. Only identifiers: never a name nor an email. */
public final class LogContext {

    public static final String SUPPORT_CODE = "supportCode";
    public static final String WORKSHOP = "workshopId";
    public static final String USER = "userId";
    static final List<String> KEYS = List.of(SUPPORT_CODE, WORKSHOP, USER);

    private LogContext() { }

    /** {@link RequestLogFilter} removes it when the request ends. */
    public static void identify(Long workshopId, Long userId) {
        put(WORKSHOP, workshopId);
        put(USER, userId);
    }

    static void clear() { KEYS.forEach(MDC::remove); }

    private static void put(String key, Long value) {
        if (value == null) MDC.remove(key);
        else MDC.put(key, value.toString());
    }
}
