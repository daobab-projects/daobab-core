package io.daobab.target.buffer.single;

import io.daobab.converter.json.JsonProvider;
import io.daobab.model.Entity;
import io.daobab.model.Plate;
import io.daobab.model.TableColumn;
import io.daobab.query.base.Query;
import io.daobab.target.buffer.BufferQueryTarget;
import io.daobab.target.buffer.query.BufferQueryPlate;

import java.io.Serializable;
import java.util.List;
import java.util.Optional;

/**
 * A list of {@link Plate} rows - the result of a multi-column query - that can itself be queried again in memory.
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public interface Plates extends Serializable, List<Plate>, Cloneable, JsonProvider, BufferQueryTarget {

    /** These rows. */
    Plates findMany();

    /** The first row. */
    Optional<Plate> findFirst();

    /** Builds indexes on the columns, speeding up the following in-memory queries. */
    Plates calculateIndexes();

    /** Masks every row down to the given columns. */
    Plates sanitise(List<TableColumn> tableColumns);

    /** The number of rows. */
    long countAny();

    /** Whether there is any row. */
    default boolean exists() {
        return findFirst().isPresent();
    }

    /** The first row, or {@code null} when empty. */
    default Plate findOne() {
        return findFirst().orElse(null);
    }

    /** Another {@code Plates} over the same content; use {@link #clone()} for an independent list. */
    Plates copy();

    /** An independent copy of the list (the rows themselves are shared). */
    Plates clone();

    Plates orderAndLimit(Query<?, ?, ?> query);

    Plates limit(BufferQueryPlate query);

//    @SuppressWarnings("rawtypes")
//    default <F, R extends EntityRelation> List<F> getFieldList(Column<?, F, R> column) {
//        return stream().map(m -> m.getValue(column)).filter(Objects::nonNull).collect(Collectors.toList());
//    }

    <E extends Entity> List<Plate> filter(Query<E, ?, ?> query);

//    default Plates filterBySize(int from, int to) {
//        if (to == 0) return new PlateBuffer(Collections.emptyList());
//
//        int colSize = this.size();
//        if (to > colSize) {
//            to = colSize;
//        }
//        return new PlateBuffer(this.findMany().subList(from, to));
//    }

//    @SuppressWarnings("rawtypes")
//    default <F, R extends EntityRelation> List<F> getUniqueFieldList(Column<?, F, R> column) {
//        if (column == null) return Collections.emptyList();
//
//        Set<F> set = stream().map(m -> m.getValue(column)).filter(Objects::nonNull).collect(Collectors.toSet());
//        return new ArrayList<>(set);
//    }

}
