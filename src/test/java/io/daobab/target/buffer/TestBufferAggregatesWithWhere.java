package io.daobab.target.buffer;

import io.daobab.query.base.QueryWhisperer;
import io.daobab.statement.function.FunctionWhispererBuffer;
import io.daobab.target.buffer.single.EntityList;
import io.daobab.test.dao.SakilaTables;
import io.daobab.test.dao.table.Film;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The aggregates of a heap buffer query honour its WHERE, for a single value and for a list alike.
 */
class TestBufferAggregatesWithWhere implements SakilaTables, QueryWhisperer, FunctionWhispererBuffer {

    /** Ten films, the even ones without a title. */
    private static EntityList<Film> tenFilms() {
        List<Film> films = new ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            films.add(new Film().setFilmId(i).setTitle(i % 2 == 0 ? null : "title " + i));
        }
        return new EntityList<>(films, Film.class);
    }

    @Test
    void aCountOfASingleValueHonoursTheWhere() {
        //the single value was computed over the whole buffer: 10
        Long count = tenFilms().select(count(tabFilm)).where(and().greater(tabFilm.colFilmId(), 5)).findOne();

        assertEquals(5L, count);
    }

    @Test
    void aCountListOfAnEntityDoesNotThrow() {
        //a count of a whole entity has no column, and the function check threw a NullPointerException on it
        List<Long> counts = tenFilms().select(count(tabFilm)).where(and().greater(tabFilm.colFilmId(), 5)).findMany();

        assertEquals(List.of(5L), counts);
    }

    @Test
    void aCountOfAColumnCountsItsValues() {
        //films 6..10 match, and only 7 and 9 have a title; the single value used to be null (not of type Long)
        Object count = tenFilms().select(count(tabFilm.colTitle())).where(and().greater(tabFilm.colFilmId(), 5)).findOne();

        assertEquals(2L, count);
    }

    @Test
    void aCountOfNothingIsZero() {
        Long count = tenFilms().select(count(tabFilm)).where(and().greater(tabFilm.colFilmId(), 100)).findOne();

        assertEquals(0L, count);
    }
}
