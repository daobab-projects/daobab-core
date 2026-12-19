package io.daobab.error;

/**
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 * @deprecated never thrown anymore: query values are bound as statement parameters instead of being checked for
 * injection attempts. Kept so code compiled against an earlier release still links.
 */
@Deprecated(since = "1.8.3", forRemoval = true)
public class SqlInjectionDetected extends DaobabException {

    private static final long serialVersionUID = 1L;

    public SqlInjectionDetected(String content) {
        super("SQL Injection attempt has been detected: " + content);
    }

}
