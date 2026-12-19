package io.daobab.result.predicate;

import io.daobab.model.Column;
import io.daobab.model.Plate;
import io.daobab.model.RelatedTo;

import java.util.function.Function;

/**
 * How the in-memory predicates read a column's value from a row: from an entity, from a plate, or - off the heap -
 * from a row number. The reader is resolved once per condition and then applied to every row.
 *
 * @param <R> the row type
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
@FunctionalInterface
public interface RowValues<R> {

    /**
     * The reader of the column's value from a row.
     */
    Function<R, Object> reader(Column<?, ?, ?> column);

    /**
     * Rows that are entities.
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    static <R> RowValues<R> entities() {
        return column -> row -> ((Column) column).getValue((RelatedTo) row);
    }

    /**
     * Rows that are plates.
     */
    static <R extends Plate> RowValues<R> plates() {
        return column -> row -> row.getValue(column);
    }
}
