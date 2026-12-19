package io.daobab.target.buffer.single;

import io.daobab.converter.json.JsonProvider;
import io.daobab.model.Entity;
import io.daobab.model.MapHandler;
import io.daobab.query.base.Query;
import io.daobab.result.EntitiesProvider;
import io.daobab.target.Target;
import io.daobab.target.buffer.BufferQueryTarget;
import io.daobab.target.buffer.multi.MultiEntityTarget;
import io.daobab.target.buffer.multi.SimpleMultiTarget;
import io.daobab.target.buffer.nonheap.NonHeapEntities;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * A list of entities - the result of a query - that is itself a query target: it can be queried again in memory
 * with the same API ({@code entities.select(tabCustomer).where(...).findMany()}).
 *
 * @param <E> the entity type
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public interface Entities<E extends Entity> extends EntitiesProvider<E>, Serializable, List<E>, Target, Cloneable, JsonProvider, BufferQueryTarget {

    /** The first entity, or {@code null} when empty. */
    default E findOne() {
        return findFirst().orElse(null);
    }

    /** Builds indexes on the columns, speeding up the following in-memory queries; returns the indexed list. */
    Entities<E> calculateIndexes();

    /** The class of the entities. */
    Class<E> getEntityClass();

    /** Copies the entities off the Java heap. */
    @Override
    default NonHeapEntities<E> toNonHeap() {
        return new NonHeapEntities<>(this);
    }

    /** Another {@code Entities} over the same content; use {@link #clone()} for an independent list. */
    Entities<E> copy();

    /** An independent copy of the list (the entities themselves are shared). */
    Entities<E> clone();

    /** Reloads the content from its source, for a list that has one; a plain list throws. */
    void refreshImmediately();

    /** The entities matching the query's where clause. */
    List<E> filter(Query<E, ?, ?> query);

    /** Combines this list with others into one target, to query them together (joins included). */
    default MultiEntityTarget joinEntities(Entities<? extends Entity>... targets) {
        List<Entities<? extends Entity>> list = new ArrayList<>();
        list.add(this);
        list.addAll(Arrays.asList(targets));
        return new SimpleMultiTarget(list);
    }

    /** Every entity as its map of values, keyed by field name. */
    default List<Map<String, Object>> toMapList() {
        return stream().map(e -> (MapHandler<E>) e).map(MapHandler::accessParameterMap).collect(Collectors.toList());
    }

}
