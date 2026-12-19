package io.daobab.target.buffer.single;

import io.daobab.converter.json.JsonConverterManager;
import io.daobab.error.AtLeastOneColumnToUpdateIsRequired;
import io.daobab.error.BufferedOperationAllowedOnlyForSingleEntityColumns;
import io.daobab.error.DaobabException;
import io.daobab.error.TargetDoesNotSupport;
import io.daobab.model.Column;
import io.daobab.model.Entity;
import io.daobab.model.Plate;
import io.daobab.model.PrimaryKey;
import io.daobab.model.RelatedTo;
import io.daobab.query.base.Query;
import io.daobab.result.EntitiesBufferIndexed;
import io.daobab.statement.condition.Limit;
import io.daobab.statement.condition.SetFields;
import io.daobab.statement.condition.base.OrderDirection;
import io.daobab.statement.condition.base.OrderField;
import io.daobab.statement.condition.base.RowOrdering;
import io.daobab.statement.function.type.ColumnFunction;
import io.daobab.target.buffer.BufferKeys;
import io.daobab.target.buffer.function.BufferFunctionManager;
import io.daobab.target.buffer.query.*;
import io.daobab.target.buffer.transaction.OpenedTransactionBufferTarget;
import io.daobab.target.protection.AccessProtector;
import io.daobab.target.protection.BasicAccessProtector;
import io.daobab.target.protection.OperationType;
import io.daobab.target.statistic.StatisticCollector;
import io.daobab.target.statistic.StatisticCollectorImpl;
import io.daobab.target.statistic.StatisticCollectorProvider;
import io.daobab.target.statistic.StatisticProvider;
import io.daobab.target.statistic.table.StatisticRecord;
import io.daobab.transaction.Propagation;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

