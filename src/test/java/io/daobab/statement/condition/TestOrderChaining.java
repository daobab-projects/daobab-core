package io.daobab.statement.condition;

import io.daobab.target.buffer.single.EntityList;
import io.daobab.target.database.MockDataBase;
import io.daobab.test.dao.SakilaTables;
import io.daobab.test.dao.table.Film;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The order calls of a query chain: orderDescBy(a).orderAscBy(b) orders by a, then by b. Each call replaced the
 * order of the calls before, so the query was ordered by its last column only.
 */
class TestOrderChaining implements SakilaTables {

    private final MockDataBase db = new MockDataBase();

    private static EntityList<Film> films() {
        //lengths 90, 120, 90, 120: the title orders the films of the same length
        return new EntityList<>(new ArrayList<>(List.of(
                new Film().setFilmId(1).setTitle("D").setLength(90),
                new Film().setFilmId(2).setTitle("C").setLength(120),
                new Film().setFilmId(3).setTitle("B").setLength(90),
                new Film().setFilmId(4).setTitle("A").setLength(120))), Film.class);
    }

    @Test
    void theOrderOfADatabaseQueryHasEveryColumn() {
        String sql = db.select(tabFilm.colTitle())
                .orderDescBy(tabFilm.colLength())
                .orderAscBy(tabFilm.colTitle())
                .toSqlQuery().replaceAll("\\s+", " ").trim();

        assertTrue(sql.toLowerCase().matches(".*order by ihs1\\.length desc ?, ?ihs1\\.title asc.*"), sql);
    }

    @Test
    void aBufferIsOrderedByEveryColumn() {
        List<Integer> ids = films().select(tabFilm.colFilmId())
                .orderDescBy(tabFilm.colLength())
                .orderAscBy(tabFilm.colTitle())
                .findMany();

        assertEquals(List.of(4, 2, 3, 1), ids);
    }

    @Test
    void anOrderGivenIsNotChanged() {
        Order byLength = new Order().desc(tabFilm.colLength());

        List<Integer> ids = films().select(tabFilm.colFilmId()).orderBy(byLength).orderAscBy(tabFilm.colTitle()).findMany();
        List<Integer> byLengthOnly = films().select(tabFilm.colFilmId()).orderBy(byLength).findMany();

        assertEquals(List.of(4, 2, 3, 1), ids);
        assertEquals(1, byLength.toOrderFieldList().size());
        //the films of the same length in the order of the list
        assertEquals(List.of(2, 4, 1, 3), byLengthOnly);
    }

    @Test
    void thenJoinsTwoOrders() {
        Order first = new Order().desc(tabFilm.colLength());
        Order second = new Order().asc(tabFilm.colTitle()).asc("ALIAS");

        Order both = first.then(second);

        assertEquals(4, both.getCounter());
        assertEquals("ALIAS", both.getObjectForPointer(3));
        assertEquals(2, first.getCounter());
    }
}
