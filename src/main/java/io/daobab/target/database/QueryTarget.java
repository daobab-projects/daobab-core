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
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 *
 * <p>
 * <p>
 * Enriches the target by all necessary and useful methods like select,find,insert,update etc...
 * May be implemented by DataBaseTarget only.
 * Provides all basic CRUD methods which are being available as a target methods
 * as a result of implementation.
 * Gathers interfaces Target and QueryDataBaseHandler
 */
@SuppressWarnings({"unused", "rawtypes"})
public interface QueryTarget extends Target, QueryDataBaseHandler, FrozenQueryBufferProvider {

    OpenTransactionDataBaseTargetImpl beginTransaction();

    boolean getShowSql();

    default DatabaseConverterManager getConverterManager() {
        return null;
    }

    List<TableColumn> getColumnsForTable(final ColumnsProvider entity);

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


    default <E extends Entity> DataBaseQueryInsert<E> replace(E entity) {
        return new DataBaseQueryInsert<>(this, entity)
                .setMode(DataBaseQueryInsert.MODE_REPLACE);

    }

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

    default <E extends PrimaryKey<E, F, ?>, F> DataBaseQueryUpdate<E> update(E entity) {
        return new DataBaseQueryUpdate<>(this, entity);
    }

    default <E extends Entity> DataBaseQueryUpdate<E> updateWhole(E instanceToUpdate) {
        return new DataBaseQueryUpdate<>(this, instanceToUpdate, false);
    }


    default <E extends Entity, F, R extends RelatedTo> DataBaseQueryUpdate<E> update(Column<E, F, R> column, F value) {
        SetFields sf = new SetFields().setValue(column, value);
        return new DataBaseQueryUpdate<>(this, sf);
    }

    @SuppressWarnings("unchecked")
    default <E extends Entity> DataBaseQueryUpdate<E> update(SetField... sets) {
        SetFields sfs = new SetFields();

        for (SetField s : sets) {
            sfs.setValue(s.getField(), s.getValue());
        }
        return new DataBaseQueryUpdate<>(this, sfs);
    }

    default <E extends Entity> DataBaseQueryUpdate<E> update(SetFields set) {
        return new DataBaseQueryUpdate<>(this, set);
    }

    default <E extends Entity, F> DataBaseQueryField<E, F> select(Column<E, F, ?> col) {
        return new DataBaseQueryField<>(this, col);
    }

    //=====  FIELD LIST ======
    default <E extends Entity> DataBaseQueryEntity<E> select(E entity) {
        return new DataBaseQueryEntity<>(this, entity);
    }

    default <E extends Entity & PrimaryKey<E, F, R>, T extends Entity & RelatedTo<T>, F, R extends RelatedTo<?>> DataBaseQueryEntity<T> selectRelated(E entity, T rel) {
        return select(rel).whereEqual(entity.colID().transformTo(rel), entity.getId());
    }

    //=====  ENTITY LIST ======
    default <E extends Entity> Entities<E> findAll(E entity) {
        return new DataBaseQueryEntity<>(this, entity).findMany();
    }

    default <E extends Entity, F> List<F> findAll(Column<E, F, ?> column) {
        return new DataBaseQueryField<>(this, column).findMany();
    }

    default <E extends Entity & PrimaryKey<E, F, ? extends RelatedTo>, F> E findOneByPk(E entity, F id) {
        return new DataBaseQueryEntity<>(this, entity).whereEqual(entity.colID(), id).findOne();
    }

    default <E extends Entity & PrimaryKey<E, F, ? extends RelatedTo>, F> Entities<E> findManyByPk(E entity, F id) {
        return new DataBaseQueryEntity<>(this, entity).whereEqual(entity.colID(), id).findMany();
    }

    default <E extends Entity & PrimaryKey<E, F, ?>, F, V> V findOneByPk(Column<E, V, ?> column, F id) {
        return new DataBaseQueryField<>(this, column).whereEqual(column.getInstance().colID(), id).findOne();
    }

    default <E extends Entity & PrimaryCompositeKey<E, K>, K extends Composite> E findOneByPk(E entity, K key) {
        return new DataBaseQueryEntity<>(this, entity).whereEqual(entity.colCompositeId(), key).findOne();
    }

