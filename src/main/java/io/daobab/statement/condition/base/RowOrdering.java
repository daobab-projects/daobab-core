package io.daobab.statement.condition.base;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.function.Function;

/**
 * The ORDER BY and LIMIT of the in-memory buffers (entities, plates and the off-heap rows alike), comparing with
 * {@link OrderComparator#compareAscending}.
 * <ul>
 *     <li>Each row's order values are read once, not on every comparison (a sort makes about {@code n log n} of them,
 *     each one reading the values of two rows).</li>
 *     <li>A limit taking a small part of the rows (a {@code findOne}, a "top 10") keeps only the rows it needs in a
 *     bounded heap - {@code n log k} - instead of sorting them all.</li>
 * </ul>
 * The result is the same as that of a stable sort cut by the limit: rows equal by the order keep their original
 * order.
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public final class RowOrdering {

    /** A limit up to this part of the rows is served by the bounded heap rather than a full sort. */
    private static final int TOP_ROWS_SHARE = 8;

    private RowOrdering() {
    }

    /**
     * Orders the rows and cuts the window {@code [offset, offset + limit)}.
     *
     * @param rows       the rows, left unchanged
     * @param keyReaders one reader of an order value per ORDER BY entry
     * @param ascending  the direction of each entry
     * @param offset     the number of the first rows to skip
     * @param limit      the number of rows to return, {@code 0} or less for all of them
     * @return a new list
     */
    public static <T> List<T> orderAndLimit(List<T> rows, List<? extends Function<? super T, ?>> keyReaders,
                                            boolean[] ascending, int offset, int limit) {
        int size = rows.size();
        int from = Math.min(Math.max(offset, 0), size);
        int to = limit > 0 ? (int) Math.min((long) from + limit, size) : size;
        if (from >= to) {
            return new ArrayList<>();
        }
        int keyCount = keyReaders.size();
        if (keyCount == 0 || size == 1) {
            return new ArrayList<>(rows.subList(from, to));
        }

        Object[][] keys = new Object[keyCount][size];
        for (int k = 0; k < keyCount; k++) {
            Function<? super T, ?> reader = keyReaders.get(k);
            Object[] column = keys[k];
            for (int i = 0; i < size; i++) {
                T row = rows.get(i);
                column[i] = row == null ? null : reader.apply(row);
            }
        }

        Comparator<Integer> byKeys = (a, b) -> {
            for (int k = 0; k < keyCount; k++) {
                int result = OrderComparator.compareAscending(keys[k][a], keys[k][b]);
                if (result != 0) {
                    return ascending[k] ? result : -result;
                }
            }
            //the original position settles a tie, so the order is total and the same as a stable sort's
            return Integer.compare(a, b);
        };

        Integer[] positions = to < size && to <= size / TOP_ROWS_SHARE
                ? topPositions(size, to, byKeys)
                : allPositionsSorted(size, byKeys);

        List<T> result = new ArrayList<>(to - from);
        for (int i = from; i < to; i++) {
            result.add(rows.get(positions[i]));
        }
        return result;
    }

    private static Integer[] allPositionsSorted(int size, Comparator<Integer> byKeys) {
        Integer[] positions = new Integer[size];
        for (int i = 0; i < size; i++) {
            positions[i] = i;
        }
        Arrays.sort(positions, byKeys);
        return positions;
    }

    /** The positions of the first {@code count} rows in the order, sorted, found with a heap of that size. */
    private static Integer[] topPositions(int size, int count, Comparator<Integer> byKeys) {
        //the greatest of the rows kept so far is at the head, ready to be replaced by a smaller one
        PriorityQueue<Integer> kept = new PriorityQueue<>(count, byKeys.reversed());
        for (int i = 0; i < size; i++) {
            if (kept.size() < count) {
                kept.add(i);
            } else if (byKeys.compare(i, kept.peek()) < 0) {
                kept.poll();
                kept.add(i);
            }
        }
        Integer[] positions = kept.toArray(new Integer[0]);
        Arrays.sort(positions, byKeys);
        return positions;
    }
}
