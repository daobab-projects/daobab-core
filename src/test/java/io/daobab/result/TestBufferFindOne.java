package io.daobab.result;

import io.daobab.query.base.QueryWhisperer;
import io.daobab.target.buffer.BufferQueryTarget;
import io.daobab.target.buffer.nonheap.NonHeapEntities;
import io.daobab.target.buffer.single.EntityList;
import io.daobab.test.dao.SakilaTables;
import io.daobab.test.dao.table.Film;
import org.junit.jupiter.api.Test;

import java.util.AbstractList;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * A {@code findOne} needs one row: without an order the scan stops at it, with one only the first row of the order
 * is kept - and the answer is the one the full query would give first.
 */
class TestBufferFindOne implements SakilaTables, QueryWhisperer {

    /** Films 1..10, lengths 10, 20, 30, 40, 50, 50, 40, 30, 20, 10. */
    private static List<Film> films() {
        List<Film> films = new ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            films.add(new Film().setFilmId(i).setLength(10 * Math.min(i, 11 - i)));
        }
        return films;
    }

    @Test
    void withoutAnOrderTheScanStopsAtTheRow() {
        List<Film> films = films();
        //reading past the third row fails: the second one matches, so nothing after it may be read
        List<Film> guarded = new AbstractList<>() {
            @Override
            public Film get(int index) {
                if (index > 2) {
                    throw new AssertionError("row " + index + " was read after the matching one");
                }
                return films.get(index);
            }

            @Override
            public int size() {
                return films.size();
            }
        };

        Film found = new EntityList<>(guarded, Film.class).select(tabFilm)
                .where(and().greater(tabFilm.colLength(), 15))
                .findOne();

        assertEquals(2, found.getFilmId());
    }

    @Test
    void theRowIsTheFirstOfTheFullResult() {
        for (BufferQueryTarget target : List.of(new EntityList<>(films(), Film.class), new NonHeapEntities<>(films()))) {
            String name = target.getClass().getSimpleName();

            assertEquals(3, target.select(tabFilm).where(and().greater(tabFilm.colLength(), 25)).findOne().getFilmId(), name);
            //an offset of two skips films 3 and 4
            assertEquals(5, target.select(tabFilm).where(and().greater(tabFilm.colLength(), 25)).limitBy(2, 5).findOne().getFilmId(), name);
            //the longest films are 5 and 6: the first of them in the buffer comes first
            assertEquals(5, target.select(tabFilm).orderDescBy(tabFilm.colLength()).findOne().getFilmId(), name);
            assertEquals(6, target.select(tabFilm).orderDescBy(tabFilm.colLength()).limitBy(1, 3).findOne().getFilmId(), name);
            assertEquals(10, target.select(tabFilm).orderAscBy(tabFilm.colLength()).orderDescBy(tabFilm.colFilmId()).findOne().getFilmId(), name);
        }
    }

    @Test
    void noMatchGivesNull() {
        //off the heap the empty result threw a NoSuchElementException
        assertNull(new NonHeapEntities<>(films()).select(tabFilm).where(and().greater(tabFilm.colLength(), 100)).findOne());
        assertNull(new EntityList<>(films(), Film.class).select(tabFilm).where(and().greater(tabFilm.colLength(), 100)).findOne());
    }

    @Test
    void aFieldFindOneTakesTheFirstValue() {
        EntityList<Film> buffer = new EntityList<>(films(), Film.class);

        assertEquals(30, buffer.select(tabFilm.colLength()).where(and().greater(tabFilm.colFilmId(), 7)).findOne());
        assertEquals(50, buffer.select(tabFilm.colLength()).orderDescBy(tabFilm.colLength()).findOne());
    }
}
