package io.daobab.result;

import io.daobab.error.NullFunction;
import io.daobab.model.Plate;
import io.daobab.target.buffer.single.Plates;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * The terminal calls of a query returning rows of several columns ({@link Plate}s): each one runs the query.
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public interface PlateProvider {

    /** Runs the query and returns every row. */
    Plates findMany();

    /** Runs the query and returns its first row. */
    Optional<Plate> findFirst();

    /** Whether the query returns anything. */
    default boolean exists() {
        return findFirst().isPresent();
    }

    /** Runs the query and returns its first row, or {@code null}. */
    default Plate findOne() {
        return findFirst().orElse(null);
    }

    /** Runs the query and passes every row to the consumer. */
    default void forEach(Consumer<Plate> consumer) {
        findMany().forEach(consumer);
    }

    /**
     * Runs the query and reads its first row into a record, or {@code null}. The record's canonical constructor
     * takes the selected columns in order - a generated DTO fits a select of its entity's columns.
     */
    <R extends Record> R findOneRecords(Class<R> recordClass);

    /** Like {@link #findOneRecords(Class)}, for every row. */
    <R extends Record> List<R> findManyRecords(Class<R> recordClass);


    /** Runs the query and keeps the rows matching the predicate (filtered in Java, not in the query). */
    default FieldsProvider<Plate> filter(Predicate<Plate> predicate) {
        if (predicate == null) throw new NullFunction();
        List<Plate> rv = new ArrayList<>();
        findMany().forEach(r -> {
            if (predicate.test(r)) {
                rv.add(r);
            }
        });
        return new FieldsBuffer<>(rv);
    }


    /** Runs the query and maps every row. */
    default <M> FieldsProvider<M> map(Function<Plate, ? extends M> mapper) {
        List<Plate> res = findMany();
        if (mapper == null) return null;

        List<M> rv = new ArrayList<>();
        res.forEach(t -> rv.add(mapper.apply(t)));

        return new FieldsBuffer<>(rv);
    }
}
