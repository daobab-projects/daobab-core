package io.daobab.result;

import io.daobab.error.NullFunction;
import io.daobab.model.Entity;
import io.daobab.target.buffer.nonheap.NonHeapEntities;
import io.daobab.target.buffer.single.Entities;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * The terminal calls of a query returning entities: each one runs the query.
 *
 * @param <E> the entity type
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
@SuppressWarnings("unused")
public interface EntitiesProvider<E extends Entity> {

    /** The class of the returned entities. */
    Class<E> getEntityClass();

    /** Runs the query and returns every matching entity (an empty list when none). */
    Entities<E> findMany();

    /** Runs the query and copies the result off the Java heap. */
    default NonHeapEntities<E> toNonHeap() {
        return new NonHeapEntities<>(findMany());
    }

    /** Runs the query and returns its first entity. */
    Optional<E> findFirst();

    /** Whether the query matches anything. */
    default boolean exists() {
        return findFirst().isPresent();
    }

    /** Runs the query and returns its first entity, or {@code null}. Further matches are ignored, not an error. */
    default E findOne() {
        return findFirst().orElse(null);
    }

    /** Runs the query and maps every entity. */
    default <M> FieldsProvider<M> map(Function<? super E, ? extends M> mapper) {
        if (mapper == null) throw new NullFunction();
        Entities<E> res = findMany();

        List<M> rv = new ArrayList<>();
        res.forEach(t -> rv.add(mapper.apply(t)));

        return new FieldsBuffer<>(rv);
    }

}
