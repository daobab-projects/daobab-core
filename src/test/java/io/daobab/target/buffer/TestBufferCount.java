package io.daobab.target.buffer;

import io.daobab.model.Plate;
import io.daobab.statement.function.FunctionWhispererBuffer;
import io.daobab.statement.function.dictionary.DictFunctionBuffer;
import io.daobab.statement.function.type.ColumnFunction;
import io.daobab.target.buffer.nonheap.NonHeapEntities;
import io.daobab.target.buffer.single.EntityList;
import io.daobab.test.dao.SakilaTables;
import io.daobab.test.dao.table.Film;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A count of the heap and the off-heap buffers: the rows of its WHERE are counted, without being turned into plates
 * (and, off the heap, into entities) first.
 */
class TestBufferCount implements SakilaTables, FunctionWhispererBuffer {

    /** Films 1..10, the even ones without a title. */
    private static List<Film> tenFilms() {
        List<Film> films = new ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            films.add(new Film().setFilmId(i).setTitle(i % 2 == 0 ? null : "title " + i).setLength(100 + i));
        }
        return films;
    }

    @Test
    void theHeapBufferCounts() {
        EntityList<Film> films = new EntityList<>(tenFilms(), Film.class);

        assertEquals(10L, films.select(count(tabFilm)).findOne());
        assertEquals(4L, films.select(count(tabFilm)).whereGreater(tabFilm.colFilmId(), 6).findOne());
        //a column counts its values: 7 and 9
        assertEquals(2L, (Object) films.select(count(tabFilm.colTitle())).whereGreater(tabFilm.colFilmId(), 6).findOne());
        assertEquals(List.of(0L), films.select(count(tabFilm)).whereGreater(tabFilm.colFilmId(), 60).findMany());
    }

    @Test
    void theOffHeapBufferCounts() {
        NonHeapEntities<Film> films = new NonHeapEntities<>(tenFilms());

        assertEquals(10L, films.select(count(tabFilm)).findOne());
        assertEquals(4L, films.select(count(tabFilm)).whereGreater(tabFilm.colFilmId(), 6).findOne());
        assertEquals(2L, (Object) films.select(count(tabFilm.colTitle())).whereGreater(tabFilm.colFilmId(), 6).findOne());
        //an index answers the WHERE
        assertEquals(1L, films.select(count(tabFilm)).whereEqual(tabFilm.colLength(), 105).findOne());
        assertEquals(List.of(0L), films.select(count(tabFilm)).whereGreater(tabFilm.colFilmId(), 60).findMany());
    }

    @Test
    void anOffsetSkipsTheRowOfACount() {
        //as in SQL: the count is one row, the LIMIT cuts it - the heap buffer counted the rows the LIMIT left (1),
        //the off-heap one ignored the offset (10)
        EntityList<Film> heap = new EntityList<>(tenFilms(), Film.class);
        NonHeapEntities<Film> offHeap = new NonHeapEntities<>(tenFilms());

        for (var target : List.of(heap, offHeap)) {
            assertNull(target.select(count(tabFilm)).limitBy(1, 1).findOne());
            assertEquals(List.of(), target.select(count(tabFilm)).limitBy(1, 1).findMany());
            assertEquals(10L, target.select(count(tabFilm)).limitBy(0, 1).findOne());
            assertEquals(10L, target.select(count(tabFilm)).limitBy(1).findOne());
        }
    }

    @Test
    void aggregatesOfEveryRowOfTheWhere() {
        //two counts at once: no shortcut, the functions of the plates
        EntityList<Film> heap = new EntityList<>(tenFilms(), Film.class);
        NonHeapEntities<Film> offHeap = new NonHeapEntities<>(tenFilms());
        ColumnFunction<Film, Integer, ?, Object> rows = count(tabFilm.colFilmId());
        ColumnFunction<Film, String, ?, Object> titles = count(tabFilm.colTitle());

        for (var target : List.of(heap, offHeap)) {
            List<Plate> plates = target.select(rows, titles).limitBy(5).findMany();
            assertEquals(1, plates.size());
            assertEquals(10L, (Object) plates.getFirst().getFunctionValue(rows));
            assertEquals(5L, (Object) plates.getFirst().getFunctionValue(titles));
            assertTrue(target.select(rows, titles).limitBy(1, 5).findMany().isEmpty());
        }
    }

    @Test
    void theLimitCutsTheRowsOfAFunctionOfEachRow() {
        //upper(title) of each row: the off-heap buffer did not apply a LIMIT without an ORDER BY
        ColumnFunction<Film, String, ?, String> upper = new ColumnFunction<>(tabFilm.colTitle(), DictFunctionBuffer.UPPER);
        EntityList<Film> heap = new EntityList<>(tenFilms(), Film.class);
        NonHeapEntities<Film> offHeap = new NonHeapEntities<>(tenFilms());

        for (var target : List.of(heap, offHeap)) {
            assertEquals(List.of("TITLE 3", "TITLE 5"),
                    target.select(upper).whereNotNull(tabFilm.colTitle()).limitBy(1, 2).findMany());
        }
    }
}
