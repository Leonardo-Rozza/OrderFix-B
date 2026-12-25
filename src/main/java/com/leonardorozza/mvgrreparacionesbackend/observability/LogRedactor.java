package com.leonardorozza.mvgrreparacionesbackend.observability;

import java.util.List;
import java.util.regex.Pattern;

/**
 * Last barrier before a text reaches the log. It recognizes shapes (an email, a phone, a key), never a person's name: the code
 * that logs must not send names, and {@link JsonLogFormatter} leaves out the exception messages that could carry them.
 */
public final class LogRedactor {

    static final int LIMIT = 4_000;
    private static final String HIDDEN = "[oculto]";

    private record Rule(Pattern pattern, String replacement) {
        static Rule of(String regex, String replacement) {
            return new Rule(Pattern.compile(regex, Pattern.UNICODE_CASE), replacement);
        }
    }

    /** The order matters: whole sections first, then named values, then loose shapes. */
    private static final List<Rule> RULES = List.of(
            // PostgreSQL driver: the batch repeats the statement with its values and the detail shows the row.
            Rule.of("(?s)Batch entry \\d+ .*? was aborted", "Batch entry was aborted"),
            Rule.of("(?s)\\s*\\b(?:Detail|Detalle):\\s.*$", " [detalle oculto]"),
            Rule.of("(invalid input syntax for type [\\w ]+: )\"[^\"]*\"", "$1" + HIDDEN),
            Rule.of("((?:Value|input string): )\"[^\"]*\"", "$1" + HIDDEN),
            Rule.of("(/seguimiento/)[^/\\s?\"'{]+", "$1*"),
            Rule.of("(/[^\\s?\"']+)\\?[^\\s\"']+", "$1?" + HIDDEN),
            Rule.of("(?i)(?<![\\w-])([\\w-]*(?:authorization|cookie|signature)[\"']?\\s*[:=]\\s*)[^\\r\\n]+", "$1" + HIDDEN),
            Rule.of("(?i)(?<![\\w-])([\\w-]*(?:password|passwd|contrase[nñ]a|secret|token|pin|pindesbloqueo|patron|"
                    + "patrondesbloqueo|codigo[_-]?seguimiento|api[_-]?key|access[_-]?key)[\"']?\\s*[:=]\\s*)"
                    + "(?:\"(?:[^\"\\\\]|\\\\.)*\"|'[^']*'|[^\\s,;}\\])]+)", "$1" + HIDDEN),
            Rule.of("(?i)\\bbearer\\s+[\\w.~+/=-]+", "Bearer " + HIDDEN),
            Rule.of("\\beyJ[\\w-]+\\.[\\w-]+\\.[\\w-]*", HIDDEN),
            Rule.of("\\b(?:APP_USR-|TEST-|GOCSPX-|re_|sk_)[\\w-]{8,}", HIDDEN),
            Rule.of("[^\\s<>\"'=,;:()\\[\\]{}@]+@[\\w-]+(?:\\.[\\w-]+)+", "[email]"),
            // Three digits or more: long class and constraint names stay readable.
            Rule.of("(?<![\\w-])(?=[\\w-]*[a-z])(?=[\\w-]*[A-Z])(?=(?:[\\w-]*?\\d){3})[A-Za-z0-9_-]{32,}", HIDDEN),
            Rule.of("\\b[0-9a-f]{40,}\\b", HIDDEN),
            Rule.of("\\+\\d[\\d\\s().-]{6,17}\\d", "[teléfono]"),
            Rule.of("(?<![\\w.-])(?:549?\\d{10}|(?:11|[23]\\d)\\d{8})(?![\\w-])", "[teléfono]"),
            Rule.of("(?<![\\w.:-])\\(?0?(?:11|[23]\\d{1,3})\\)?[ -]\\d{2,4}[ -]\\d{3,4}(?:[ -]\\d{3,4})?(?![\\w:-])"
                    + "|(?<![\\w.:-])\\(0?(?:11|[23]\\d{1,3})\\) ?\\d{6,8}(?![\\w:-])", "[teléfono]"));

    private LogRedactor() { }

    public static String redact(String text) {
        if (text == null || text.isEmpty()) return text;
        // Cut before looking: the rules run on every line and must not depend on how long a text is.
        String result = text.length() > LIMIT ? text.substring(0, LIMIT) + " [cortado]" : text;
        for (Rule rule : RULES) result = rule.pattern().matcher(result).replaceAll(rule.replacement());
        return result;
    }
}