    default <E extends Entity & PrimaryCompositeKey<E, K>, K extends Composite> Entities<E> findManyByPk(E entity, K key) {
        return new DataBaseQueryEntity<>(this, entity).whereEqual(entity.colCompositeId(), key).findMany();
    }

    default <E extends Entity & PrimaryKey<E, F, ?>, F> E findFieldsByPk(F id, Column<E, ?, ?>... columns) {
        if (columns == null || columns.length == 0) throw new MandatoryColumn();
        DataBaseQueryPlate query = new DataBaseQueryPlate(this, columns).whereEqual(columns[0].getInstance().colID(), id);
        return query.findOneAs(columns[0].entityClass());
    }

    default <E extends Entity & PrimaryCompositeKey<E, K>, K extends Composite> E findFieldsByPk(K key, Column<E, ?, ?>... columns) {
        if (columns == null || columns.length == 0) throw new MandatoryColumn();
        DataBaseQueryPlate query = new DataBaseQueryPlate(this, columns).whereEqual(columns[0].getInstance().colCompositeId(), key);
        return query.findOneAs(columns[0].entityClass());
    }

    default DataBaseQueryPlate select(Column<?, ?, ?>... columns) {
        return new DataBaseQueryPlate(this, columns);
    }

    default DataBaseQueryPlate select(Entity... entities) {
        return new DataBaseQueryPlate(this, entities);
    }

    default DataBaseQueryPlate select(List<? extends Column> columns) {
        return new DataBaseQueryPlate(this, columns);
    }

    default <E extends PrimaryKey<E, F, ?>, F> DataBaseQueryDelete<E> deletePkEntity(E entity) {
        return new DataBaseQueryDelete<>(this, entity);
    }

    default <E extends PrimaryCompositeKey<E, K>, K extends Composite> DataBaseQueryDelete<E> deletePkEntity(E entity) {
        return new DataBaseQueryDelete<>(this, entity);
    }

    default <E extends Entity> DataBaseQueryDelete<E> delete(E entity) {
        return new DataBaseQueryDelete<>(this, entity);
    }

    default <E extends PrimaryKey<E, ?, ?>> void deleteCollection(QueryTarget target, Collection<E> entityCollection) {
        for (E entity : entityCollection) {
            target.delete(entity);
        }
    }

    //  NATIVE
    // The cache key carries the result kind and the selected columns besides the SQL: the same SQL read into a
    // different column (or into an entity) is a different query. The buffer belongs to the target the query is bound
    // to - an open transaction has a buffer of its own, so a query bound to it never outlives it in the shared one.
    @SuppressWarnings("unchecked")
    default <E extends Entity, F> NativeDataBaseQueryField<E, F> nativeSelect(String nativeQuery, Column<E, F, ?> col) {
        return (NativeDataBaseQueryField<E, F>) cachedNativeQuery("field|" + nativeColumnKey(col) + "|" + nativeQuery,
                () -> new NativeDataBaseQueryField<>(nativeQuery, this, col));
    }

    @SuppressWarnings("unchecked")
    default <E extends Entity> NativeDataBaseQueryEntity<E> nativeSelect(String nativeQuery, E entity) {
        return (NativeDataBaseQueryEntity<E>) cachedNativeQuery("entity|" + entity.entityClass().getName() + "|" + nativeQuery,
                () -> new NativeDataBaseQueryEntity<>(nativeQuery, this, entity));
    }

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

    default <E extends Entity, F> NativeDataBaseQueryField<E, F> nativeSelectNoCache(String nativeQuery, Column<E, F, ?> col) {
        return new NativeDataBaseQueryField<>(nativeQuery, this, col);
    }

    default <E extends Entity> NativeDataBaseQueryEntity<E> nativeSelectNoCache(String nativeQuery, E entity) {
        return new NativeDataBaseQueryEntity<>(nativeQuery,this, entity);
    }

    default NativeDataBaseQueryPlate nativeSelectNoCache(String nativeQuery, Column<?, ?, ?>... col) {
        return new NativeDataBaseQueryPlate(nativeQuery, this, col);
    }

    default <E extends Entity> DataBaseIdGeneratorSupplier getPrimaryKeyGenerator(E entity) {
        throw new DaobabException("Provide a getPrimaryKeyGenerator() method in " + this.getClass().getName());
    }

    DatabaseDateConverter getDatabaseDateConverter();

    JsonConverterManager getJsonConverterManager();


}
