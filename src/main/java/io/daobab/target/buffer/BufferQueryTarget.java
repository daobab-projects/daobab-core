package io.daobab.target.buffer;

import io.daobab.error.DaobabException;
import io.daobab.error.MandatoryColumn;
import io.daobab.model.*;
import io.daobab.statement.condition.SetField;
import io.daobab.statement.condition.SetFields;
import io.daobab.target.Target;
import io.daobab.target.buffer.query.*;
import io.daobab.target.buffer.single.Entities;
import io.daobab.target.buffer.transaction.OpenedTransactionBufferTarget;

import java.util.Collection;
import java.util.List;

/**
 * The query entry points of an in-memory target (an {@code EntityList}, a {@code PlateBuffer}, ...): the same
 * {@code select} / {@code insert} / {@code update} / {@code delete} API as a database target, answered from the
 * buffer instead of SQL. As there, a builder method only creates the query; {@code findMany()},
 * {@code findOne()} or {@code execute()} runs it.
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
@SuppressWarnings({"rawtypes", "unused"})
public interface BufferQueryTarget extends Target, BufferQueryHandler {


    /** Opens a transaction on the buffer; finish it with {@code commit()} or {@code rollback()}. */
    OpenedTransactionBufferTarget beginTransaction();

    /** Prepares an insert of the entity into the buffer; run it with {@code execute()}. */
    default <E extends Entity> BufferQueryInsert<E> insert(E entity) {
        return new BufferQueryInsert<>(this, entity);
    }

    /** Inserts every entity, one after another. */
    default <E extends Entity> boolean insertAll(Collection<E> entities) {
        //no buffer implements a transaction (beginTransaction() threw or returned null), so the entities are
        //inserted directly, as EntityList and NonHeapBuffer, which override this, do
        for (E entity : entities) {
            insert(entity).execute(false);
        }
        return true;
    }

    /**
     * As {@link #insertAll(Collection)}: a buffer has no transactions to commit, so {@code commitEvery} only has to
     * be at least 1. Every entity is inserted exactly once.
     */
    default <E extends Entity> boolean insertAll(Collection<E> entities, int commitEvery) {
        //the batch list used to be never emptied, so the entities already inserted were inserted again and again
        if (commitEvery < 1) {
            throw new DaobabException("commitEvery has to be at least 1, got %s", commitEvery);
        }
        return insertAll(entities);
    }

    /** Prepares an update of the entity's row (by its primary key), writing every other column - nulls included. */
    default <E extends PrimaryKey<E, F, ?>, F> BufferQueryUpdate<E> update(E entity) {
        return new BufferQueryUpdate<>(this, entity);
    }

    /** Prepares an update of an entity without a primary key; give it the columns ({@code set}) and a where clause. */
    default <E extends Entity> BufferQueryUpdate<E> updateWhole(E instanceToUpdate) {
        return new BufferQueryUpdate<>(this, instanceToUpdate, false);
    }


    /** Prepares {@code SET column = value} for the rows matching the where clause you add. */
    default <E extends Entity, F, R extends RelatedTo> BufferQueryUpdate<E> update(Column<E, F, R> column, F value) {
        SetFields sf = new SetFields().setValue(column, value);
        return new BufferQueryUpdate<>(this, sf);
    }

    /** Like {@link #update(Column, Object)}, for several columns of one table. */
    @SuppressWarnings("unchecked")
    default <E extends Entity> BufferQueryUpdate<E> update(SetField... sets) {
        SetFields sfs = new SetFields();

        for (SetField s : sets) {
            sfs.setValue(s.getField(), s.getValue());
        }
        return new BufferQueryUpdate<>(this, sfs);
    }

    /** Prepares an update setting every column of {@code set}. */
    default <E extends Entity> BufferQueryUpdate<E> update(SetFields set) {
        return new BufferQueryUpdate<>(this, set);
    }

    /** Selects a single column; {@code findMany()} returns its values. */
    default <E extends Entity, F> BufferQueryField<E, F> select(Column<E, F, ?> col) {
        return new BufferQueryField<>(this, col);
    }


    //=====  FIELD LIST ======
    /** Selects whole entities of the given table. */
    default <E extends Entity> BufferQueryEntity<E> select(E entity) {
        return new BufferQueryEntity<>(this, entity);
    }

    /** Selects the {@code rel} rows referring to {@code entity} - matched by the entity's primary key column. */
    default <E extends Entity & PrimaryKey<E, F, R>, T extends Entity & RelatedTo<T>, F, R extends RelatedTo<?>> BufferQueryEntity<T> selectRelated(E entity, T rel) {
        return select(rel).whereEqual(entity.colID().transformTo(rel), entity.getId());
    }

    //=====  ENTITY LIST ======
    /** Every entity of the table. */
    default <E extends Entity> Entities<E> findAll(E entity) {
        return new BufferQueryEntity<>(this, entity).findMany();
    }

    /** Every value of the column. */
    default <E extends Entity, F> List<F> findAll(Column<E, F, ?> column) {
        return new BufferQueryField<>(this, column).findMany();
    }

    /** The entity with the given primary key, or {@code null}. */
    default <E extends Entity & PrimaryKey<E, F, ? extends RelatedTo>, F> E findOneByPk(E entity, F id) {
        return new BufferQueryEntity<>(this, entity).whereEqual(entity.colID(), id).findOne();
    }

    /** The entities with the given primary key value. */
    default <E extends Entity & PrimaryKey<E, F, ? extends RelatedTo>, F> Entities<E> findManyByPk(E entity, F id) {
        return new BufferQueryEntity<>(this, entity).whereEqual(entity.colID(), id).findMany();
    }

    /** One column's value of the entity with the given primary key, or {@code null}. */
    default <E extends Entity & PrimaryKey<E, F, ?>, F, V> V findOneByPk(Column<E, V, ?> column, F id) {
        return new BufferQueryField<>(this, column).whereEqual(column.getInstance().colID(), id).findOne();
    }

    /** The entity with the given composite key, or {@code null}. */
    default <E extends Entity & PrimaryCompositeKey<E, K>, K extends Composite, K1 extends Composite> E findOneByPk(E entity, K1 key) {
        return new BufferQueryEntity<>(this, entity).whereEqual(entity.colCompositeId(), key).findOne();
    }

    /** The entities with the given composite key. */
    default <E extends Entity & PrimaryCompositeKey<E, K>, K extends Composite> Entities<E> findManyByPk(E entity, K key) {
        return new BufferQueryEntity<>(this, entity).whereEqual(entity.colCompositeId(), key).findMany();
    }

    /**
     * The entity with the given primary key, carrying only the given columns (the others stay {@code null}),
     * or {@code null} when there is none.
     */
    default <E extends Entity & PrimaryKey<E, F, ?>, F> E findFieldsByPk(F id, Column<E, ?, ?>... columns) {
        if (columns == null || columns.length == 0) throw new MandatoryColumn();
        BufferQueryPlate query = new BufferQueryPlate(this, columns).whereEqual(columns[0].getInstance().colID(), id);
        return query.findOneAs(columns[0].entityClass());
    }

    /** Like {@link #findFieldsByPk(Object, Column[])}, for a composite key. */
    default <E extends Entity & PrimaryCompositeKey<E, K>, K extends Composite> E findFieldsByPk(K key, Column<E, ?, ?>... columns) {
        if (columns == null || columns.length == 0) throw new MandatoryColumn();
        BufferQueryPlate query = new BufferQueryPlate(this, columns).whereEqual(columns[0].getInstance().colCompositeId(), key);
        return query.findOneAs(columns[0].entityClass());
    }

    /** Selects several columns; each result row is a {@link Plate}. */
    default BufferQueryPlate select(Column<?, ?, ?>... columns) {
        return new BufferQueryPlate(this, columns);
    }

    /** Selects every column of the given entities into {@link Plate} rows. */
    default BufferQueryPlate select(Entity... entities) {
        return new BufferQueryPlate(this, entities);
    }

    /** Like {@link #select(Column[])}. */
    default BufferQueryPlate select(List<? extends Column> columns) {
        return new BufferQueryPlate(this, columns);
    }

    /**
     * Prepares a delete of the entity, matched by its primary key; run it with {@code execute()}.
     *
     * @throws DaobabException when the entity has no primary key value
     */
    default <E extends PrimaryKey<E, F, ?>, F> BufferQueryDelete<E> deletePkEntity(E entity) {
        return primaryKeyDelete(this, entity);
    }

    /** Like {@link #deletePkEntity(PrimaryKey)}, matched by the entity's composite key. */
    default <E extends PrimaryCompositeKey<E, K>, K extends Composite> BufferQueryDelete<E> deletePkEntity(E entity) {
        //without the where a buffer deleted every entity of the table, not just this one
        return new BufferQueryDelete<>(this, entity).where(entity.getCompositeKeyWhere(entity));
    }

    private static <E extends PrimaryKey<E, F, ?>, F> BufferQueryDelete<E> primaryKeyDelete(BufferQueryTarget target, E entity) {
        F id = entity.getId();
        if (id == null) {
            throw new DaobabException("Cannot delete %s by its primary key: the key is null", entity.entityClass().getSimpleName());
        }
        return new BufferQueryDelete<>(target, entity).whereEqual(entity.colID(), id);
    }

    /**
     * Prepares a delete of the entity's rows matching the where clause you add; run it with {@code execute()}.
     * Unlike a database, a buffer does not refuse a delete without a where clause - it matches every entity.
     */
    default <E extends Entity> BufferQueryDelete<E> delete(E entity) {
        return new BufferQueryDelete<>(this, entity);
    }

    /** Deletes every entity of the collection from {@code target}, each matched by its primary key. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    default <E extends PrimaryKey<E, ?, ?>> void deleteCollection(BufferQueryTarget target, Collection<E> entityCollection) {
        //the deletes used to be only built, never executed, so nothing was deleted
        for (PrimaryKey entity : entityCollection) {
            primaryKeyDelete(target, entity).execute(false);
        }
    }

    /** The generator of new primary key values for the entity; override it for keys the buffer generates itself. */
    default <E extends Entity> BufferIdGeneratorSupplier getPrimaryKeyGenerator(E entity) {
        throw new DaobabException("Provide a getPrimaryKeyGenerator() method in " + this.getClass().getName());
    }


}
