package io.daobab.target.database;

import io.daobab.converter.json.JsonConverterManager;
import io.daobab.error.DaobabException;
import io.daobab.error.MandatoryColumn;
import io.daobab.model.*;
import io.daobab.statement.condition.SetField;
import io.daobab.statement.condition.SetFields;
import io.daobab.target.Target;
import io.daobab.target.buffer.single.Entities;
import io.daobab.target.database.converter.DatabaseConverterManager;
import io.daobab.target.database.converter.dateformat.DatabaseDateConverter;
import io.daobab.target.database.query.*;
import io.daobab.target.database.query.frozen.FrozenDataBaseQueryBase;
import io.daobab.target.database.query.frozen.NativeDataBaseQueryEntity;
import io.daobab.target.database.query.frozen.NativeDataBaseQueryField;
import io.daobab.target.database.query.frozen.NativeDataBaseQueryPlate;
import io.daobab.target.database.transaction.OpenTransactionDataBaseTargetImpl;
import io.daobab.target.database.transaction.OpenedTransactionDataBaseTarget;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * The query entry points of a database target: {@code select}, {@code insert}, {@code update}, {@code delete},
 * the {@code find...} shortcuts and native SQL.
 * <p>
 * The builder methods only create a query; nothing reaches the database until a terminal call -
 * {@code findMany()}/{@code findOne()} for a select, {@code execute()} for a change:
 * <pre>{@code
 * List<Customer> wilsons = db.select(tabCustomer)
 *     .whereEqual(tabCustomer.colLastName(), "WILSON")
 *     .findMany();
 * }</pre>
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
@SuppressWarnings({"unused", "rawtypes"})
public interface QueryTarget extends Target, QueryDataBaseHandler, FrozenQueryBufferProvider {

    /** Opens a transaction; run queries on the returned target and finish with {@code commit()} or {@code rollback()}. */
    OpenTransactionDataBaseTargetImpl beginTransaction();

    /** Whether every executed SQL is logged. */
    boolean getShowSql();

    /** The converters translating column values to and from JDBC. */
    default DatabaseConverterManager getConverterManager() {
        return null;
    }

    /** The columns of the entity's table, in table order. */
    List<TableColumn> getColumnsForTable(final ColumnsProvider entity);

    /**
     * Prepares an insert of every column of the entity; run it with {@code execute()}, which returns the stored
     * entity (with a generated key, if any).
     */
    default <E extends Entity> DataBaseQueryInsert<E> insert(E entity) {
        return new DataBaseQueryInsert<>(this, entity);
    }

    /**
     * Inserts every entity of the collection as one unit of work: either all of them are stored, or none is.
     * <p>
     * When a transaction is already open on this target the inserts join it and the caller keeps control of the
     * commit. Otherwise a transaction is opened here, committed once at the end, and rolled back when any insert
     * fails - either way its connection is returned.
     *
     * @param entities the entities to insert
     * @return {@code true} when every entity was stored
     */
    default <E extends Entity> boolean insertAll(Collection<? extends E> entities) {
        return storeAll(entities, false);
    }

    /**
     * Inserts every entity of the collection in transactions of at most {@code commitEvery} entities each, so a
     * long batch does not have to be committed (or rolled back) as a whole. Every entity is inserted exactly
     * once; a failing batch is rolled back and stops the run, leaving the batches committed before it in place.
     *
     * @param entities    the entities to insert
     * @param commitEvery how many entities one transaction may hold, at least 1
     * @return {@code true} when every entity was stored
     */
    default <E extends Entity> boolean insertAll(Collection<? extends E> entities, int commitEvery) {
        return storeAllInBatches(entities, commitEvery, false);
    }


    /** Like {@link #insert(Entity)}, but the row replaces an existing one with the same key ({@code REPLACE}). */
    default <E extends Entity> DataBaseQueryInsert<E> replace(E entity) {
        return new DataBaseQueryInsert<>(this, entity)
                .setMode(DataBaseQueryInsert.MODE_REPLACE);

    }

