package io.daobab.target.database.converter.type;


import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;

/**
 * Base converter for columns read from the database as a {@link LocalDateTime} (a {@link java.sql.Timestamp}
 * read in the default time zone and converted to it). Subclasses map that value to a concrete Daobab column
 * type {@code T}.
 *
 * @param <T> the Daobab column type produced from the {@code LocalDateTime} database value
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public abstract class TypeConverterLocalDateTimeBased<T> implements DatabaseTypeConverter<LocalDateTime, T> {

    /**
     * Reads the column as a {@link java.sql.Timestamp} in the default time zone and converts it to a
     * {@link LocalDateTime}, or {@code null} when the column is SQL NULL.
     * <p>
     * No {@link java.util.Calendar} is passed: the driver already reads in the default time zone, and a shared
     * calendar would be mutated concurrently by the driver (this converter is a per-target singleton).
     */
    public LocalDateTime readFromResultSet(ResultSet rs, int columnIndex) throws SQLException {
        java.sql.Timestamp date = rs.getTimestamp(columnIndex);
        return date == null ? null : date.toLocalDateTime();
    }


}
