package io.daobab.result;

import io.daobab.query.base.QueryWhisperer;
import io.daobab.target.buffer.nonheap.NonHeapEntities;
import io.daobab.target.buffer.single.Entities;
import io.daobab.target.buffer.single.EntityList;
import io.daobab.target.buffer.single.PlateBuffer;
import io.daobab.test.dao.SakilaTables;
import io.daobab.test.dao.table.Film;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * LIMIT / OFFSET and ORDER BY of the heap buffer query paths, which have to match the SQL semantics: the offset
 * skips exactly that many matching rows, the limit takes exactly that many, and an ORDER BY is applied before
 * the limit.
 * <p>
 * The filtering counted the rows one based, so {@code limitBy(3)} returned two rows and an offset skipped one row
 * too few; the read paths then threw the ordered and limited list away, so ORDER BY had no effect, and applied the
 * offset a second time when there was no order.
 */
class TestBufferQueryLimit implements SakilaTables, QueryWhisperer {

    /** Films 1..10, stored in the reverse order, so an ORDER BY has something to do. */
    private static EntityList<Film> tenFilmsReversed() {
        List<Film> list = new ArrayList<>();
        for (int i = 10; i >= 1; i--) {
            list.add(new Film().setFilmId(i).setLength(i));
        }
        return new EntityList<>(list, Film.class);
    }

    private static List<Integer> idsOf(List<Film> films) {
        return films.stream().map(Film::getFilmId).toList();
    }

    @Test
    void aLimitTakesExactlyThatManyRows() {
        Entities<Film> res = tenFilmsReversed().select(tabFilm).limitBy(3).findMany();

        assertEquals(List.of(10, 9, 8), idsOf(res));
    }

    @Test
    void anOffsetSkipsExactlyThatManyRows() {
        Entities<Film> res = tenFilmsReversed().select(tabFilm).limitBy(2, 3).findMany();

        assertEquals(List.of(8, 7, 6), idsOf(res));
    }

    @Test
    void anOrderIsAppliedBeforeTheLimit() {
        Entities<Film> res = tenFilmsReversed().select(tabFilm)
                .orderAscBy(tabFilm.colFilmId())
                .limitBy(2, 3)
                .findMany();

        assertEquals(List.of(3, 4, 5), idsOf(res));
    }

    @Test
    void anOrderWithoutALimitSortsAllTheRows() {
        Entities<Film> res = tenFilmsReversed().select(tabFilm)
                .orderAscBy(tabFilm.colFilmId())
                .findMany();

        assertEquals(List.of(1, 2, 3, 4, 5, 6, 7, 8, 9, 10), idsOf(res));
    }

    @Test
    void anOffsetPastTheEndMatchesNothing() {
        Entities<Film> res = tenFilmsReversed().select(tabFilm)
                .orderAscBy(tabFilm.colFilmId())
                .limitBy(20, 3)
                .findMany();

        assertTrue(res.isEmpty());
    }

    @Test
    void findFirstHonoursTheOrder() {
        Optional<Film> first = tenFilmsReversed().select(tabFilm)
                .orderAscBy(tabFilm.colFilmId())
                .findFirst();

        assertEquals(1, first.map(Film::getFilmId).orElse(null));
    }

    @Test
    void findFirstOfNoMatchIsEmpty() {
        Optional<Film> first = tenFilmsReversed().select(tabFilm)
                .whereEqual(tabFilm.colFilmId(), 99)
                .findFirst();

        assertTrue(first.isEmpty());
    }

    @Test
    void aPlateBufferAppliesTheLimitOnce() {
        PlateBuffer plates = new PlateBuffer(tenFilmsReversed());

        Entities<Film> res = plates.select(tabFilm).limitBy(2, 3).findMany();

        assertEquals(List.of(8, 7, 6), idsOf(res));
    }

    @Test
    void anOffHeapBufferWithoutAWhereReadsEverything() {
        //used to throw NullPointerException: no WHERE meant no row pointers, which the index lookup did not expect
        NonHeapEntities<Film> buf = new NonHeapEntities<>(tenFilmsReversed());

        assertEquals(10, buf.select(tabFilm).findMany().size());
    }

    @Test
    void anOffHeapBufferAppliesTheOffsetAndTheLimitExactly() {
        //counted one based, the offset skipped a row too few and one row too many came back
        NonHeapEntities<Film> buf = new NonHeapEntities<>(tenFilmsReversed());

        assertEquals(List.of(10, 9, 8), idsOf(buf.select(tabFilm).limitBy(3).findMany()));
        assertEquals(List.of(8, 7, 6), idsOf(buf.select(tabFilm).limitBy(2, 3).findMany()));
    }
}