    /** A {@code REPLACE} of the given columns only, taking their values from the entity they belong to. */
    default <E extends Entity> DataBaseQueryInsert<E> replace(Column<E, ?, ?>... columns) {
        return new DataBaseQueryInsert<>(this, columns)
                .setMode(DataBaseQueryInsert.MODE_REPLACE);
    }

    /** Like {@link #insertAll(Collection)}, but every entity replaces the row it collides with. */
    default <E extends Entity> boolean replaceAll(Collection<E> entities) {
        return storeAll(entities, true);
    }

    /** Like {@link #insertAll(Collection, int)}, but every entity replaces the row it collides with. */
    default <E extends Entity> boolean replaceAll(Collection<? extends E> entities, int commitEvery) {
        return storeAllInBatches(entities, commitEvery, true);
    }

    /**
     * Stores the whole collection in a single transaction, joining the one already open on this target when
     * there is one.
     */
    private <E extends Entity> boolean storeAll(Collection<? extends E> entities, boolean replace) {
        if (isTransactionActive()) {
            //already inside a transaction: join it and let its owner decide when to commit
            storeEach(this, entities, replace);
            return true;
        }
        OpenedTransactionDataBaseTarget transaction = beginTransaction();
        try {
            storeEach(transaction, entities, replace);
            transaction.commit();
            return true;
        } catch (RuntimeException e) {
            //without this a failing batch left its connection open, holding the transaction and its locks
            transaction.rollback();
            throw e;
        }
    }

    /**
     * Stores the collection in consecutive transactions of {@code commitEvery} entities. The batch list is
     * emptied after every commit - keeping the already stored entities in it inserted them again and again.
     */
    private <E extends Entity> boolean storeAllInBatches(Collection<? extends E> entities, int commitEvery, boolean replace) {
        if (commitEvery < 1) {
            throw new DaobabException("commitEvery has to be at least 1, got %s", commitEvery);
        }
        List<E> batch = new ArrayList<>(commitEvery);
        for (E entity : entities) {
            batch.add(entity);
            if (batch.size() == commitEvery) {
                storeAll(batch, replace);
                batch.clear();
            }
        }
        if (!batch.isEmpty()) {
            storeAll(batch, replace);
        }
        return true;
    }

    private <E extends Entity> void storeEach(QueryTarget target, Collection<? extends E> entities, boolean replace) {
        for (E entity : entities) {
            DataBaseQueryInsert<E> queryInsert = new DataBaseQueryInsert<>(target, entity);
            if (replace) {
                queryInsert.setMode(DataBaseQueryInsert.MODE_REPLACE);
            }
            queryInsert.execute(false);
        }
    }

    /** Prepares an update of the entity's row (by its primary key), writing every other column - nulls included. */
    default <E extends PrimaryKey<E, F, ?>, F> DataBaseQueryUpdate<E> update(E entity) {
        return new DataBaseQueryUpdate<>(this, entity);
    }

    /** Prepares an update of an entity without a primary key; give it the columns ({@code set}) and a where clause. */
    default <E extends Entity> DataBaseQueryUpdate<E> updateWhole(E instanceToUpdate) {
        return new DataBaseQueryUpdate<>(this, instanceToUpdate, false);
    }


    /**
     * Prepares {@code UPDATE ... SET column = value}. Add a where clause before {@code execute()}: an update
     * without one is refused.
     */
    default <E extends Entity, F, R extends RelatedTo> DataBaseQueryUpdate<E> update(Column<E, F, R> column, F value) {
        SetFields sf = new SetFields().setValue(column, value);
        return new DataBaseQueryUpdate<>(this, sf);
    }

    /** Like {@link #update(Column, Object)}, for several columns of one table. */
    @SuppressWarnings("unchecked")
    default <E extends Entity> DataBaseQueryUpdate<E> update(SetField... sets) {
        SetFields sfs = new SetFields();

        for (SetField s : sets) {
            sfs.setValue(s.getField(), s.getValue());
        }
        return new DataBaseQueryUpdate<>(this, sfs);
    }

