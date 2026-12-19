package io.daobab.target.buffer.nonheap;

import io.daobab.error.DaobabException;
import io.daobab.model.Plate;
import io.daobab.query.base.QueryWhisperer;
import io.daobab.statement.function.FunctionWhispererBuffer;
import io.daobab.target.buffer.nonheap.codec.CodecRegistry;
import io.daobab.target.buffer.nonheap.codec.Codecs;
import io.daobab.target.buffer.single.EntityList;
import io.daobab.target.buffer.single.Plates;
import io.daobab.test.dao.Lang;
import io.daobab.test.dao.SakilaTables;
import io.daobab.test.dao.table.Film;
import io.daobab.test.dao.table.Language;
import io.daobab.test.dao.table.Staff;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Exercises the off-heap {@link NonHeapEntities} buffer: build, add, remove and read back, asserting that the
 * bookkeeping (size, positions, values) stays correct - the scenario {@code EntityBufferTest.test2} runs.
 */
class TestNonHeapEntities implements SakilaTables, QueryWhisperer, FunctionWhispererBuffer {

    private static Film film(int id, String rating, int length) {
        //Table is immutable: each setter returns a new entity, so chain them
        return new Film()
                .setFilmId(id)
                .setDescription("d" + id)
                .setRating(rating)
                .setLength(length);
    }