/**
 * An in-memory list of entities that is also a query target: the same select / insert / update / delete API as
 * a database, answered from the list (optionally indexed, see {@link #calculateIndexes()}). Inserts, updates and
 * deletes made through that API take a write lock; queries and the plain {@link List} methods take none - wrap
 * them in {@link #readLockDo} / {@link #writeLockDo} when other threads change the list.
 * <pre>{@code
 * EntityList<Customer> customers = new EntityList<>(loaded, Customer.class);
 * customers.select(tabCustomer).whereEqual(tabCustomer.colActive(), true).findMany();
 * }</pre>
 *
 * @param <E> the entity type
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public class EntityList<E extends Entity> extends EntitiesBufferIndexed<E> implements Entities<E>, StatisticCollectorProvider, StatisticProvider {

    private static final long serialVersionUID = 2291798166104201910L;
    private final Class<E> entityClazz;
    private final transient ReentrantReadWriteLock readWriteLock = new ReentrantReadWriteLock();
    private boolean statisticEnabled = false;
    private transient AccessProtector accessProtector = new BasicAccessProtector(this);
    private final transient Lock readLock = readWriteLock.readLock();
    private final transient Lock writeLock = readWriteLock.writeLock();

    private transient StatisticCollector statistic;

    /** Like {@link #EntityList(List, Class)}, taking the class from an entity instance. */
    @SuppressWarnings("unchecked")
    public EntityList(List<E> entities, E entityinstance) {
        this(entities, (Class<E>) entityinstance.getClass());
    }

    /** Wraps the given list - it is not copied, so changes show in both. */
    public EntityList(List<E> entities, Class<E> entityClass) { //clear();
        super(entities);
        this.entityClazz = entityClass;
    }

    /** An empty list. */
    public EntityList(Class<E> entityClass) {
        this(new ArrayList<>(), entityClass);
    }

    @Override
    public boolean isTransactionActive() {
        throw new TargetDoesNotSupport();
    }

    @Override
    public String getEntityName(Class<? extends Entity> entityClass) {
        return entityClass.getName();
    }

    @Override
    public <T> T aroundTransaction(Supplier<T> t) {
        throw new TargetDoesNotSupport();
    }

    @SuppressWarnings("unchecked")
    @Override
    public <E1 extends Entity> E1 readEntity(BufferQueryEntity<E1> query) {
        getAccessProtector().validateEntityAllowedFor(query.getEntityName(), OperationType.READ);
        getAccessProtector().removeViolatedInfoColumns3(query.getFields(), OperationType.READ);
        if (isStatisticCollectingEnabled()) getStatisticCollector().send(query);
        //one row is needed: without an order the filtering stops at it, with one only the first row is kept
        Query<E, ?, ?> entityQuery = (Query<E, ?, ?>) query;
        Entities<E> results = new EntityList<>(filter(entityQuery, 1), (Class<E>) query.getEntityClass())
                .orderAndLimit(entityQuery, 1);
        if (results.isEmpty()) {
            if (isStatisticCollectingEnabled()) getStatisticCollector().received(query, 0);
            return null;
        }
        if (isStatisticCollectingEnabled()) getStatisticCollector().received(query, 1);
        return (E1) results.getFirst();
    }

    @SuppressWarnings("unchecked")
    @Override
    public <E1 extends Entity> Entities<E1> readEntityList(BufferQueryEntity<E1> query) {
        getAccessProtector().validateEntityAllowedFor(query.getEntityName(), OperationType.READ);
        getAccessProtector().removeViolatedInfoColumns3(query.getFields(), OperationType.READ);
        if (isStatisticCollectingEnabled()) getStatisticCollector().send(query);
        Entities<E> results = new EntityList<>(filter((Query<E, ?, ?>) query), (Class<E>) query.getEntityClass())
                .orderAndLimit((Query<E, ?, ?>) query);
        if (isStatisticCollectingEnabled()) getStatisticCollector().received(query, results.size());
        return (Entities<E1>) results;
    }

    /**
     * @param maxRows at most this many rows, {@code 0} or less for all; ignored for a query with functions, an
     *                aggregate needing every matching row
     */
    @SuppressWarnings({"unchecked"})
    private Plates resultPlates(BufferQueryPlate query, int maxRows) {
        if (isStatisticCollectingEnabled()) getStatisticCollector().send(query);
        Plates results;
        if (query.getFunctionMap().isEmpty()) {
            EntityList<E> matched = new EntityList<>(filter((Query<E, ?, ?>) query, maxRows), (Class<E>) query.getEntityClass());
            if (matched.isEmpty()) {
                if (isStatisticCollectingEnabled()) getStatisticCollector().received(query, 0);
                return new PlateBuffer();
            }
            results = new PlateBuffer(matched).orderAndLimit(query).sanitise(query.getFields());
        } else {
            results = functionPlates(query, query.getFunctionMap()).sanitise(query.getFields());
        }

        if (isStatisticCollectingEnabled()) getStatisticCollector().received(query, results.size());
        return results;
    }

    /**
     * The rows of the query's functions, ordered and cut by its ORDER BY and LIMIT. An aggregate (a count, a sum...)
     * is computed of every row of the WHERE and the LIMIT cuts its result - it used to cut the rows it was computed
     * of; a function of each row (an upper...) is computed of the rows the LIMIT leaves.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private Plates functionPlates(Query query, Map<Integer, ColumnFunction<?, ?, ?, ?>> functions) {
        BufferFunctionManager manager = new BufferFunctionManager();
        if (manager.aggregates(functions)) {
            Entities<E> rows = new EntityList<>((List<E>) filterWhere(query), entityClazz);
            Plates results = manager.applyFunctions(new PlateBuffer(rows), functions);
            return BufferFunctionManager.ordered(results, query);
        }
        Entities<E> rows = new EntityList<>((List<E>) filter(query), entityClazz);
        return manager.applyFunctions(new PlateBuffer(rows), functions).orderAndLimit(query);
    }

    private Plate readPlateFromBuffer(BufferQueryPlate query) {
        Plates proj = resultPlates(query, 1);
        return proj.isEmpty() ? null : proj.getFirst();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private <R extends RelatedTo, F> List<F> resultFieldListFromBuffer(BufferQueryField<E, F> query) {
        if (isStatisticCollectingEnabled()) getStatisticCollector().send(query);
        EntityList<E> matched = new EntityList<>(filter(query), query.getEntityClass());
        if (matched.isEmpty()) {
            if (isStatisticCollectingEnabled()) getStatisticCollector().received(query, 0);
            return new ArrayList<>();
        }
        Entities<E> entities = matched.orderAndLimit(query);
        Column<E, F, R> firstColumn = query.getFields().getFirst().getColumn();
        List<F> results = entities.stream().map(e -> firstColumn.getValueOf((R) e)).collect(Collectors.toList());
        if (isStatisticCollectingEnabled()) getStatisticCollector().received(query, results.size());
        return results;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private <R extends RelatedTo, F> F readFieldFromBuffer(BufferQueryField<E, F> query) {
        if (isStatisticCollectingEnabled()) getStatisticCollector().send(query);
        //one row is needed: without an order the filtering stops at it, with one only the first row is kept
        Entities<E> matched = new EntityList<>(filter(query, 1), query.getEntityClass()).orderAndLimit(query, 1);

        if (matched.isEmpty()) {
            if (isStatisticCollectingEnabled()) getStatisticCollector().received(query, 0);
            return null;
        }

        Column<E, F, R> firstColumn = query.getFields().getFirst().getColumn();
        F rv = firstColumn.getValueOf((R) matched.getFirst());
        if (isStatisticCollectingEnabled()) getStatisticCollector().received(query, 1);
        return rv;
    }

    /**
     * The functions of a field query over the rows matching its WHERE - the same path for a single value and for a
     * list. A single value used to compute the aggregate over the whole buffer, ignoring the WHERE (a
     * {@code count} with a condition counted every row), and to return {@code null} for any function not of the
     * {@code String} or {@code Long} type.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private <F> List<F> functionResults(BufferQueryField<E, F> query) {
        ColumnFunction<?, ?, ?, ?> count = BufferFunctionManager.plainCount(query, query.getFunctionMap());
        if (count != null) {
            //the matching entities counted as they are, not turned into plates first
            Column counted = count.getFinalColumn();
            List<E> rows = filterWhere((Query<E, ?, ?>) query);
            long result = counted == null ? rows.size() : rows.stream().filter(e -> counted.getValue((RelatedTo) e) != null).count();
            return BufferFunctionManager.countResult(query, result);
        }
        Plates firstResults = functionPlates(query, query.getFunctionMap());
        firstResults = firstResults.sanitise(query.getFields());

        ColumnFunction<?, F, ?, ?> firstColumn = (ColumnFunction<?, F, ?, ?>) query.getFunctionMap().get(0);
        return firstResults.stream().map(e -> e.getFunctionValue(firstColumn)).collect(Collectors.toList());
    }

    public Entities<E> orderAndLimit(Query<E, ?, ?> query) {
        return orderAndLimit(query, 0);
    }

    /**
     * Sorts by the query's ORDER BY and cuts its LIMIT, leaving this list unchanged.
     *
     * @param maxRows at most this many rows ({@code 0} or less for no cap): a {@code findOne} keeps one row instead of
     *                sorting them all
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private Entities<E> orderAndLimit(Query<E, ?, ?> query, int maxRows) {
        if (query == null) return this;
        if (query.getOrderBy() == null) {
            //without an order the limit was already applied while filtering (EntitiesBufferIndexed.finalFilter),
            //so applying it again here would skip the offset a second time
            return this;
        }
        List<OrderField> orderFields = query.getOrderBy().toOrderFieldList();
        List<Function<E, Object>> readers = new ArrayList<>(orderFields.size());
        boolean[] ascending = new boolean[orderFields.size()];
        for (int k = 0; k < orderFields.size(); k++) {
            OrderField<E, ?, RelatedTo> orderField = orderFields.get(k);
            readers.add(entity -> orderField.getField().getValue((RelatedTo) entity));
            ascending[k] = OrderDirection.ORDERASC.equals(orderField.getDirection());
        }
        Limit limit = query.getLimit();
        int offset = limit == null ? 0 : limit.getOffset();
        int count = limit == null ? 0 : limit.getLimit();
        if (maxRows > 0) {
            count = count > 0 ? Math.min(count, maxRows) : maxRows;
        }
        return new EntityList<>(RowOrdering.orderAndLimit(this, readers, ascending, offset, count), this.entityClazz);
    }

    public Entities<E> limit(Query<E, ?, ?> query) {
        if (query != null && query.getLimit() != null) {
            Limit limit = query.getLimit();
            //a limit of 0 means "no limit" (only an offset), the same as in the filtering
            int from = Math.min(limit.getOffset(), size());
            int to = limit.getLimit() > 0 ? Math.min(from + limit.getLimit(), size()) : size();
            if (from > 0 || to < size()) {
                return new EntityList<>(subList(from, to), this.entityClazz);
            }
        }
        return this;
    }

    @SuppressWarnings("unchecked")
    @Override
    public <M extends Entity, F> F readField(BufferQueryField<M, F> query) {
        getAccessProtector().removeViolatedInfoColumns3(query.getFields(), OperationType.READ);
        if (isStatisticCollectingEnabled()) getStatisticCollector().send(query);
        F result;
        if (!query.getFunctionMap().isEmpty()) {
            List<F> results = functionResults((BufferQueryField<E, F>) query);
            result = results.isEmpty() ? null : results.getFirst();
        } else {
            result = readFieldFromBuffer((BufferQueryField<E, F>) query);
        }
        if (isStatisticCollectingEnabled()) getStatisticCollector().received(query, result == null ? 0 : 1);
        return result;
    }

    @SuppressWarnings("unchecked")
    @Override
    public <O extends Entity, F> List<F> readFieldList(BufferQueryField<O, F> query) {
        getAccessProtector().removeViolatedInfoColumns3(query.getFields(), OperationType.READ);
        if (isStatisticCollectingEnabled()) getStatisticCollector().send(query);

        List<F> finalResults;
        if (!query.getFunctionMap().isEmpty()) {
            finalResults = functionResults((BufferQueryField<E, F>) query);
        } else {
            finalResults = resultFieldListFromBuffer((BufferQueryField<E, F>) query);
        }

        if (isStatisticCollectingEnabled()) getStatisticCollector().received(query, finalResults.size());
        return finalResults;
    }

    @Override
    public Plates readPlateList(BufferQueryPlate query) {
        getAccessProtector().removeViolatedInfoColumns(query.getFields(), OperationType.READ);
        if (isStatisticCollectingEnabled()) getStatisticCollector().send(query);
        if (!query.isSingleEntity()) {
            throw new BufferedOperationAllowedOnlyForSingleEntityColumns();
        }
        Plates rv = resultPlates(query, 0);
        if (isStatisticCollectingEnabled()) getStatisticCollector().received(query, rv.size());
        return rv;
    }

    /**
     * Removes the entities the query selects (its WHERE, ORDER BY and LIMIT): these very entities - an equal one
     * which the query does not select stays.
     *
     * @return the entities removed
     */
    @SuppressWarnings("unchecked")
    @Override
    public <E1 extends Entity> int delete(BufferQueryDelete<E1> query, boolean transaction) {
        getAccessProtector().validateEntityAllowedFor(query.getEntityName(), OperationType.DELETE);
        return writing(() -> {
            Set<E> removed = identitySet((List<E>) query.toSelect().findMany());
            int before = size();
            if (!removed.isEmpty()) {
                removeIf(removed::contains);
                //removeIf goes through the iterator, which does not tell the indexes
                onModification();
            }
            return before - size();
        });
    }

    /**
     * Sets the values of the query's SET on the entities it selects (its WHERE, ORDER BY and LIMIT). An entity is
     * immutable: each one is replaced by the entity of the new values, at its position. A value not of its column's
     * type is refused before any entity changes.
     *
     * @return the entities updated
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    @Override
    public <E1 extends Entity> int update(BufferQueryUpdate<E1> query, boolean transaction) {
        getAccessProtector().validateEntityAllowedFor(query.getEntityName(), OperationType.UPDATE);
        SetFields set = query.getSetFields();
        if (set == null || set.size() == 0) {
            throw new AtLeastOneColumnToUpdateIsRequired();
        }
        for (int i = 1; i < set.getCounter(); i++) {
            Column column = set.getFieldForPointer(i);
            Object value = set.getValueForPointer(i);
            if (!column.entityClass().isAssignableFrom(entityClazz)) {
                throw new DaobabException("Column %s is not a column of %s", column.getColumnName(), entityClazz.getName());
            }
            if (value != null && !column.getFieldClass().isInstance(value)) {
                throw new DaobabException("Column %s holds %s, not a %s", column.getColumnName(), column.getFieldClass().getName(), value.getClass().getName());
            }
        }
        return writing(() -> {
            Set<E> updated = identitySet(new EntityList<>(filter((Query) query), entityClazz).orderAndLimit((Query) query));
            int count = 0;
            for (int position = 0; position < size(); position++) {
                E entity = get(position);
                if (!updated.contains(entity)) {
                    continue;
                }
                for (int i = 1; i < set.getCounter(); i++) {
                    entity = (E) ((Column) set.getFieldForPointer(i)).setValue((RelatedTo) entity, set.getValueForPointer(i));
                }
                set(position, entity);
                count++;
            }
            return count;
        });
    }

    /**
     * Adds the entity of the query. A primary key of a sequence or of an auto increment the entity has no value of
     * gets the greatest one of the list plus one (see {@link BufferKeys}).
     *
     * @return the entity added: with its generated key
     */
    @Override
    public <E1 extends Entity> E1 insert(BufferQueryInsert<E1> query, boolean transaction) {
        getAccessProtector().validateEntityAllowedFor(query.getEntityName(), OperationType.INSERT);
        return writing(() -> {
            E1 inserted = keyed(query, new BufferKeys());
            add(ownEntity(inserted));
            return inserted;
        });
    }

    /**
     * Adds the entities, at once: an entity of another class refuses them all.
     */
    @Override
    public <E1 extends Entity> boolean insertAll(Collection<E1> entities) {
        return writing(() -> {
            BufferKeys keys = new BufferKeys();
            List<E> inserted = new ArrayList<>(entities.size());
            for (E1 entity : entities) {
                BufferQueryInsert<E1> query = new BufferQueryInsert<>(this, entity);
                getAccessProtector().validateEntityAllowedFor(query.getEntityName(), OperationType.INSERT);
                inserted.add(ownEntity(keyed(query, keys)));
            }
            return addAll(inserted);
        });
    }

    /**
     * As {@link #insertAll(Collection)}: the list has no transactions to commit.
     */
    @Override
    public <E1 extends Entity> boolean insertAll(Collection<E1> entities, int commitEvery) {
        return insertAll(entities);
    }

    /**
     * As {@link #delete(BufferQueryDelete, boolean)}: the list has no transactions, a delete is done at once.
     */
    @Override
    public <E1 extends Entity> int delete(BufferQueryDelete<E1> query, Propagation propagation) {
        return delete(query, false);
    }

    @SuppressWarnings("rawtypes")
    private <E1 extends Entity> E1 keyed(BufferQueryInsert<E1> query, BufferKeys keys) {
        return keys.keyed(query, () -> {
            Column key = ((PrimaryKey) query.getEntity()).colID();
            Object greatest = null;
            for (E entity : this) {
                greatest = BufferKeys.greater(greatest, key.getValue((RelatedTo) entity));
            }
            return greatest;
        });
    }

    @SuppressWarnings("unchecked")
    private E ownEntity(Entity entity) {
        if (!entityClazz.isInstance(entity)) {
            throw new DaobabException("A list of %s cannot hold %s", entityClazz.getName(), entity == null ? null : entity.getClass().getName());
        }
        return (E) entity;
    }

    private Set<E> identitySet(List<E> entities) {
        Set<E> set = Collections.newSetFromMap(new IdentityHashMap<>());
        set.addAll(entities);
        return set;
    }

    private <T> T writing(Supplier<T> action) {
        writeLock.lock();
        try {
            return action.get();
        } finally {
            writeLock.unlock();
        }
    }

    /** Runs the function under the list's write lock - for several changes made atomically. */
    public EntityList<E> writeLockDo(UnaryOperator<EntityList<E>> function) {
        writeLock.lock();
        try {
            return function.apply(this);
        } finally {
            writeLock.unlock();
        }
    }

    /** Runs the function under the list's read lock - for a consistent view while reading. */
    public EntityList<E> readLockDo(UnaryOperator<EntityList<E>> function) {
        readLock.lock();
        try {
            return function.apply(this);
        } finally {
            readLock.unlock();
        }
    }


    /**
     * As {@link #update(BufferQueryUpdate, boolean)}: the list has no transactions, an update is done at once.
     */
    @Override
    public <E1 extends Entity> int update(BufferQueryUpdate<E1> query, Propagation propagation) {
        return update(query, false);
    }

    /**
     * As {@link #insert(BufferQueryInsert, boolean)}: the list has no transactions, an insert is done at once.
     */
    @Override
    public <E1 extends Entity> E1 insert(BufferQueryInsert<E1> query, Propagation propagation) {
        return insert(query, false);
    }

    @Override
    public OpenedTransactionBufferTarget beginTransaction() {
        throw new TargetDoesNotSupport();
    }

    @Override
    public List<Entity> getTables() {
        return new ArrayList<>();
    }

    @Override
    public Class<E> getEntityClass() {
        return entityClazz;
    }

    @Override
    public Entities<E> findMany() {
        return this;
    }

    @Override
    public Optional<E> findFirst() {
        return isEmpty() ? Optional.empty() : Optional.of(get(0));
    }

    @Override
    public void refreshImmediately() {
        throw new TargetDoesNotSupport();
    }

    @Override
    public Plate readPlate(BufferQueryPlate query) {
        getAccessProtector().removeViolatedInfoColumns(query.getFields(), OperationType.READ);
        if (!query.isSingleEntity()) {
            throw new BufferedOperationAllowedOnlyForSingleEntityColumns();
        }
        return readPlateFromBuffer(query);
    }

    @Override
    public Logger getLog() {
        return log;
    }


    @Override
    public String toJson() {
        if (isEmpty()) {
            return "[]";
        }

        return JsonConverterManager.INSTANCE.getEntityJsonConverter(get(0))
                .toJson(new StringBuilder(), this).toString();

    }

    @Override
    public EntityList<E> copy() {
        //wrapping this list itself made the "copy" a view of it: a change to either showed in both
        return new EntityList<>(new ArrayList<>(this), this.entityClazz);
    }

    @SuppressWarnings("unchecked")
    @Override
    public Entities<E> clone() {
        if (!isEmpty() && !(get(0) instanceof Entity))
            throw new DaobabException("Only " + Entity.class.getName() + " entities may be cloned");

        return new EntityList<>(new ArrayList<>(this), this.entityClazz);
    }

    @Override
    public StatisticCollector getStatisticCollector() {
        if (statistic == null) {
            statistic = new StatisticCollectorImpl();
        }
        return statistic;
    }

    @Override
    public boolean isStatisticCollectingEnabled() {
        return statisticEnabled;
    }

    @Override
    public void enableStatisticCollecting(boolean statisticEnabled) {
        this.statisticEnabled = statisticEnabled;
    }

    @Override
    public Entities<StatisticRecord> getStatistics() {
        return getStatisticCollector().getTarget();
    }

    @Override
    public AccessProtector getAccessProtector() {
        return accessProtector;
    }

    public void setAccessProtector(AccessProtector accessProtector) {
        this.accessProtector = accessProtector;
    }

}
