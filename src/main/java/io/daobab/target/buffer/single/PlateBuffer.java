package io.daobab.target.buffer.single;

import io.daobab.converter.json.JsonConverterManager;
import io.daobab.creation.PlateCreator;
import io.daobab.error.BufferedOperationAllowedOnlyForSingleEntityColumns;
import io.daobab.model.*;
import io.daobab.query.base.Query;
import io.daobab.statement.condition.Limit;
import io.daobab.statement.condition.base.OrderDirection;
import io.daobab.statement.condition.base.OrderField;
import io.daobab.statement.condition.base.RowOrdering;
import io.daobab.target.buffer.function.BufferFunctionManager;
import io.daobab.target.buffer.nonheap.PlateBufferIndexed;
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

import java.util.*;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Buffered Plates collection.
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public class PlateBuffer extends PlateBufferIndexed implements Plates, StatisticCollectorProvider, StatisticProvider {

    private static final long serialVersionUID = 2291798166104201910L;
    private final transient boolean transactionActive = false;

    private transient StatisticCollector statistic;
    private boolean statisticEnabled = false;

    private transient AccessProtector accessProtector = new BasicAccessProtector(this);

    public PlateBuffer() {
    }

    public PlateBuffer(List<Plate> plateList) {
        super(plateList);
    }

    public PlateBuffer(Entities<?> entities) {
        super(entities);
    }

    @Override
    public boolean isTransactionActive() {
        return transactionActive;
    }

    @Override
    public String getEntityName(Class<? extends Entity> entityClass) {
        return Plate.class.getName();
    }

    @Override
    public <T> T aroundTransaction(Supplier<T> t) {
        return null;
    }

    @SuppressWarnings("unchecked")
    @Override
    public <E1 extends Entity> E1 readEntity(BufferQueryEntity<E1> query) {
        getAccessProtector().validateEntityAllowedFor(query.getEntityName(), OperationType.READ);
        getAccessProtector().removeViolatedInfoColumns3(query.getFields(), OperationType.READ);
        if (isStatisticCollectingEnabled()) getStatisticCollector().send(query);
        Plates rv = new PlateBuffer(filter(query)).orderAndLimit(query);
        if (rv.isEmpty()) {
            if (isStatisticCollectingEnabled()) getStatisticCollector().received(query, 0);
            return null;
        }
        if (isStatisticCollectingEnabled()) getStatisticCollector().received(query, 1);
        return (E1) rv.getFirst();
    }

    @Override
    public <E extends Entity> Entities<E> readEntityList(BufferQueryEntity<E> query) {
        getAccessProtector().validateEntityAllowedFor(query.getEntityName(), OperationType.READ);
        getAccessProtector().removeViolatedInfoColumns3(query.getFields(), OperationType.READ);
        if (isStatisticCollectingEnabled()) getStatisticCollector().send(query);
        List<Plate> plateList = filter(query);
        List<E> rrv = new ArrayList<>(plateList.size());
        for (int i = 0; i < plateList.size(); i++) {
            rrv.add(i, plateList.get(i).getEntity(query.getEntityClass()));
        }

        Entities<E> rv = new EntityList<>(rrv, query.getEntityClass()).orderAndLimit(query);
        if (isStatisticCollectingEnabled()) getStatisticCollector().received(query, rv.size());
        return rv;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private <E extends Entity, R extends RelatedTo> PlateBuffer resultPlateList(BufferQueryPlate query) {
        if (isStatisticCollectingEnabled()) getStatisticCollector().send(query);
        Plates matched = new PlateBuffer(filter((Query<E, ?, ?>) query));
        if (matched.isEmpty()) {
            if (isStatisticCollectingEnabled()) getStatisticCollector().received(query, 0);
            return new PlateBuffer();
        }

        matched = new BufferFunctionManager().applyFunctions(matched, query.getFunctionMap());

        List<Plate> results = new ArrayList<>();
        Plates elements = matched.orderAndLimit(query);

        for (Plate element : elements) {
            Plate plate = PlateCreator.ofTableColumnList(query.getFields());
            for (TableColumn tableColumn : query.getFields()) {
                plate.setValue(tableColumn, tableColumn.getColumn().getValueOf((R) element));
            }
            results.add(plate);
        }
        if (isStatisticCollectingEnabled()) getStatisticCollector().received(query, results.size());
        return new PlateBuffer(results);
    }

    private Plate readPlateFromBuffer(BufferQueryPlate query) {
        PlateBuffer plateBuffer = resultPlateList(query);
        return plateBuffer.isEmpty() ? null : plateBuffer.getFirst();
    }

    @SuppressWarnings("unchecked")
    private <E extends Entity, R extends RelatedTo, F> List<F> resultFieldListFromBuffer(BufferQueryField<E, F> query) {
        if (isStatisticCollectingEnabled()) getStatisticCollector().send(query);
        Plates matched = new PlateBuffer(filter(query));
        if (matched.isEmpty()) {
            if (isStatisticCollectingEnabled()) getStatisticCollector().received(query, 0);
            return new ArrayList<>();
        }
        matched = new BufferFunctionManager().applyFunctions(matched, query.getFunctionMap());
        Plates elements = matched.orderAndLimit(query);
        Column<E, F, R> firstColumn = query.getFields().getFirst().getColumn();
        List<F> results = elements.stream().map(e -> firstColumn.getValueOf((R) e)).collect(Collectors.toList());
        if (isStatisticCollectingEnabled()) getStatisticCollector().received(query, results.size());
        return results;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private <E extends Entity, R extends RelatedTo, F> F readFieldFromBuffer(Plates entities, BufferQueryField<E, F> query) {
        if (isStatisticCollectingEnabled()) getStatisticCollector().send(query);
        PlateBuffer matched = new PlateBuffer(entities.filter(query));

        if (matched.isEmpty()) {
            if (isStatisticCollectingEnabled()) getStatisticCollector().received(query, 0);
            return null;
        }
        Plate el = matched.orderAndLimit(query).getFirst();
        if (el == null) {
            if (isStatisticCollectingEnabled()) getStatisticCollector().received(query, 0);
            return null;
        }

        Column<E, F, R> col = query.getFields().getFirst().getColumn();
        F rv = col.getValueOf((R) el);
        if (isStatisticCollectingEnabled()) getStatisticCollector().received(query, 1);
        return rv;
    }

    public Plates orderAndLimit(Query<?, ?, ?> query) {
        if (query == null) return this;
        if (query.getOrderBy() == null) {
            //without an order the limit was already applied while filtering (PlateBufferIndexed.finalFilter),
            //so applying it again here would skip the offset a second time
            return this;
        }
        //each row's order values are read once and a small limit keeps only the rows it needs (RowOrdering)
        @SuppressWarnings("rawtypes")
        List<OrderField> orderFields = query.getOrderBy().toOrderFieldList();
        List<Function<Plate, Object>> readers = new ArrayList<>(orderFields.size());
        boolean[] ascending = new boolean[orderFields.size()];
        for (int k = 0; k < orderFields.size(); k++) {
            @SuppressWarnings("unchecked")
            OrderField<?, ?, RelatedTo> orderField = orderFields.get(k);
            readers.add(plate -> plate.getValue(orderField.getField()));
            ascending[k] = OrderDirection.ORDERASC.equals(orderField.getDirection());
        }
        Limit limit = query.getLimit();
        return new PlateBuffer(RowOrdering.orderAndLimit(this, readers, ascending,
                limit == null ? 0 : limit.getOffset(), limit == null ? 0 : limit.getLimit()));
    }

    @Override
    public Plates limit(BufferQueryPlate query) {
        if (query == null) return this;
        if (query.getLimit() != null) {
            Limit limit = query.getLimit();
            //a limit of 0 means "no limit" (only an offset), the same as in the filtering
            int from = Math.min(limit.getOffset(), size());
            int to = limit.getLimit() > 0 ? Math.min(from + limit.getLimit(), size()) : size();
            if (from > 0 || to < size()) {
                return new PlateBuffer(subList(from, to));
            }
        }
        return this;
    }

    private <E extends Entity> Plates limit(Query<E, ?, ?> query) {
        if (query == null) return this;
        if (query.getLimit() != null) {
            Limit limit = query.getLimit();
            //a limit of 0 means "no limit" (only an offset), the same as in the filtering
            int from = Math.min(limit.getOffset(), size());
            int to = limit.getLimit() > 0 ? Math.min(from + limit.getLimit(), size()) : size();
            if (from > 0 || to < size()) {
                return new PlateBuffer(subList(from, to));
            }
        }
        return this;
    }


    @Override
    public <M extends Entity, F> F readField(BufferQueryField<M, F> query) {
        getAccessProtector().removeViolatedInfoColumns3(query.getFields(), OperationType.READ);
        return readFieldFromBuffer(this, query);
    }

    @Override
    public Plates subList(int fromIndex, int toIndex) {
        return new PlateBuffer(plateList.subList(fromIndex, toIndex));
    }

    @Override
    public <O extends Entity, F> List<F> readFieldList(BufferQueryField<O, F> query) {
        getAccessProtector().removeViolatedInfoColumns3(query.getFields(), OperationType.READ);
        return readFieldList2(query);
    }

    public <F, E extends Entity> List<F> readFieldList2(BufferQueryField<E, F> query) {
        return resultFieldListFromBuffer(query);
    }

    @Override
    public PlateBuffer readPlateList(BufferQueryPlate query) {
        getAccessProtector().removeViolatedInfoColumns(query.getFields(), OperationType.READ);
        if (!query.isSingleEntity()) {
            throw new BufferedOperationAllowedOnlyForSingleEntityColumns();
        }
        return resultPlateList(query);
    }

    @Override
    public <E extends Entity> int delete(BufferQueryDelete<E> query, boolean transaction) {
        getAccessProtector().validateEntityAllowedFor(query.getEntityName(), OperationType.DELETE);
        List<E> toRemove = query.toSelect().findMany();
        toRemove.forEach(this::remove);
        return toRemove.size();
    }

    @Override
    public <E extends Entity> int update(BufferQueryUpdate<E> query, boolean transaction) {
        getAccessProtector().validateEntityAllowedFor(query.getEntityName(), OperationType.UPDATE);
        return 0;
    }

    @Override
    public <E extends Entity> E insert(BufferQueryInsert<E> query, boolean transaction) {
        getAccessProtector().validateEntityAllowedFor(query.getEntityName(), OperationType.INSERT);
        return null;
    }

    @Override
    public <E extends Entity> int delete(BufferQueryDelete<E> query, Propagation propagation) {
        getAccessProtector().validateEntityAllowedFor(query.getEntityName(), OperationType.DELETE);
        List<E> toRemove = query.toSelect().findMany();
        toRemove.forEach(this::remove);
        return toRemove.size();
    }


    @Override
    public <E extends Entity> int update(BufferQueryUpdate<E> query, Propagation propagation) {
        getAccessProtector().validateEntityAllowedFor(query.getEntityName(), OperationType.UPDATE);
        return 0;
    }

    @Override
    public <E extends Entity> E insert(BufferQueryInsert<E> query, Propagation propagation) {
        getAccessProtector().validateEntityAllowedFor(query.getEntityName(), OperationType.INSERT);
        return null;
    }


    @Override
    public OpenedTransactionBufferTarget beginTransaction() {
        //throw
        return null;
    }

    @Override
    public List<Entity> getTables() {
        return new ArrayList<>();
    }

    @Override
    public Plates findMany() {
        return this;
    }

    @Override
    public Optional<Plate> findFirst() {
        return isEmpty() ? Optional.empty() : Optional.of(get(0));
    }

    @Override
    public Plates calculateIndexes() {
        return null;
    }

    @Override
    public Plates sanitise(List<TableColumn> tableColumns) {
        if (isEmpty()) {
            return this;
        }

        Plate template = PlateCreator.ofTableColumnList(tableColumns);
        for (Plate plate : this) {
            plate.maskPlate(template);
        }
        return this;
    }

    @Override
    public long countAny() {
        return size();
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

        return JsonConverterManager.INSTANCE.getPlateJsonConverter(get(0))
                .toJson(new StringBuilder(), this).toString();

    }


    @Override
    public PlateBuffer copy() {
        //wrapping this buffer itself made the "copy" a view of it: a change to either showed in both
        return new PlateBuffer(new ArrayList<>(this));
    }

    @Override
    public Plates clone() {
        return new PlateBuffer(new ArrayList<>(this));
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
    public int size() {
        return plateList.size();
    }

    @Override
    public boolean isEmpty() {
        return plateList.isEmpty();
    }

    @Override
    public boolean contains(Object o) {
        return plateList.contains(o);
    }

    @Override
    public Iterator<Plate> iterator() {
        return plateList.iterator();
    }

    @Override
    public Object[] toArray() {
        return plateList.toArray();
    }

    @Override
    public <T> T[] toArray(T[] ts) {
        return plateList.toArray(ts);
    }

    @Override
    public boolean add(Plate plate) {
        return plateList.add(plate);
    }

    @Override
    public boolean remove(Object o) {
        return plateList.remove(o);
    }

    @Override
    public boolean containsAll(Collection<?> collection) {
        return plateList.containsAll(collection);
    }

    @Override
    public boolean addAll(Collection<? extends Plate> collection) {
        return plateList.addAll(collection);
    }

    @Override
    public boolean addAll(int i, Collection<? extends Plate> collection) {
        return plateList.addAll(i, collection);
    }

    @Override
    public boolean removeAll(Collection<?> collection) {
        return plateList.removeAll(collection);
    }

    @Override
    public boolean retainAll(Collection<?> collection) {
        return plateList.retainAll(collection);
    }

    @Override
    public void clear() {
        plateList.clear();
    }

    @Override
    public Plate get(int i) {
        return plateList.get(i);
    }

    @Override
    public Plate set(int i, Plate plate) {
        return plateList.set(i, plate);
    }

    @Override
    public void add(int i, Plate plate) {
        plateList.add(i, plate);
    }

    @Override
    public Plate remove(int i) {
        return plateList.remove(i);
    }

    @Override
    public int indexOf(Object o) {
        return plateList.indexOf(o);
    }

    @Override
    public int lastIndexOf(Object o) {
        return plateList.lastIndexOf(o);
    }

    @Override
    public ListIterator<Plate> listIterator() {
        return plateList.listIterator();
    }

    @Override
    public ListIterator<Plate> listIterator(int i) {
        return plateList.listIterator(i);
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