    /** Prepares an update setting every column of {@code set}. */
    default <E extends Entity> DataBaseQueryUpdate<E> update(SetFields set) {
        return new DataBaseQueryUpdate<>(this, set);
    }

    /** Selects a single column; {@code findMany()} returns its values. */
    default <E extends Entity, F> DataBaseQueryField<E, F> select(Column<E, F, ?> col) {
        return new DataBaseQueryField<>(this, col);
    }

    //=====  FIELD LIST ======
    /** Selects whole entities of the given table. */
    default <E extends Entity> DataBaseQueryEntity<E> select(E entity) {
        return new DataBaseQueryEntity<>(this, entity);
    }

    /** Selects the {@code rel} rows referring to {@code entity} - matched by the entity's primary key column. */
    default <E extends Entity & PrimaryKey<E, F, R>, T extends Entity & RelatedTo<T>, F, R extends RelatedTo<?>> DataBaseQueryEntity<T> selectRelated(E entity, T rel) {
        return select(rel).whereEqual(entity.colID().transformTo(rel), entity.getId());
    }

    //=====  ENTITY LIST ======
    /** Every row of the table. */
    default <E extends Entity> Entities<E> findAll(E entity) {
        return new DataBaseQueryEntity<>(this, entity).findMany();
    }

    /** Every value of the column. */
    default <E extends Entity, F> List<F> findAll(Column<E, F, ?> column) {
        return new DataBaseQueryField<>(this, column).findMany();
    }

    /** The row with the given primary key, or {@code null}. */
    default <E extends Entity & PrimaryKey<E, F, ? extends RelatedTo>, F> E findOneByPk(E entity, F id) {
        return new DataBaseQueryEntity<>(this, entity).whereEqual(entity.colID(), id).findOne();
    }

    /** The rows with the given primary key value. */
    default <E extends Entity & PrimaryKey<E, F, ? extends RelatedTo>, F> Entities<E> findManyByPk(E entity, F id) {
        return new DataBaseQueryEntity<>(this, entity).whereEqual(entity.colID(), id).findMany();
    }

    /** One column's value of the row with the given primary key, or {@code null}. */
    default <E extends Entity & PrimaryKey<E, F, ?>, F, V> V findOneByPk(Column<E, V, ?> column, F id) {
        return new DataBaseQueryField<>(this, column).whereEqual(column.getInstance().colID(), id).findOne();
    }

    /** The row with the given composite key, or {@code null}. */
    default <E extends Entity & PrimaryCompositeKey<E, K>, K extends Composite> E findOneByPk(E entity, K key) {
        return new DataBaseQueryEntity<>(this, entity).whereEqual(entity.colCompositeId(), key).findOne();
    }

    /** The rows with the given composite key. */
    default <E extends Entity & PrimaryCompositeKey<E, K>, K extends Composite> Entities<E> findManyByPk(E entity, K key) {
        return new DataBaseQueryEntity<>(this, entity).whereEqual(entity.colCompositeId(), key).findMany();
    }

    /**
     * The row with the given primary key, reading only the given columns (the others stay {@code null}),
     * or {@code null} when there is no such row.
     */
    default <E extends Entity & PrimaryKey<E, F, ?>, F> E findFieldsByPk(F id, Column<E, ?, ?>... columns) {
        if (columns == null || columns.length == 0) throw new MandatoryColumn();
        DataBaseQueryPlate query = new DataBaseQueryPlate(this, columns).whereEqual(columns[0].getInstance().colID(), id);
        return query.findOneAs(columns[0].entityClass());
    }