    private static List<Film> films(int count) {
        List<Film> list = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            list.add(film(i, i % 2 == 0 ? "good" : "poor", 60 + i));
        }
        return list;
    }

    @Test
    void buildsFromListAndReadsBack() {
        List<Film> source = films(10);
        NonHeapEntities<Film> buf = new NonHeapEntities<>(source);

        assertEquals(10, buf.size());
        for (int i = 0; i < buf.size(); i++) {
            Film f = buf.get(i);
            assertEquals(i + 1, f.getFilmId());
            assertEquals(60 + i + 1, f.getLength());
            assertEquals(source.get(i).getRating(), f.getRating());
        }
    }

    @Test
    void addRemoveAddKeepsSizeAndValues() {
        List<Film> source = films(10);
        NonHeapEntities<Film> buf = new NonHeapEntities<>(source);

        //add 5 more (ids 1..5 again)
        for (int i = 0; i < 5; i++) {
            buf.add(source.get(i));
        }
        assertEquals(15, buf.size());

        //remove two rows
        buf.remove(3);
        buf.remove(2);
        assertEquals(13, buf.size());

        //add 5 more (ids 6..10)
        for (int i = 5; i < 10; i++) {
            buf.add(source.get(i));
        }
        assertEquals(18, buf.size());

        //every row must be readable and consistent (no crash, no null id)
        for (int i = 0; i < buf.size(); i++) {
            Film f = buf.get(i);
            assertEquals(f.getFilmId(), f.getLength() - 60, "row " + i + " is inconsistent: " + f);
        }
    }

    @Test
    void theColumnTypesOfTheEntitiesComeBack() {
        //a Boolean, a byte[] and an enum had no codec: such an entity could not be buffered
        Timestamp updated = Timestamp.valueOf("2026-01-02 03:04:05.123456789");
        Staff staff = new Staff().setStaffId(1).setFirstName("Mike").setActive(true)
                .setPicture(new byte[]{9, 8, 7}).setLastUpdate(updated);
        NonHeapEntities<Staff> staffBuffer = new NonHeapEntities<>(List.of(staff, new Staff().setStaffId(2).setActive(false)));
        NonHeapEntities<Language> languages = new NonHeapEntities<>(List.of(
                new Language().setLanguageId(1).setName(Lang.Mandarin), new Language().setLanguageId(2).setName(Lang.English),
                new Language().setLanguageId(3).setName(Lang.German), new Language().setLanguageId(4)));

        Staff read = staffBuffer.select(tabStaff).where(and().equal(tabStaff.colActive(), true)).findOne();
        assertEquals("Mike", read.getFirstName());
        assertArrayEquals(new byte[]{9, 8, 7}, read.getPicture());
        assertEquals(updated, read.getLastUpdate());
        assertNull(staffBuffer.get(1).getPicture());

        assertEquals(Lang.German, languages.select(tabLanguage.colName()).where(and().equal(tabLanguage.colLanguageId(), 3)).findOne());
        //an enum is ordered by its name, as the heap orders it
        assertEquals(List.of(Lang.English, Lang.German, Lang.Mandarin),
                languages.select(tabLanguage.colName()).where(and().notNull(tabLanguage.colName())).orderAscBy(tabLanguage.colName()).findMany());
        assertEquals(List.of(Lang.Mandarin),
                languages.select(tabLanguage.colName()).where(and().greater(tabLanguage.colName(), Lang.German)).findMany());
    }

    @Test
    void aTextKeepsItsCharactersAndItsLength() {
        //a text was written by its character count but as UTF-8 bytes, and in at most the column's size
        String polish = "Zażółć gęślą jaźń";
        String longTitle = "t".repeat(10_000);
        NonHeapEntities<Film> buffer = new NonHeapEntities<>(List.of(film(1, "PG", 90).setTitle(polish), film(2, "R", 91).setTitle(longTitle)));

        assertEquals(polish, buffer.get(0).getTitle());
        assertEquals(longTitle, buffer.get(1).getTitle());
        assertEquals(1, buffer.select(tabFilm).where(and().equal(tabFilm.colTitle(), polish)).findOne().getFilmId());
    }

    @Test
    void aPlateOfSomeColumnsHoldsTheirValues() {
        //the chosen columns were read from the slots of the first columns of the row
        NonHeapEntities<Film> buffer = new NonHeapEntities<>(films(5));

        Plates plates = buffer.select(tabFilm.colRating(), tabFilm.colLength()).orderDescBy(tabFilm.colLength()).findMany();

        assertEquals(5, plates.size());
        Plate first = plates.getFirst();
        assertEquals(65, first.getValue(tabFilm.colLength()));
        assertEquals("poor", first.getValue(tabFilm.colRating()));
    }

    @Test
    void anEmptyListOfEntitiesGivesAnEmptyBuffer() {
        NonHeapEntities<Film> buffer = new NonHeapEntities<>(new EntityList<>(new ArrayList<>(), Film.class));

        assertTrue(buffer.isEmpty());
        assertNull(buffer.select(tabFilm).findOne());
        buffer.add(film(1, "PG", 90));
        assertEquals(1, buffer.select(tabFilm).findMany().size());
        assertTrue(new NonHeapEntities<>(Film.class).isEmpty());
        //a plain empty list does not tell the class: it threw a NullPointerException
        assertThrows(DaobabException.class, () -> new NonHeapEntities<Film>(new ArrayList<>()));
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    @Test
    void anEntityOfAnotherClassIsRefused() {
        NonHeapEntities buffer = new NonHeapEntities<>(films(1));

        assertThrows(DaobabException.class, () -> buffer.add(new Language().setLanguageId(1)));
        assertEquals(1, buffer.size());
    }

    @Test
    void aRegisteredCodecIsUsed() {
        AtomicInteger encoded = new AtomicInteger();
        CodecRegistry codecs = new CodecRegistry().register(String.class, Codecs.variable(String.class,
                text -> {
                    encoded.incrementAndGet();
                    return text.getBytes(StandardCharsets.UTF_16);
                },
                bytes -> new String(bytes, StandardCharsets.UTF_16)));

        NonHeapEntities<Film> buffer = new NonHeapEntities<>(films(3), codecs);

        //the description and the rating of each film
        assertEquals(6, encoded.get());
        assertEquals("d2", buffer.get(1).getDescription());
        assertTrue(new CodecRegistry().codecFor(Object.class).isEmpty());
        assertTrue(new CodecRegistry().codecFor(Lang.class).isPresent());
    }

    @Test
    void aggregatesSeeEveryRowOfTheWhere() {
        //the functions of a query were ignored off the heap
        NonHeapEntities<Film> buffer = new NonHeapEntities<>(films(10));

        assertEquals(5L, buffer.select(count(tabFilm)).where(and().greater(tabFilm.colFilmId(), 5)).findOne());
        assertEquals(List.of(5L), buffer.select(count(tabFilm)).where(and().greater(tabFilm.colFilmId(), 5)).findMany());
        assertEquals(0L, buffer.select(count(tabFilm)).where(and().greater(tabFilm.colFilmId(), 100)).findOne());
    }

    @Test
    void queriesRunWhileRowsAreAddedAndRemoved() throws Exception {
        NonHeapEntities<Film> buffer = new NonHeapEntities<>(films(1_000));
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            AtomicBoolean writing = new AtomicBoolean(true);
            Future<?> writer = pool.submit(() -> {
                for (int i = 1_001; i <= 3_000; i++) {
                    buffer.add(film(i, "new", 60 + i));
                    if (i % 10 == 0) {
                        buffer.remove(buffer.size() - 1);
                    }
                }
                writing.set(false);
            });
            List<Future<Integer>> readers = new ArrayList<>();
            for (int r = 0; r < 3; r++) {
                int reader = r;
                readers.add(pool.submit(() -> {
                    int queries = 0;
                    while (writing.get() || queries < 20) {
                        for (Film film : buffer.select(tabFilm).where(and().greater(tabFilm.colLength(), 2_000)).findMany()) {
                            assertEquals(film.getFilmId() + 60, film.getLength());
                        }
                        //an index lookup of a row none of the changes touches
                        int id = 1 + (queries * 7 + reader) % 1_000;
                        assertEquals(id, buffer.select(tabFilm).where(and().equal(tabFilm.colFilmId(), id)).findOne().getFilmId());
                        queries++;
                    }
                    return queries;
                }));
            }
            writer.get();
            for (Future<Integer> reader : readers) {
                assertTrue(reader.get() >= 20);
            }
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1_000 + 2_000 - 200, buffer.size());
    }
}
