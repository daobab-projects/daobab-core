package io.daobab.target.database.connection;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * A generated SQL statement together with the values of its {@code ?} placeholders, in placeholder order.
 * <p>
 * Every generation builds a new one, so the parameters never live on the query object: the same query run from
 * several threads at once, or used as a sub query of another one, always binds its own values.
 *
 * @param sql        the SQL text, with a {@code ?} placeholder per parameter
 * @param parameters the values to bind, in placeholder order; may contain {@code null}
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public record BoundSql(String sql, List<Object> parameters) {

    public BoundSql {
        //not List.copyOf: a null value is a legal parameter
        parameters = Collections.unmodifiableList(new ArrayList<>(parameters));
    }
}