    /** Like {@link #findFieldsByPk(Object, Column[])}, for a composite key. */
    default <E extends Entity & PrimaryCompositeKey<E, K>, K extends Composite> E findFieldsByPk(K key, Column<E, ?, ?>... columns) {
        if (columns == null || columns.length == 0) throw new MandatoryColumn();
        DataBaseQueryPlate query = new DataBaseQueryPlate(this, columns).whereEqual(columns[0].getInstance().colCompositeId(), key);
        return query.findOneAs(columns[0].entityClass());
    }

    /**
     * Selects several columns, possibly of several tables (join them, or call {@code smartJoins()}); each result
     * row is a {@link Plate}.
     */
    default DataBaseQueryPlate select(Column<?, ?, ?>... columns) {
        return new DataBaseQueryPlate(this, columns);
    }

    /** Selects every column of the given entities into {@link Plate} rows. */
    default DataBaseQueryPlate select(Entity... entities) {
        return new DataBaseQueryPlate(this, entities);
    }

    /** Like {@link #select(Column[])}. */
    default DataBaseQueryPlate select(List<? extends Column> columns) {
        return new DataBaseQueryPlate(this, columns);
    }

    /**
     * Prepares a delete of the entity's row, matched by its primary key; run it with {@code execute()}.
     *
     * @throws DaobabException when the entity has no primary key value
     */
    default <E extends PrimaryKey<E, F, ?>, F> DataBaseQueryDelete<E> deletePkEntity(E entity) {
        return primaryKeyDelete(this, entity);
    }

    /** Like {@link #deletePkEntity(PrimaryKey)}, matched by the entity's composite key. */
    default <E extends PrimaryCompositeKey<E, K>, K extends Composite> DataBaseQueryDelete<E> deletePkEntity(E entity) {
        //the where was missing: the delete was refused for having none, unless the caller added one by hand
        return new DataBaseQueryDelete<>(this, entity).where(entity.getCompositeKeyWhere(entity));
    }

    private static <E extends PrimaryKey<E, F, ?>, F> DataBaseQueryDelete<E> primaryKeyDelete(QueryTarget target, E entity) {
        F id = entity.getId();
        if (id == null) {
            throw new DaobabException("Cannot delete %s by its primary key: the key is null", entity.entityClass().getSimpleName());
        }
        return new DataBaseQueryDelete<>(target, entity).whereEqual(entity.colID(), id);
    }

    /**
     * Prepares a delete from the entity's table. Add a where clause before {@code execute()}: a delete without
     * one is refused.
     */
    default <E extends Entity> DataBaseQueryDelete<E> delete(E entity) {
        return new DataBaseQueryDelete<>(this, entity);
    }

