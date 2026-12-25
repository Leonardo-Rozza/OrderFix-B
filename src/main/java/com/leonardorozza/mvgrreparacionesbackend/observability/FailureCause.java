package com.leonardorozza.mvgrreparacionesbackend.observability;

import org.springframework.web.client.RestClientResponseException;

import java.sql.SQLException;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

/**
 * Says why something failed without repeating what the failure said, because its message can carry a customer's data:
 * {@code DuplicateKeyException < PSQLException[23505] en ClienteService.crear:88}.
 */
public final class FailureCause {

    static final String OWN_CODE = "com.leonardorozza.mvgrreparacionesbackend.";
    private static final int CHAIN_LIMIT = 6;

    /** A failure that drops its cause at a private boundary keeps this text, made with {@link #of(Throwable)}. */
    public interface Origin {
        /** @return the safe text, or null when nothing else caused it. */
        String origin();
    }

    private FailureCause() { }

    public static String of(Throwable failure) {
        if (failure == null) return "sin causa";
        var text = new StringBuilder();
        String origin = null;
        StackTraceElement place = null;
        Set<Throwable> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Throwable current = failure; current != null && seen.size() < CHAIN_LIMIT && seen.add(current);
                current = current.getCause()) {
            if (!text.isEmpty()) text.append(" < ");
            text.append(name(current)).append(detail(current));
            StackTraceElement own = ownFrame(current);
            if (own != null) place = own; // The deepest one is the closest to the problem.
            if (origin == null && current instanceof Origin hidden) origin = hidden.origin();
        }
        if (place != null) {
            String type = place.getClassName();
            text.append(" en ").append(type.substring(type.lastIndexOf('.') + 1)).append('.')
                    .append(place.getMethodName()).append(':').append(place.getLineNumber());
        }
        if (origin != null) text.append("; origen: ").append(origin);
        return text.toString();
    }

    static boolean isOwnCode(StackTraceElement frame) {
        return frame.getClassName().startsWith(OWN_CODE) && !frame.getClassName().contains("$$");
    }

    private static String name(Throwable failure) {
        String type = failure.getClass().getName();
        return type.substring(type.lastIndexOf('.') + 1);
    }

    private static String detail(Throwable failure) {
        if (failure instanceof SQLException sql && sql.getSQLState() != null) return "[" + sql.getSQLState() + "]";
        if (failure instanceof RestClientResponseException answer) return "[" + answer.getStatusCode().value() + "]";
        return "";
    }

    private static StackTraceElement ownFrame(Throwable failure) {
        for (StackTraceElement frame : failure.getStackTrace()) if (isOwnCode(frame)) return frame;
        return null;
    }
}
