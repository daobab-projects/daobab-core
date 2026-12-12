package io.daobab.statement.condition.base;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The in-memory ORDER BY: {@link RowOrdering} must give exactly what a stable sort cut by the limit gives - also when
 * a small limit takes its bounded heap path - and {@link OrderComparator#compareAscending} keeps its order while
 * taking the fast paths.
 */
class TestRowOrdering {

    private record Row(int key, int second, int position) {
    }

    private static List<Row> rows(int count) {
        Random random = new Random(7);
        List<Row> rows = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            //few distinct keys: many ties, which must keep the original order
            rows.add(new Row(random.nextInt(20), random.nextInt(3), i));
        }
        return rows;
    }

    private static List<Row> expected(List<Row> rows, Comparator<Row> order, int offset, int limit) {
        List<Row> sorted = new ArrayList<>(rows);
        sorted.sort(order);
        int from = Math.min(offset, sorted.size());
        int to = limit > 0 ? Math.min(from + limit, sorted.size()) : sorted.size();
        return sorted.subList(from, to);
    }

    @Test
    void aLimitedOrderIsTheStableSortCutByTheLimit() {
        List<Row> rows = rows(2_000);
        List<Function<Row, Object>> readers = List.of(Row::key, Row::second);
        boolean[] keyAscSecondDesc = {true, false};
        Comparator<Row> order = Comparator.comparingInt(Row::key).thenComparing(Comparator.comparingInt(Row::second).reversed());

        //the first ones take the bounded heap (a limit up to an eighth of the rows), the last ones a full sort
        int[][] windows = {{0, 1}, {0, 10}, {5, 10}, {240, 10}, {0, 250}, {100, 900}, {0, 0}, {1_990, 50}, {3_000, 5}};
        for (int[] window : windows) {
            assertEquals(expected(rows, order, window[0], window[1]),
                    RowOrdering.orderAndLimit(rows, readers, keyAscSecondDesc, window[0], window[1]),
                    "offset " + window[0] + ", limit " + window[1]);
        }
    }

    @Test
    void theRowsAreLeftUnchanged() {
        List<Row> rows = rows(100);
        List<Row> copy = new ArrayList<>(rows);

        RowOrdering.orderAndLimit(rows, List.of(Row::key), new boolean[]{false}, 0, 0);

        assertEquals(copy, rows);
    }

    @Test
    void textsKeepTheirUpperCaseOrder() {
        //compared without building upper-cased copies, in the order the copies gave - String.CASE_INSENSITIVE_ORDER
        //would put '_' (between 'Z' and 'a') after the letters
        List<String> texts = List.of("a", "B", "_x", "Zeta", "zeta", "[", "a1", "A10", "ä", "Ä", "", "abc", "ABD");
        for (String t1 : texts) {
            for (String t2 : texts) {
                assertEquals(Integer.signum(t1.toUpperCase().compareTo(t2.toUpperCase())),
                        Integer.signum(OrderComparator.compareAscending(t1, t2)), t1 + " vs " + t2);
            }
        }
    }

    @Test
    void numbersCompareByValueAcrossTheirTypes() {
        assertTrue(OrderComparator.compareAscending(2, 10L) < 0);
        assertTrue(OrderComparator.compareAscending(Integer.MAX_VALUE, Long.MAX_VALUE) < 0);
        assertEquals(0, OrderComparator.compareAscending(new BigDecimal("1.50"), 1.5d));
        assertTrue(OrderComparator.compareAscending(1.5f, 2) < 0);
        assertTrue(OrderComparator.compareAscending(-0.5d, (short) -1) > 0);
    }

    @Test
    void dateAndTimeTypesUseTheirOwnOrder() {
        Timestamp earlier = Timestamp.valueOf("2020-01-01 10:00:00.000000100");
        Timestamp later = Timestamp.valueOf("2020-01-01 10:00:00.000000200");
        //the same millisecond: only the nanoseconds tell them apart
        assertTrue(OrderComparator.compareAscending(earlier, later) < 0);

        //08:00 UTC is before 09:00 UTC, though its text "10:00+02:00" is after "09:00Z"
        ZonedDateTime eightUtc = ZonedDateTime.of(2020, 1, 1, 10, 0, 0, 0, ZoneOffset.ofHours(2));
        ZonedDateTime nineUtc = ZonedDateTime.of(2020, 1, 1, 9, 0, 0, 0, ZoneOffset.UTC);
        assertTrue(OrderComparator.compareAscending(eightUtc, nineUtc) < 0);

        //the text "PT10S" is before "PT9S"
        assertTrue(OrderComparator.compareAscending(Duration.ofSeconds(9), Duration.ofSeconds(10)) < 0);
    }

    @Test
    void enumsAndUuidsKeepTheTextOrder() {
        //as a database orders an enum stored by its name, and a UUID by its hexadecimal form
        assertTrue(OrderComparator.compareAscending(TimeUnit.DAYS, TimeUnit.NANOSECONDS) < 0);
        assertTrue(OrderComparator.compareAscending(new UUID(-1L, 0L), new UUID(1L, 0L)) > 0);
    }
}
