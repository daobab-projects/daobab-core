package io.daobab.result;

import io.daobab.query.base.QueryWhisperer;
import io.daobab.target.buffer.BufferQueryTarget;
import io.daobab.target.buffer.nonheap.NonHeapEntities;
import io.daobab.target.buffer.single.Entities;
import io.daobab.target.buffer.single.EntityList;
import io.daobab.test.dao.SakilaTables;
import io.daobab.test.dao.table.Film;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The buffer indexes stay right after the buffer changes, take a decimal bound, and the off-heap buffer applies the
 * ORDER BY (and the LIMIT after it).
 */
class TestBufferIndexMaintenance implements SakilaTables, QueryWhisperer {

    private static final BigDecimal[] RATES = {new BigDecimal("0.99"), new BigDecimal("2.99"), new BigDecimal("4.99")};

    private static Film film(int id) {
        return new Film()
                .setFilmId(id)
                .setDescription("d" + id)
                .setRating(id % 2 == 0 ? "good" : "poor")
                .setLength(100 - id)
                .setRentalRate(RATES[id % 3]);
    }

    private static List<Film> tenFilms() {
        List<Film> list = new ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            list.add(film(i));
        }
        return list;
    }

    private static TreeSet<Integer> idsOf(List<Film> films) {
        return films.stream().map(Film::getFilmId).collect(Collectors.toCollection(TreeSet::new));
    }

    /** Answered from the film id index: only a condition with a numeric value may use an index. */
    private TreeSet<Integer> aboveThree(BufferQueryTarget target) {
        return idsOf(target.select(tabFilm).where(and().greater(tabFilm.colFilmId(), 3)).findMany());
    }

    /** No index answers it: a condition with a text value is checked row by row. */
    private TreeSet<Integer> good(BufferQueryTarget target) {
        return idsOf(target.select(tabFilm).where(and().equal(tabFilm.colRating(), "good")).findMany());
    }

    @Test
    void anIndexedHeapBufferAnswersAQueryNoIndexCanServe() {
        EntityList<Film> list = new EntityList<>(tenFilms(), Film.class);
        list.calculateIndexes();

        //it used to find nothing: the empty "no index used" result was taken for "nothing matches"
        assertEquals(new TreeSet<>(List.of(2, 4, 6, 8, 10)), good(list));
    }

    @Test
    void aHeapIndexFollowsAnAddAndARemove() {
        EntityList<Film> list = new EntityList<>(tenFilms(), Film.class);
        list.calculateIndexes();

        list.remove(4); //film 5
        list.add(film(12));
        assertEquals(new TreeSet<>(List.of(4, 6, 7, 8, 9, 10, 12)), aboveThree(list));
        assertEquals(new TreeSet<>(List.of(2, 4, 6, 8, 10, 12)), good(list));

        //removeAll used to call retainAll: it kept exactly the films it was asked to remove
        list.removeAll(List.of(list.get(3))); //film 4
        assertEquals(new TreeSet<>(List.of(1, 2, 3, 6, 7, 8, 9, 10, 12)), idsOf(list));
        assertEquals(new TreeSet<>(List.of(6, 7, 8, 9, 10, 12)), aboveThree(list));
    }

    @Test
    void aNonHeapIndexFollowsARemoveAndAnAdd() {
        NonHeapEntities<Film> buffer = new NonHeapEntities<>(tenFilms());

        buffer.remove(4); //film 5: every position after it moves down by one
        assertEquals(new TreeSet<>(List.of(4, 6, 7, 8, 9, 10)), aboveThree(buffer));

        buffer.add(film(12));
        assertEquals(new TreeSet<>(List.of(4, 6, 7, 8, 9, 10, 12)), aboveThree(buffer));
        assertEquals(new TreeSet<>(List.of(2, 4, 6, 8, 10, 12)), good(buffer));
    }

    @Test
    void aDecimalBoundOutsideTheIndexedRangeFindsNothing() {
        EntityList<Film> list = new EntityList<>(tenFilms(), Film.class);
        list.calculateIndexes();

        //the guard compared longValue(): 4.995 and 4.99 both gave 4, so subMap(4.995, 4.99) threw
        assertEquals(new TreeSet<>(), idsOf(list.select(tabFilm).where(and().greater(tabFilm.colRentalRate(), new BigDecimal("4.995"))).findMany()));
        assertEquals(new TreeSet<>(), idsOf(list.select(tabFilm).where(and().less(tabFilm.colRentalRate(), new BigDecimal("0.985"))).findMany()));
        assertEquals(new TreeSet<>(List.of(2, 5, 8)), idsOf(list.select(tabFilm).where(and().greater(tabFilm.colRentalRate(), new BigDecimal("4.5"))).findMany()));
    }

    @Test
    void aNonHeapBufferOrdersAndThenLimits() {
        NonHeapEntities<Film> buffer = new NonHeapEntities<>(tenFilms());

        //the length falls as the id grows, so the ascending length is the descending id
        Entities<Film> ordered = buffer.select(tabFilm).orderAscBy(tabFilm.colLength()).findMany();
        assertEquals(List.of(10, 9, 8, 7, 6, 5, 4, 3, 2, 1), ordered.stream().map(Film::getFilmId).toList());

        Entities<Film> page = buffer.select(tabFilm)
                .where(and().equal(tabFilm.colRating(), "good"))
                .orderDescBy(tabFilm.colFilmId())
                .limitBy(1, 2)
                .findMany();
        assertEquals(List.of(8, 6), page.stream().map(Film::getFilmId).toList());
    }
}