    /**
     * Deletes the row of every entity (matched by its primary key) on {@code target}, as one unit of work: joins
     * the transaction open there, or runs in a transaction of its own that is rolled back when any delete fails.
     */
    default <E extends PrimaryKey<E, ?, ?>> void deleteCollection(QueryTarget target, Collection<E> entityCollection) {
        //the deletes used to be only built, never executed, so nothing was deleted
        if (target.isTransactionActive()) {
            deleteEach(target, entityCollection);
            return;
        }
        OpenedTransactionDataBaseTarget transaction = target.beginTransaction();
        try {
            deleteEach(transaction, entityCollection);
            transaction.commit();
        } catch (RuntimeException e) {
            transaction.rollback();
            throw e;
        }
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static void deleteEach(QueryTarget target, Collection<? extends PrimaryKey> entities) {
        for (PrimaryKey entity : entities) {
            primaryKeyDelete(target, entity).execute(false);
        }
    }

    //  NATIVE
    // The cache key carries the result kind and the selected columns besides the SQL: the same SQL read into a
    // different column (or into an entity) is a different query. The buffer belongs to the target the query is bound
    // to - an open transaction has a buffer of its own, so a query bound to it never outlives it in the shared one.
    /**
     * Runs hand-written SQL, reading its single result column into {@code col}'s type. The prepared query is
     * cached by its SQL and the column, so repeated calls reuse it.
     */
    @SuppressWarnings("unchecked")
    default <E extends Entity, F> NativeDataBaseQueryField<E, F> nativeSelect(String nativeQuery, Column<E, F, ?> col) {
        return (NativeDataBaseQueryField<E, F>) cachedNativeQuery("field|" + nativeColumnKey(col) + "|" + nativeQuery,
                () -> new NativeDataBaseQueryField<>(nativeQuery, this, col));
    }

    /**
     * Runs hand-written SQL, reading each row into the entity. Columns are read by position, so the SQL must
     * select them in the table's column order. Cached like the column variant.
     */
    @SuppressWarnings("unchecked")
    default <E extends Entity> NativeDataBaseQueryEntity<E> nativeSelect(String nativeQuery, E entity) {
        return (NativeDataBaseQueryEntity<E>) cachedNativeQuery("entity|" + entity.entityClass().getName() + "|" + nativeQuery,
                () -> new NativeDataBaseQueryEntity<>(nativeQuery, this, entity));
    }

    /** Runs hand-written SQL, reading each row into a {@link Plate} of the given columns, in order. Cached. */
    default NativeDataBaseQueryPlate nativeSelect(String nativeQuery, Column<?, ?, ?>... col) {
        StringBuilder key = new StringBuilder("plate|");
        for (Column<?, ?, ?> c : col) {
            key.append(nativeColumnKey(c)).append(',');
        }
        return (NativeDataBaseQueryPlate) cachedNativeQuery(key.append('|').append(nativeQuery).toString(),
                () -> new NativeDataBaseQueryPlate(nativeQuery, this, col));
    }

    private static String nativeColumnKey(Column<?, ?, ?> col) {
        return col.entityClass().getName() + "." + col.getFieldName();
    }

    private FrozenDataBaseQueryBase<?, ?, ?> cachedNativeQuery(String key, Supplier<? extends FrozenDataBaseQueryBase<?, ?, ?>> creator) {
        Map<String, FrozenDataBaseQueryBase<?, ?, ?>> buffer = getFrozenQueryBuffer().getBuffer();
        FrozenDataBaseQueryBase<?, ?, ?> cached = buffer.get(key);
        if (cached != null) {
            return cached;
        }
        // not computeIfAbsent: creating the query freezes it, which must not run inside the map's own update
        FrozenDataBaseQueryBase<?, ?, ?> created = creator.get();
        FrozenDataBaseQueryBase<?, ?, ?> raced = buffer.putIfAbsent(key, created);
        return raced != null ? raced : created;
    }

    /** {@link #nativeSelect(String, Column)} without the cache - for SQL built dynamically. */
    default <E extends Entity, F> NativeDataBaseQueryField<E, F> nativeSelectNoCache(String nativeQuery, Column<E, F, ?> col) {
        return new NativeDataBaseQueryField<>(nativeQuery, this, col);
    }

    /** {@link #nativeSelect(String, Entity)} without the cache - for SQL built dynamically. */
    default <E extends Entity> NativeDataBaseQueryEntity<E> nativeSelectNoCache(String nativeQuery, E entity) {
        return new NativeDataBaseQueryEntity<>(nativeQuery,this, entity);
    }

    /** {@link #nativeSelect(String, Column[])} without the cache - for SQL built dynamically. */
    default NativeDataBaseQueryPlate nativeSelectNoCache(String nativeQuery, Column<?, ?, ?>... col) {
        return new NativeDataBaseQueryPlate(nativeQuery, this, col);
    }

    /** The generator of new primary key values for the entity; override it for keys Daobab generates itself. */
    default <E extends Entity> DataBaseIdGeneratorSupplier getPrimaryKeyGenerator(E entity) {
        throw new DaobabException("Provide a getPrimaryKeyGenerator() method in " + this.getClass().getName());
    }

    /** The database-specific date/time conversion. */
    DatabaseDateConverter getDatabaseDateConverter();

    /** The converters used for JSON (de)serialization. */
    JsonConverterManager getJsonConverterManager();


}
