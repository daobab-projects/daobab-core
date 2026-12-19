package io.daobab.target.buffer.nonheap;

import io.daobab.target.buffer.nonheap.codec.CodecRegistry;
import io.daobab.target.buffer.nonheap.codec.ColumnCodec;
import io.daobab.test.dao.Lang;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The off-heap rows: every built-in codec keeps its values whole, nulls included; the slots of removed rows are
 * reused; the bytes of removed texts are reclaimed; and the rows go on over many pages.
 */
class TestRowStore {

    private static RowStore storeOf(Object... samples) {
        CodecRegistry registry = new CodecRegistry();
        List<ColumnCodec<?>> codecs = new ArrayList<>();
        for (Object sample : samples) {
            codecs.add(registry.codecFor(sample.getClass()).orElseThrow());
        }
        return new RowStore(codecs, 16);
    }

    private static Object[] everyType() {
        Timestamp timestamp = Timestamp.valueOf("2024-02-29 23:59:58.123456789");
        return new Object[]{true, (byte) -5, (short) 300, 'ż', 123_456, 9_000_000_000L, 1.5f, 2.25d,
                new Date(1_000), java.sql.Date.valueOf("2020-02-03"), Time.valueOf("10:11:12"), timestamp,
                LocalDate.of(2020, 2, 29), LocalTime.of(23, 59, 59, 999_999_999),
                LocalDateTime.of(1969, 12, 31, 23, 59, 59, 1), Instant.ofEpochSecond(-5, 7),
                OffsetDateTime.of(2020, 1, 2, 3, 4, 5, 6, ZoneOffset.ofHours(-3)), new UUID(-1L, 42L),
                "zażółć gęślą jaźń \uD83D\uDE00", new byte[]{1, 2, 3}, new BigInteger("-123456789012345678901234567890"),
                new BigDecimal("-1234.5000"), Lang.German};
    }

    private static void assertRow(Object[] expected, Object[] actual) {
        assertEquals(expected.length, actual.length);
        for (int i = 0; i < expected.length; i++) {
            if (expected[i] instanceof byte[] bytes) {
                assertArrayEquals(bytes, (byte[]) actual[i], "column " + i);
            } else {
                assertEquals(expected[i], actual[i], "column " + i);
            }
        }
    }

    @Test
    void everyBuiltInTypeComesBackWhole() {
        Object[] values = everyType();
        RowStore store = storeOf(values);
        Object[] nulls = new Object[values.length];
        //every other column null: the bitmap spans three bytes
        Object[] mixed = new Object[values.length];
        for (int i = 0; i < values.length; i += 2) {
            mixed[i] = values[i];
        }

        store.add(values);
        store.add(nulls);
        store.add(mixed);

        assertRow(values, store.readRow(0));
        assertRow(nulls, store.readRow(1));
        assertRow(mixed, store.readRow(2));
        //the scale of a decimal and the nanoseconds of a timestamp are kept
        assertEquals(4, ((BigDecimal) store.read(0, 21)).scale());
        assertEquals(123_456_789, ((Timestamp) store.read(0, 11)).getNanos());
    }

    @Test
    void aValueOfAnotherTypeIsFound() {
        RowStore store = storeOf(1, "a");

        assertEquals(-1, store.mismatchedColumn(new Object[]{1, null}));
        assertEquals(1, store.mismatchedColumn(new Object[]{1, 2}));
    }

    @Test
    void aRemovedRowsSlotIsReused() {
        RowStore store = storeOf(1, 2L);
        for (int i = 0; i < 10; i++) {
            store.add(new Object[]{i, (long) i * 10});
        }
        long reserved = store.reservedBytes();

        for (int i = 0; i < 5; i++) {
            store.remove(0);
        }
        for (int i = 10; i < 15; i++) {
            store.add(new Object[]{i, (long) i * 10});
        }

        assertEquals(reserved, store.reservedBytes());
        assertEquals(10, store.size());
        for (int position = 0; position < 10; position++) {
            int id = (Integer) store.read(position, 0);
            assertEquals(position + 5, id);
            assertEquals((long) id * 10, store.read(position, 1));
        }
    }

    @Test
    void theBytesOfRemovedTextsAreReclaimed() {
        RowStore store = storeOf(1, "text");
        String large = "x".repeat(10_000);
        for (int i = 0; i < 300; i++) {
            store.add(new Object[]{i, i + large});
        }
        long reserved = store.reservedBytes();

        for (int i = 0; i < 250; i++) {
            store.remove(0);
        }

        assertTrue(store.reservedBytes() < reserved / 2, store.reservedBytes() + " of " + reserved);
        for (int position = 0; position < 50; position++) {
            assertEquals((position + 250) + large, store.read(position, 1));
        }
    }

    @Test
    void theRowsGoOnOverManyPages() {
        RowStore store = storeOf(1, "text");
        for (int i = 0; i < 200_000; i++) {
            store.add(new Object[]{i, "row " + i});
        }
        store.remove(100_000);

        assertEquals(199_999, store.size());
        for (int position = 0; position < store.size(); position++) {
            int id = position < 100_000 ? position : position + 1;
            assertEquals(id, store.read(position, 0));
            assertEquals("row " + id, store.read(position, 1));
        }
    }
}
