package io.daobab.target.buffer.nonheap;

import io.daobab.result.predicate.ValuePredicates;
import io.daobab.statement.condition.Operator;
import io.daobab.statement.condition.base.OrderComparator;

import java.time.temporal.TemporalAccessor;
import java.util.*;
import java.util.function.IntFunction;
import java.util.function.Predicate;

/**
 * The index of a column of an off-heap buffer: the positions of its rows sorted by the column's value - in the order
 * of {@link OrderComparator#compareAscending}, rows of equal values in their own order - and the positions of its
 * nulls. It keeps no copy of the values (it reads them from the rows), only four bytes a row.
 * <p>
 * It answers a condition with exactly the rows {@link ValuePredicates} matches: a range ({@code >}, {@code <=}...)
 * is a slice of the sorted rows, since the predicate compares with the same rule; an {@code =} or an {@code IN} value
 * is looked up by a binary search, and the predicate then tested on the rows of an equal order (a text equal but for
 * its case, ...). The {@code NOT} operators are the rest of the non-null rows, {@code LIKE} is not answered.
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
final class ColumnIndex {

    /** The positions of the non-null values, sorted by the value. */
    private final int[] sorted;
    /** The positions of the nulls, in their order. */
    private final int[] nulls;
    private final IntFunction<Object> values;

    private ColumnIndex(int[] sorted, int[] nulls, IntFunction<Object> values) {
        this.sorted = sorted;
        this.nulls = nulls;
        this.values = values;
    }

    /**
     * Indexes the values of the positions 0 to {@code size} - 1.
     *
     * @param values the value at a position
     */
    static ColumnIndex build(int size, IntFunction<Object> values) {
        Object[] keys = new Object[size];
        int nullCount = 0;
        for (int position = 0; position < size; position++) {
            keys[position] = values.apply(position);
            if (keys[position] == null) {
                nullCount++;
            }
        }
        int[] nulls = new int[nullCount];
        Integer[] order = new Integer[size - nullCount];
        int n = 0;
        int o = 0;
        for (int position = 0; position < size; position++) {
            if (keys[position] == null) {
                nulls[n++] = position;
            } else {
                order[o++] = position;
            }
        }
        //a stable sort: equal values keep the order of their rows
        Arrays.sort(order, (a, b) -> OrderComparator.compareAscending(keys[a], keys[b]));
        int[] sorted = new int[order.length];
        for (int i = 0; i < order.length; i++) {
            sorted[i] = order[i];
        }
        return new ColumnIndex(sorted, nulls, values);
    }

    /**
     * Whether a column of the type can be indexed: its values are ordered.
     */
    static boolean indexes(Class<?> type) {
        return Number.class.isAssignableFrom(type) || type == String.class || type == Character.class
                || type == Boolean.class || Date.class.isAssignableFrom(type) || type == UUID.class || type.isEnum()
                || (TemporalAccessor.class.isAssignableFrom(type) && Comparable.class.isAssignableFrom(type));
    }

    /**
     * Whether an index of a column of the type answers the condition: a value of another kind than the column's is
     * compared in another order, so it is left to the rows.
     */
    static boolean answers(Class<?> type, Operator operator, Object value) {
        if (operator == null || !indexes(type)) {
            return false;
        }
        return switch (operator) {
            case IS_NULL, NOT_NULL -> true;
            case IN, NOT_IN -> value instanceof Collection<?> list
                    ? list.stream().allMatch(v -> v == null || orderedAsTheColumn(type, v))
                    : value == null || orderedAsTheColumn(type, value);
            case EQ, NOT_EQ, GT, GTEQ, LT, LTEQ ->
                    value == null || (!(value instanceof Collection) && orderedAsTheColumn(type, value));
            case LIKE, NOT_LIKE -> false;
        };
    }

    private static boolean orderedAsTheColumn(Class<?> type, Object value) {
        if (value instanceof Number) {
            return Number.class.isAssignableFrom(type);
        }
        if (value instanceof Date) {
            return Date.class.isAssignableFrom(type);
        }
        return type.isInstance(value);
    }

    /**
     * The positions of the rows matching the condition (one {@link #answers} accepts).
     */
    BitSet rows(Operator operator, Object value) {
        return switch (operator) {
            case IS_NULL -> positions(nulls);
            case NOT_NULL -> slice(0, sorted.length);
            case EQ -> value == null ? new BitSet() : equalRows(Operator.EQ, List.of(value), value);
            case NOT_EQ -> value == null ? new BitSet() : allBut(equalRows(Operator.EQ, List.of(value), value));
            case IN -> inRows(value);
            case NOT_IN -> value == null ? new BitSet() : allBut(inRows(value));
            case GT -> value == null ? new BitSet() : slice(upperBound(value), sorted.length);
            case GTEQ -> value == null ? new BitSet() : slice(lowerBound(value), sorted.length);
            case LT -> value == null ? new BitSet() : slice(0, lowerBound(value));
            case LTEQ -> value == null ? new BitSet() : slice(0, upperBound(value));
            case LIKE, NOT_LIKE -> throw new IllegalArgumentException("An index does not answer " + operator);
        };
    }

    private BitSet inRows(Object value) {
        List<Object> list = new ArrayList<>();
        if (value instanceof Collection<?> collection) {
            collection.stream().filter(Objects::nonNull).forEach(list::add);
        } else if (value != null) {
            list.add(value);
        }
        return equalRows(Operator.IN, list, value);
    }

    /**
     * The rows whose value has an equal order to one of the values and matches the condition.
     */
    private BitSet equalRows(Operator operator, List<Object> lookedUp, Object conditionValue) {
        Predicate<Object> condition = ValuePredicates.of(operator, conditionValue);
        BitSet rows = new BitSet();
        for (Object value : lookedUp) {
            for (int i = lowerBound(value); i < sorted.length; i++) {
                Object found = values.apply(sorted[i]);
                if (OrderComparator.compareAscending(found, value) != 0) {
                    break;
                }
                if (condition.test(found)) {
                    rows.set(sorted[i]);
                }
            }
        }
        return rows;
    }

    /**
     * The non-null rows but the given ones.
     */
    private BitSet allBut(BitSet excluded) {
        BitSet rows = slice(0, sorted.length);
        rows.andNot(excluded);
        return rows;
    }

    private BitSet slice(int from, int to) {
        BitSet rows = new BitSet();
        for (int i = from; i < to; i++) {
            rows.set(sorted[i]);
        }
        return rows;
    }

    private static BitSet positions(int[] positions) {
        BitSet rows = new BitSet();
        for (int position : positions) {
            rows.set(position);
        }
        return rows;
    }

    /**
     * The first sorted index whose value is not below the given one.
     */
    private int lowerBound(Object value) {
        int low = 0;
        int high = sorted.length;
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (OrderComparator.compareAscending(values.apply(sorted[middle]), value) < 0) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        return low;
    }

    /**
     * The first sorted index whose value is above the given one.
     */
    private int upperBound(Object value) {
        int low = 0;
        int high = sorted.length;
        while (low < high) {
            int middle = (low + high) >>> 1;
            if (OrderComparator.compareAscending(values.apply(sorted[middle]), value) <= 0) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        return low;
    }
}
