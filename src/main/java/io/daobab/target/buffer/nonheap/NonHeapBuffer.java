package io.daobab.target.buffer.nonheap;

import io.daobab.creation.PlateCreator;
import io.daobab.error.AtLeastOneColumnToUpdateIsRequired;
import io.daobab.error.DaobabException;
import io.daobab.model.Column;
import io.daobab.model.Entity;
import io.daobab.model.Field;
import io.daobab.model.IdGeneratorType;
import io.daobab.model.Plate;
import io.daobab.model.PrimaryKey;
import io.daobab.model.RelatedTo;
import io.daobab.model.TableColumn;
import io.daobab.query.base.Query;
import io.daobab.result.predicate.GeneralWhereAnd;
import io.daobab.result.predicate.GeneralWhereOr;
import io.daobab.result.predicate.RowValues;
import io.daobab.statement.condition.Limit;
import io.daobab.statement.condition.Operator;
import io.daobab.statement.condition.SetFields;
import io.daobab.statement.condition.base.OrderDirection;
import io.daobab.statement.condition.base.OrderField;
import io.daobab.statement.condition.base.RowOrdering;
import io.daobab.statement.function.type.ColumnFunction;
import io.daobab.statement.where.base.Where;
import io.daobab.target.BaseTarget;
import io.daobab.target.buffer.BufferQueryTarget;
import io.daobab.target.buffer.function.BufferFunctionManager;
import io.daobab.target.buffer.nonheap.codec.CodecRegistry;
import io.daobab.target.buffer.nonheap.codec.ColumnCodec;
import io.daobab.target.buffer.query.*;
import io.daobab.target.buffer.single.PlateBuffer;
import io.daobab.target.buffer.single.Plates;
import io.daobab.target.buffer.util.MemoryUsageMonitor;
import io.daobab.target.protection.AccessProtector;
import io.daobab.target.protection.BasicAccessProtector;
import io.daobab.target.protection.OperationType;
import io.daobab.transaction.Propagation;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.*;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantReadWriteLock;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

import static io.daobab.statement.where.base.WhereBase.NOT;
import static io.daobab.statement.where.base.WhereBase.OR;

