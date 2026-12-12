package io.daobab.target.database.converter.standard;

import io.daobab.dict.DictDatabaseType;
import io.daobab.target.database.DataBaseTarget;
import io.daobab.target.database.converter.type.TypeConverterStringBased;

import java.util.UUID;

/**
 * Standard converter for {@link UUID} columns: the database {@code String} is parsed into a {@code UUID} on reading.
 * <p>
 * How a value is bound depends on the dialect. PostgreSQL has a native {@code uuid} type and refuses to compare it
 * with a {@code varchar} parameter, so there the {@code UUID} object itself is bound (as before 1.8.3). Every other
 * database gets the canonical text, which a {@code CHAR}/{@code VARCHAR} column stores as is and a native UUID type
 * (H2 {@code UUID}, SQL Server {@code uniqueidentifier}) converts. A PostgreSQL schema keeping UUIDs in a
 * {@code varchar} column needs its own converter (or the {@code stringtype=unspecified} connection property).
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public class StandardTypeConverterUUID extends TypeConverterStringBased<UUID> {

    private final DataBaseTarget target;

    /**
     * A converter binding the canonical text on every database.
     */
    public StandardTypeConverterUUID() {
        this(null);
    }

    /**
     * @param target the target whose dialect decides how a value is bound; {@code null} binds the canonical text
     */
    public StandardTypeConverterUUID(DataBaseTarget target) {
        this.target = target;
    }

    /**
     * Parses the stored string into a {@link UUID}, or {@code null}.
     */
    @Override
    public UUID convertReadingTarget(String from) {
        if (from == null) {
            return null;
        }
        return UUID.fromString(from);
    }

    /** Renders the {@link UUID} as a quoted SQL literal of its canonical text, or {@code null}. */
    @Override
    public String convertWritingTarget(UUID to) {
        return to == null ? null : StandardTypeConverterString.valueStringToSQL(to.toString());
    }

    /** Binds the {@link UUID} object on PostgreSQL and its canonical text elsewhere, or {@code null}. */
    @Override
    public Object convertWritingParameter(UUID to) {
        if (to == null) {
            return null;
        }
        return isPostgreSql() ? to : to.toString();
    }

    private boolean isPostgreSql() {
        return target != null && DictDatabaseType.PostgreSQL.equalsIgnoreCase(target.getDataBaseProductName());
    }
}
