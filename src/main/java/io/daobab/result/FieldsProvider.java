package io.daobab.result;

import io.daobab.error.NullFunction;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * The terminal calls of a query returning single values (one column): each one runs the query.
 *
 * @param <F> the value type
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public interface FieldsProvider<F> {

    /** Runs the query and returns every value. */
    List<F> findMany();

    /** Runs the query and returns its first value. */
    Optional<F> findFirst();

    /** Whether the query returns anything. */
    default boolean exists() {
        return findFirst().isPresent();
    }

    /** Runs the query and returns its first value, or {@code null}. */
    default F findOne() {
        return findFirst().orElse(null);
    }

    /** Runs the query and keeps the values matching the predicate (filtered in Java, not in the query). */
    default FieldsProvider<F> filter(Predicate<? super F> predicate) {
        if (predicate == null) throw new NullFunction();
        List<F> rv = findMany()
                .stream()
                .filter(predicate)
                .collect(Collectors.toList());
        return new FieldsBuffer<>(rv);
    }

    /** Runs the query and maps every value. */
    default <M> FieldsBuffer<M> map(Function<? super F, ? extends M> mapper) {
        if (mapper == null) throw new NullFunction();
        return new FieldsBuffer<>(findMany()
                .stream()
                .map(mapper)
                .collect(Collectors.toList()));
    }

}