/**
 * An in-memory buffer whose rows live off the Java heap, in a row store: each column's values are kept by the
 * {@link ColumnCodec} the {@link CodecRegistry} gives for its type. It answers the queries the heap buffers answer,
 * with the same predicates ({@link GeneralWhereAnd}) and the same order ({@link RowOrdering}), so it returns the same
 * rows in the same order - the rows of equal order and those of a query without an ORDER BY in the buffer's order.
 * <p>
 * A column gets an index on the first query whose condition on it an index answers; any change of the
 * rows drops the indexes. A WHERE the indexes answer whole is not tested on the rows at all; one they answer in part
 * is tested on the rows they leave.
 * <p>
 * The rows change by {@code add} and {@code remove}, and by the insert, delete and update queries.
 * <p>
 * Thread-safe: any number of queries run at once; a change of the rows waits for them and blocks them. A
 * query returns rows read out of the buffer, not views of it.
 *
 * @param <R> the row type: an entity or a plate
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public abstract class NonHeapBuffer<R> extends BaseTarget implements BufferQueryTarget, MemoryUsageMonitor {

    /** The columns of a row, in the order of the store's columns. */
    protected final List<TableColumn> columns;
    private final Class<?>[] columnTypes;
    private final RowStore store;
    private final AtomicReferenceArray<ColumnIndex> indexes;
    private final ReentrantReadWriteLock lock = new ReentrantReadWriteLock();
    private AccessProtector accessProtector = new BasicAccessProtector(this);

    /**
     * @param columns         the columns of a row
     * @param codecs          the codecs of the column types
     * @param initialCapacity the rows expected at first
     */
    protected NonHeapBuffer(List<TableColumn> columns, CodecRegistry codecs, int initialCapacity) {
        if (columns == null || columns.isEmpty()) {
            throw new DaobabException("An off-heap buffer needs the columns of its rows");
        }
        this.columns = List.copyOf(columns);
        this.columnTypes = new Class<?>[columns.size()];
        List<ColumnCodec<?>> columnCodecs = new ArrayList<>(columns.size());
        for (int i = 0; i < columns.size(); i++) {
            Column<?, ?, ?> column = columns.get(i).getColumn();
            Class<?> type = column.getFieldClass();
            columnTypes[i] = type;
            columnCodecs.add(codecs.codecFor(type).orElseThrow(() -> new DaobabException(
                    "Column %s holds %s, which the codec registry has no codec for: register one", column.getColumnName(), type.getName())));
        }
        this.store = new RowStore(columnCodecs, initialCapacity);
        this.indexes = new AtomicReferenceArray<>(columns.size());
    }

    /**
     * The value of each column of the row, by column.
     */
    protected abstract Object[] valuesOf(R row);

    /**
     * The row of the values read back, by column.
     */
    protected abstract R rowOf(Object[] values);

    /**
     * The matched rows, to compute the query's functions (aggregates...) on.
     */
    protected abstract Plates platesOf(List<R> rows);

    /**
     * Appends a row.
     *
     * @return {@code true}
     */
    public boolean add(R row) {
        return addAll(List.of(row));
    }

    /**
     * Appends the rows.
     *
     * @return {@code true}
     */
    public boolean addAll(Collection<? extends R> rows) {
        List<Object[]> values = new ArrayList<>(rows.size());
        for (R row : rows) {
            Object[] rowValues = valuesOf(row);
            int column = store.mismatchedColumn(rowValues);
            if (column >= 0) {
                throw new DaobabException("Column %s holds %s, not a %s", columns.get(column).getColumn().getColumnName(),
                        rowValues[column].getClass().getName(), columnTypes[column].getName());
            }
            values.add(rowValues);
        }
        return writing(() -> {
            values.forEach(store::add);
            return true;
        });
    }

    /**
     * Removes the row at the position: the rows after it move one position down.
     */
    public void remove(int position) {
        writing(() -> {
            store.remove(position);
            return null;
        });
    }

    /**
     * The row at the position (from 0, in the order the rows were added).
     */
    public R get(int position) {
        return reading(() -> rowOf(store.readRow(position)));
    }

    /**
     * The chosen columns of the row at the position.
     */
    public Plate getPlate(int position, Collection<TableColumn> chosenColumns) {
        return reading(() -> plateAt(position, chosenColumns, columnsOf(chosenColumns)));
    }

    public int size() {
        return reading(store::size);
    }

    public boolean isEmpty() {
        return size() == 0;
    }

    @Override
    public long getBufferMemoryUsage() {
        return reading(store::reservedBytes);
    }

    /**
     * Runs the action under the shared lock of the queries.
     */
    protected final <T> T reading(Supplier<T> action) {
        Lock readLock = lock.readLock();
        readLock.lock();
        try {
            return action.get();
        } finally {
            readLock.unlock();
        }
    }

    private <T> T writing(Supplier<T> action) {
        Lock writeLock = lock.writeLock();
        writeLock.lock();
        try {
            T result = action.get();
            //the indexes hold the positions of the former rows
            for (int i = 0; i < indexes.length(); i++) {
                indexes.set(i, null);
            }
            return result;
        } finally {
            writeLock.unlock();
        }
    }

    /**
     * The rows at the positions (under the lock of the query).
     */
    protected final List<R> rowsAt(List<Integer> positions) {
        List<R> rows = new ArrayList<>(positions.size());
        for (int position : positions) {
            rows.add(rowOf(store.readRow(position)));
        }
        return rows;
    }

    /**
     * The column of the buffer: the same column of the same entity, else the column of the same field name.
     */
    protected final int columnOf(Field<?, ?, ?> field) {
        for (int i = 0; i < columns.size(); i++) {
            if (columns.get(i).getColumn().equalsFieldAndEntity(field)) {
                return i;
            }
        }
        for (int i = 0; i < columns.size(); i++) {
            if (columns.get(i).getColumn().equalsField(field)) {
                return i;
            }
        }
        throw new DaobabException("Column '%s' is not related to the buffer.", field.getFieldName());
    }

    private int[] columnsOf(Collection<TableColumn> chosenColumns) {
        int[] chosen = new int[chosenColumns.size()];
        int i = 0;
        for (TableColumn column : chosenColumns) {
            chosen[i++] = columnOf(column.getColumn());
        }
        return chosen;
    }

    private Plate plateAt(int position, Collection<TableColumn> chosenColumns, int[] chosen) {
        Plate plate = PlateCreator.ofTableColumnList(chosenColumns);
        int i = 0;
        for (TableColumn column : chosenColumns) {
            plate.setValue(column, store.read(position, chosen[i++]));
        }
        return plate;
    }

    /**
     * The positions of the rows the query selects: matching its WHERE, in its ORDER BY (the buffer's order without
     * one) and cut by its LIMIT. Called under the lock of the query.
     *
     * @param maxRows at most this many rows ({@code 0} or less for all): a {@code findOne} stops the scan at its row
     *                when there is no order, and keeps only the first row of an order instead of sorting them all
     */
    protected final List<Integer> select(Query<?, ?, ?> query, int maxRows) {
        boolean unordered = query.getOrderBy() == null;
        Limit limit = query.getLimit();
        int offset = 0;
        long end = Long.MAX_VALUE;
        if (unordered) {
            if (limit != null) {
                offset = limit.getOffset();
                if (limit.getLimit() > 0) {
                    end = (long) offset + limit.getLimit();
                }
            }
            if (maxRows > 0) {
                end = Math.min(end, (long) offset + maxRows);
            }
        }
        List<Integer> rows = matching(query.getWhereWrapper(), offset, end);
        return unordered ? rows : orderAndLimit(rows, query, maxRows);
    }

    /**
     * The positions of the rows matching the WHERE ({@code null} for all), from the {@code offset}-th to before the
     * {@code end}-th match.
     */
    @SuppressWarnings("rawtypes")
    private List<Integer> matching(Where where, int offset, long end) {
        Candidates candidates = where == null ? Candidates.ALL : candidates(where);
        Predicate<Integer> test = candidates.exact() ? null : rowTest(where);
        BitSet bits = candidates.rows();
        int size = store.size();
        List<Integer> rows = new ArrayList<>();
        int matched = 0;
        for (int p = bits == null ? 0 : bits.nextSetBit(0); p >= 0 && p < size; p = bits == null ? p + 1 : bits.nextSetBit(p + 1)) {
            if (test != null && !test.test(p)) {
                continue;
            }
            int index = matched++;
            if (index < offset) {
                continue;
            }
            rows.add(p);
            if (index + 1L >= end) {
                break;
            }
        }
        return rows;
    }

    /**
     * The test of the WHERE on a row position, reading the values from the store; {@code null} when it has no
     * condition.
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private Predicate<Integer> rowTest(Where where) {
        RowValues<Integer> values = column -> {
            int c = columnOf(column);
            return position -> store.read(position, c);
        };
        GeneralWhereAnd<Integer> predicate = OR.equals(where.getRelationBetweenExpressions())
                ? new GeneralWhereOr<>(where, null, values)
                : new GeneralWhereAnd<>(where, null, values);
        return predicate.isEmpty() ? null : predicate;
    }

    /**
     * Sorts the matched rows by the query's ORDER BY - with the rule the heap buffers use - and cuts its LIMIT.
     *
     * @param maxRows at most this many rows, {@code 0} or less for no cap
     */
    @SuppressWarnings("rawtypes")
    private List<Integer> orderAndLimit(List<Integer> rows, Query<?, ?, ?> query, int maxRows) {
        List<OrderField> orderFields = query.getOrderBy().toOrderFieldList();
        List<Function<Integer, Object>> readers = new ArrayList<>(orderFields.size());
        boolean[] ascending = new boolean[orderFields.size()];
        for (int k = 0; k < orderFields.size(); k++) {
            OrderField orderField = orderFields.get(k);
            int column = columnOf(orderField.getField());
            readers.add(position -> store.read(position, column));
            ascending[k] = OrderDirection.ORDERASC.equals(orderField.getDirection());
        }
        Limit limit = query.getLimit();
        int offset = limit == null ? 0 : limit.getOffset();
        //a limit of 0 means "no limit" (only an offset), as in EntityList.limit
        int count = limit == null ? 0 : limit.getLimit();
        if (maxRows > 0) {
            count = count > 0 ? Math.min(count, maxRows) : maxRows;
        }
        return RowOrdering.orderAndLimit(rows, readers, ascending, offset, count);
    }

    /**
     * The rows the indexes leave for a WHERE: {@code rows} {@code null} for every row, and {@code exact} when they
     * are its very rows (else the WHERE has to be tested on them).
     */
    private record Candidates(BitSet rows, boolean exact) {
        static final Candidates ALL = new Candidates(null, true);
        static final Candidates UNANSWERED = new Candidates(null, false);
    }

    /**
     * The rows the indexes leave for the clause. Under an AND each answered condition narrows them; under an OR
     * every condition has to be answered (or the indexes cannot narrow them at all); a NOT clause is
     * {@code NOT a AND NOT b} - a condition by its complementary operator, an inner clause by the rows it does not
     * match, as the predicates have it.
     */
    @SuppressWarnings("rawtypes")
    private Candidates candidates(Where where) {
        boolean or = OR.equals(where.getRelationBetweenExpressions());
        boolean negated = NOT.equals(where.getRelationBetweenExpressions());
        if (or && !answerable(where)) {
            //not worth building an index for
            return Candidates.UNANSWERED;
        }
        BitSet rows = null;
        boolean exact = true;
        for (int i = 1; i < where.getCounter(); i++) {
            Candidates part = candidates(where, i, negated);
            if (part.rows() == null) {
                if (or) {
                    //an OR with a condition matching every row, or one the indexes do not answer
                    return part;
                }
                exact &= part.exact();
                continue;
            }
            exact &= part.exact();
            if (rows == null) {
                rows = (BitSet) part.rows().clone();
            } else if (or) {
                rows.or(part.rows());
            } else {
                rows.and(part.rows());
            }
        }
        return new Candidates(rows, exact);
    }

    @SuppressWarnings("rawtypes")
    private Candidates candidates(Where where, int i, boolean negated) {
        Where inner = where.getInnerWhere(i);
        if (inner != null) {
            Candidates candidates = candidates(inner);
            if (!negated) {
                return candidates;
            }
            if (!candidates.exact()) {
                //the rows it leaves may match it or not: so may the others
                return Candidates.UNANSWERED;
            }
            BitSet complement = new BitSet();
            if (candidates.rows() != null) {
                complement.set(0, store.size());
                complement.andNot(candidates.rows());
            }
            return new Candidates(complement, true);
        }
        Column<?, ?, ?> column = where.getKeyForPointer(i);
        Operator operator = where.getRelationForPointer(i);
        if (column == null || operator == null) {
            return Candidates.UNANSWERED;
        }
        if (negated) {
            operator = operator.negated();
        }
        Object value = where.getValueForPointer(i);
        int c = columnOf(column);
        if (!ColumnIndex.answers(columnTypes[c], operator, value)) {
            return Candidates.UNANSWERED;
        }
        return new Candidates(index(c).rows(operator, value), true);
    }

    /**
     * Whether the indexes answer every condition of the clause.
     */
    @SuppressWarnings("rawtypes")
    private boolean answerable(Where where) {
        boolean negated = NOT.equals(where.getRelationBetweenExpressions());
        for (int i = 1; i < where.getCounter(); i++) {
            Where inner = where.getInnerWhere(i);
            if (inner != null) {
                if (!answerable(inner)) {
                    return false;
                }
                continue;
            }
            Column<?, ?, ?> column = where.getKeyForPointer(i);
            Operator operator = where.getRelationForPointer(i);
            if (column == null || operator == null) {
                return false;
            }
            Operator asTested = negated ? operator.negated() : operator;
            if (!ColumnIndex.answers(columnTypes[columnOf(column)], asTested, where.getValueForPointer(i))) {
                return false;
            }
        }
        return true;
    }

    /**
     * The column's index, built from the rows when it has none (under the lock of the query: no change can happen
     * while it is built).
     */
    private ColumnIndex index(int column) {
        ColumnIndex index = indexes.get(column);
        if (index == null) {
            indexes.compareAndSet(column, null, ColumnIndex.build(store.size(), position -> store.read(position, column)));
            index = indexes.get(column);
        }
        return index;
    }

    /**
     * The matched rows with the query's functions (aggregates...) applied, then ordered, cut and narrowed to its
     * fields - as the heap buffers do it. The functions see every row of the WHERE: the LIMIT applies to their result.
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private Plates functionResults(Query<?, ?, ?> query, Map<Integer, ColumnFunction<?, ?, ?, ?>> functions, List<TableColumn> fields) {
        List<R> matched = reading(() -> rowsAt(matching(query.getWhereWrapper(), 0, Long.MAX_VALUE)));
        return new BufferFunctionManager().applyFunctions(platesOf(matched), functions)
                .orderAndLimit((Query) query)
                .sanitise(fields);
    }

    @SuppressWarnings("unchecked")
    @Override
    public <E extends Entity, F> F readField(BufferQueryField<E, F> query) {
        List<F> values = readFieldList(query, 1);
        return values.isEmpty() ? null : values.getFirst();
    }

    @Override
    public <E extends Entity, F> List<F> readFieldList(BufferQueryField<E, F> query) {
        return readFieldList(query, 0);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private <E extends Entity, F> List<F> readFieldList(BufferQueryField<E, F> query, int maxRows) {
        getAccessProtector().removeViolatedInfoColumns3(query.getFields(), OperationType.READ);
        if (!query.getFunctionMap().isEmpty()) {
            ColumnFunction<?, F, ?, ?> function = (ColumnFunction<?, F, ?, ?>) query.getFunctionMap().get(0);
            List<F> values = new ArrayList<>();
            functionResults(query, query.getFunctionMap(), query.getFields()).forEach(plate -> values.add(plate.getFunctionValue(function)));
            return values;
        }
        return reading(() -> {
            int column = columnOf(query.getFields().getFirst().getColumn());
            List<Integer> positions = select(query, maxRows);
            List<F> values = new ArrayList<>(positions.size());
            for (int position : positions) {
                values.add((F) store.read(position, column));
            }
            return values;
        });
    }

    @Override
    public Plate readPlate(BufferQueryPlate query) {
        Plates plates = readPlateList(query, 1);
        return plates.isEmpty() ? null : plates.getFirst();
    }

    @Override
    public Plates readPlateList(BufferQueryPlate query) {
        return readPlateList(query, 0);
    }

    private Plates readPlateList(BufferQueryPlate query, int maxRows) {
        getAccessProtector().removeViolatedInfoColumns(query.getFields(), OperationType.READ);
        List<TableColumn> fields = query.getFields();
        if (!query.getFunctionMap().isEmpty()) {
            return functionResults(query, query.getFunctionMap(), fields);
        }
        return reading(() -> {
            int[] chosen = columnsOf(fields);
            List<Plate> plates = new ArrayList<>();
            for (int position : select(query, maxRows)) {
                plates.add(plateAt(position, fields, chosen));
            }
            return new PlateBuffer(plates);
        });
    }

    /**
     * Removes the rows the query selects (its WHERE, ORDER BY and LIMIT).
     *
     * @return the rows removed
     */
    @Override
    public <E extends Entity> int delete(BufferQueryDelete<E> query, boolean transaction) {
        getAccessProtector().validateEntityAllowedFor(query.getEntityName(), OperationType.DELETE);
        return deleteRows(query);
    }

    /**
     * Sets the values of the query's SET on the rows it selects (its WHERE, ORDER BY and LIMIT). A value not of its
     * column's type is refused before any row changes.
     *
     * @return the rows updated
     */
    @Override
    public <E extends Entity> int update(BufferQueryUpdate<E> query, boolean transaction) {
        getAccessProtector().validateEntityAllowedFor(query.getEntityName(), OperationType.UPDATE);
        return updateRows(query);
    }

    /**
     * Adds the entity of the query as a row. A primary key of a sequence or of an auto increment the entity has no
     * value of gets the greatest one of the buffer plus one, as a database would give the next one.
     *
     * @return the entity added: with its generated key
     */
    @Override
    public <E extends Entity> E insert(BufferQueryInsert<E> query, boolean transaction) {
        getAccessProtector().validateEntityAllowedFor(query.getEntityName(), OperationType.INSERT);
        return writing(() -> {
            E inserted = keyed(query, new NextKey());
            addAll(List.of(rowToInsert(inserted)));
            return inserted;
        });
    }

    /**
     * As {@link #insert(BufferQueryInsert, boolean)}: the buffer has no transactions, an insert is done at once.
     */
    @Override
    public <E extends Entity> E insert(BufferQueryInsert<E> query, Propagation propagation) {
        return insert(query, false);
    }

    /**
     * Adds the entities as rows, at once: a value not of its column's type refuses them all.
     */
    @Override
    public <E extends Entity> boolean insertAll(Collection<E> entities) {
        return writing(() -> {
            NextKey nextKey = new NextKey();
            List<R> rows = new ArrayList<>(entities.size());
            for (E entity : entities) {
                BufferQueryInsert<E> query = new BufferQueryInsert<>(this, entity);
                getAccessProtector().validateEntityAllowedFor(query.getEntityName(), OperationType.INSERT);
                rows.add(rowToInsert(keyed(query, nextKey)));
            }
            return addAll(rows);
        });
    }

    /**
     * As {@link #insertAll(Collection)}: the buffer has no transactions to commit.
     */
    @Override
    public <E extends Entity> boolean insertAll(Collection<E> entities, int commitEvery) {
        return insertAll(entities);
    }

    /**
     * The row of the inserted entity.
     */
    protected abstract R rowToInsert(Entity entity);

    /**
     * The next key of a sequence or an auto increment, within one insert of rows.
     */
    private static final class NextKey {
        private Object last;
    }

    /**
     * The entity of the insert, with the next key when the buffer has to give one.
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private <E extends Entity> E keyed(BufferQueryInsert<E> query, NextKey nextKey) {
        E entity = query.getEntity();
        if (entity == null) {
            throw new DaobabException("An insert into an off-heap buffer needs an entity");
        }
        IdGeneratorType generator = query.getDictIdGenerator();
        if (!(entity instanceof PrimaryKey pk) || pk.getId() != null
                || !(IdGeneratorType.SEQUENCE.equals(generator) || IdGeneratorType.AUTO_INCREMENT.equals(generator))) {
            return entity;
        }
        int column = columnOf(pk.colID());
        if (nextKey.last == null) {
            Object greatest = null;
            for (int position = 0; position < store.size(); position++) {
                Object key = store.read(position, column);
                if (key != null && (greatest == null || ((Comparable) key).compareTo(greatest) > 0)) {
                    greatest = key;
                }
            }
            nextKey.last = greatest == null ? zeroOf(columnTypes[column], pk) : greatest;
        }
        nextKey.last = plusOne(nextKey.last, pk);
        return (E) pk.colID().setValue((RelatedTo) entity, nextKey.last);
    }

    private static Object zeroOf(Class<?> type, PrimaryKey<?, ?, ?> pk) {
        if (Integer.class.equals(type)) return 0;
        if (Long.class.equals(type)) return 0L;
        if (BigDecimal.class.equals(type)) return BigDecimal.ZERO;
        if (BigInteger.class.equals(type)) return BigInteger.ZERO;
        throw new DaobabException("An off-heap buffer cannot give the next key of %s: its type %s is not a number, set the key",
                pk.colID().getColumnName(), type.getName());
    }

    private static Object plusOne(Object key, PrimaryKey<?, ?, ?> pk) {
        return switch (key) {
            case Integer i -> i + 1;
            case Long l -> l + 1;
            case BigDecimal d -> d.add(BigDecimal.ONE);
            case BigInteger b -> b.add(BigInteger.ONE);
            default -> zeroOf(key.getClass(), pk);
        };
    }

    /**
     * As {@link #delete(BufferQueryDelete, boolean)}: the buffer has no transactions, a delete is done at once.
     */
    @Override
    public <E extends Entity> int delete(BufferQueryDelete<E> query, Propagation propagation) {
        return delete(query, false);
    }

    /**
     * As {@link #update(BufferQueryUpdate, boolean)}: the buffer has no transactions, an update is done at once.
     */
    @Override
    public <E extends Entity> int update(BufferQueryUpdate<E> query, Propagation propagation) {
        return update(query, false);
    }

    private int deleteRows(Query<?, ?, ?> query) {
        return writing(() -> {
            List<Integer> positions = select(query, 0);
            if (!positions.isEmpty()) {
                BitSet removed = new BitSet(store.size());
                positions.forEach(removed::set);
                store.removeAll(removed);
            }
            return positions.size();
        });
    }

    private int updateRows(BufferQueryUpdate<?> query) {
        SetFields set = query.getSetFields();
        if (set == null || set.size() == 0) {
            throw new AtLeastOneColumnToUpdateIsRequired();
        }
        int[] setColumns = new int[set.size()];
        Object[] setValues = new Object[set.size()];
        for (int i = 0; i < setColumns.length; i++) {
            int column = columnOf(set.getFieldForPointer(i + 1));
            Object value = set.getValueForPointer(i + 1);
            if (value != null && !columnTypes[column].isInstance(value)) {
                throw new DaobabException("Column %s holds %s, not a %s", columns.get(column).getColumn().getColumnName(),
                        columnTypes[column].getName(), value.getClass().getName());
            }
            setColumns[i] = column;
            setValues[i] = value;
        }
        return writing(() -> {
            List<Integer> positions = select(query, 0);
            for (int position : positions) {
                Object[] row = store.readRow(position);
                for (int i = 0; i < setColumns.length; i++) {
                    row[setColumns[i]] = setValues[i];
                }
                store.replace(position, row);
            }
            return positions.size();
        });
    }


    @Override
    public List<Entity> getTables() {
        return Collections.emptyList();
    }

    @Override
    public boolean isTransactionActive() {
        return false;
    }

    @Override
    public AccessProtector getAccessProtector() {
        return accessProtector;
    }

    @Override
    public void setAccessProtector(AccessProtector accessProtector) {
        this.accessProtector = accessProtector;
    }
}
