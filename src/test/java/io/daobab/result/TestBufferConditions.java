package io.daobab.result;

import io.daobab.query.base.QueryWhisperer;
import io.daobab.statement.where.WhereAnd;
import io.daobab.statement.where.base.Where;
import io.daobab.target.buffer.nonheap.NonHeapEntities;
import io.daobab.target.buffer.single.Entities;
import io.daobab.target.buffer.single.EntityList;
import io.daobab.target.buffer.single.PlateBuffer;
import io.daobab.target.buffer.BufferQueryTarget;
import io.daobab.test.dao.SakilaTables;
import io.daobab.test.dao.table.Film;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The WHERE conditions of the in-memory buffers - the heap entities, the plates and the off-heap rows answer them
 * through three different predicate builders, so each case runs on all three.
 */
class TestBufferConditions implements SakilaTables, QueryWhisperer {

    /**
     * Six films; the sixth has no title, no release year and no rental rate.
     */
    private static List<Film> films() {
        String[] titles = {"apple", "Banana", "cherry", "Date", "egg"};
        String[] rates = {"1.50", "2", "2.5", "3", "4"};
        List<Film> films = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            films.add(new Film()
                    .setFilmId(i)
                    .setTitle(titles[i - 1])
                    .setReleaseYear(LocalDateTime.of(2020, 1, i, 12, 0))
                    .setLastUpdate(Timestamp.valueOf("2020-01-0" + i + " 10:00:00"))
                    .setRentalRate(new BigDecimal(rates[i - 1])));
        }
        films.add(new Film().setFilmId(6));
        return films;
    }

    /**
     * The ids the condition selects on the heap (with and without its indexes), from plates and off the heap - which
     * must all be the same.
     */
    private Set<Integer> idsEverywhere(Function<WhereAnd, Where<?>> condition) {
        Set<Integer> heap = ids(new EntityList<>(films(), Film.class), condition);
        Set<Integer> indexedHeap = ids(new EntityList<>(films(), Film.class).calculateIndexes(), condition);
        Set<Integer> plates = ids(new PlateBuffer(new EntityList<>(films(), Film.class)), condition);
        Set<Integer> offHeap = ids(new NonHeapEntities<>(films()), condition);
        assertEquals(heap, indexedHeap, "indexed heap");
        assertEquals(heap, plates, "plates");
        assertEquals(heap, offHeap, "off heap");
        return heap;
    }

    private Set<Integer> ids(BufferQueryTarget target, Function<WhereAnd, Where<?>> condition) {
        Entities<Film> found = target.select(tabFilm).where(condition.apply(and())).findMany();
        return found.stream().map(Film::getFilmId).collect(Collectors.toCollection(TreeSet::new));
    }

    @Test
    void aTextIsComparedLikeTheOrderComparesIt() {
        //only numbers and dates were compared: a text condition matched nothing on the heap and the plates.
        //Texts compare case-insensitively, as the in-memory ORDER BY does; a null title never matches
        assertEquals(Set.of(2, 3, 4, 5), idsEverywhere(w -> w.greater(tabFilm.colTitle(), "b")));
        assertEquals(Set.of(1, 2), idsEverywhere(w -> w.less(tabFilm.colTitle(), "c")));
        assertEquals(Set.of(3, 4, 5), idsEverywhere(w -> w.greaterOrEqual(tabFilm.colTitle(), "CHERRY")));
    }

    @Test
    void aDateTimeIsCompared() {
        LocalDateTime third = LocalDateTime.of(2020, 1, 3, 12, 0);

        assertEquals(Set.of(4, 5), idsEverywhere(w -> w.greater(tabFilm.colReleaseYear(), third)));
        assertEquals(Set.of(1, 2, 3), idsEverywhere(w -> w.lessOrEqual(tabFilm.colReleaseYear(), third)));
    }

    @Test
    void aTimestampIsComparedAsItIs() {
        //the heap and the plates shifted the row's timestamp (not the condition's) by the default time zone's offset,
        //so a row did not equal its own value and a range was off by the offset
        Timestamp third = Timestamp.valueOf("2020-01-03 10:00:00");

        assertEquals(Set.of(3), idsEverywhere(w -> w.equal(tabFilm.colLastUpdate(), third)));
        assertEquals(Set.of(1, 2, 4, 5), idsEverywhere(w -> w.notEqual(tabFilm.colLastUpdate(), third)));
        assertEquals(Set.of(4, 5), idsEverywhere(w -> w.greater(tabFilm.colLastUpdate(), third)));
        assertEquals(Set.of(1, 2, 3), idsEverywhere(w -> w.lessOrEqual(tabFilm.colLastUpdate(), third)));
    }

    @Test
    void aNumberEqualsByValue() {
        assertEquals(Set.of(1), idsEverywhere(w -> w.equal(tabFilm.colRentalRate(), new BigDecimal("1.5"))));
        assertEquals(Set.of(3), idsEverywhere(w -> w.equal(tabFilm.colRentalRate(), new BigDecimal("2.50"))));
        assertEquals(Set.of(2, 3), idsEverywhere(w -> w.inFields(tabFilm.colRentalRate(), List.of(new BigDecimal("2.0"), new BigDecimal("2.5")))));
    }

    @Test
    void aNullValueDoesNotMatchAndDoesNotThrow() {
        //the off-heap predicates threw a NullPointerException on the sixth film's null title
        assertEquals(Set.of(5), idsEverywhere(w -> w.equal(tabFilm.colTitle(), "egg")));
        assertEquals(Set.of(1, 2, 3, 4), idsEverywhere(w -> w.notEqual(tabFilm.colTitle(), "egg")));
        assertEquals(Set.of(1), idsEverywhere(w -> w.inFields(tabFilm.colTitle(), List.of("apple"))));
        assertEquals(Set.of(2, 3, 4, 5), idsEverywhere(w -> w.notInFields(tabFilm.colTitle(), List.of("apple"))));
    }

    @Test
    void notInExcludesEveryValueOfTheList() {
        //off the heap a row passed when it differed from any one of the values, so this matched every row
        assertEquals(Set.of(3, 4, 5, 6), idsEverywhere(w -> w.notInFields(tabFilm.colFilmId(), List.of(1, 2))));
    }

    @Test
    void inComparesNumbersByValue() {
        List<Object> longIds = List.of(1L, 3L);
        List<Object> rates = List.of(new BigDecimal("1.5"), 4.0d);

        //an Integer column did not match Longs (off the heap it threw a ClassCastException), and 1.50 did not
        //match 1.5
        assertEquals(Set.of(1, 3), idsEverywhere(w -> w.inFields(tabFilm.colFilmId(), longIds)));
        assertEquals(Set.of(1, 5), idsEverywhere(w -> w.inFields(tabFilm.colRentalRate(), rates)));
    }

    @Test
    void aConditionTheIndexDoesNotAnswerIsStillApplied() {
        //off the heap the index answered a LIKE with no row and the condition was skipped all the same: nothing
        //matched
        assertEquals(Set.of(3), idsEverywhere(w -> w.like(tabFilm.colTitle(), "ch%")));
        assertEquals(Set.of(3), idsEverywhere(w -> w.greater(tabFilm.colFilmId(), 1)
                .like(tabFilm.colTitle(), "%rr%")
                .less(tabFilm.colFilmId(), 4)));
        assertEquals(Set.of(1, 3), idsEverywhere(w -> or().equal(tabFilm.colTitle(), "apple").like(tabFilm.colTitle(), "ch%")));
    }

    @Test
    void aValueTheIndexDoesNotHoldSelectsTheRowsAroundIt() {
        //off the heap an EQ or a range on a value no row holds threw a NullPointerException
        assertEquals(Set.of(), idsEverywhere(w -> w.equal(tabFilm.colFilmId(), 99)));
        assertEquals(Set.of(4, 5, 6), idsEverywhere(w -> w.greater(tabFilm.colFilmId(), 3)));
        assertEquals(Set.of(), idsEverywhere(w -> w.greater(tabFilm.colFilmId(), 99)));
        assertEquals(Set.of(1, 2), idsEverywhere(w -> w.less(tabFilm.colRentalRate(), new BigDecimal("2.25"))));
        assertEquals(Set.of(1, 2, 3, 4, 5), idsEverywhere(w -> w.lessOrEqual(tabFilm.colRentalRate(), new BigDecimal("40"))));
    }

    @Test
    void notNegatesEachOfItsConditions() {
        //NOT a AND NOT b. The heap and the plates read a NOT clause as an AND, so these found the opposite rows
        assertEquals(Set.of(1, 2, 3), idsEverywhere(w -> not().greater(tabFilm.colFilmId(), 3)));
        assertEquals(Set.of(3, 4, 5, 6), idsEverywhere(w -> not().equal(tabFilm.colFilmId(), 1).equal(tabFilm.colFilmId(), 2)));
        assertEquals(Set.of(3, 4, 5, 6), idsEverywhere(w -> not().inFields(tabFilm.colFilmId(), List.of(1, 2))));
        assertEquals(Set.of(1, 2), idsEverywhere(w -> not().notInFields(tabFilm.colFilmId(), List.of(1, 2))));
        assertEquals(Set.of(4), idsEverywhere(w -> not().notEqual(tabFilm.colFilmId(), 4)));
        assertEquals(Set.of(1, 2, 3, 4, 5), idsEverywhere(w -> not().isNull(tabFilm.colTitle())));
        assertEquals(Set.of(6), idsEverywhere(w -> not().notNull(tabFilm.colTitle())));
    }

    @Test
    void aNullMatchesNoNegatedCondition() {
        //as in SQL, NOT (title = 'egg') is unknown for a null title: the sixth film matches it no more than <>
        assertEquals(Set.of(1, 2, 3, 4), idsEverywhere(w -> not().equal(tabFilm.colTitle(), "egg")));
        assertEquals(Set.of(1, 2, 3, 4, 5), idsEverywhere(w -> not().less(tabFilm.colReleaseYear(), LocalDateTime.of(2020, 1, 1, 0, 0))));
    }

    @Test
    void notLikeMatchesTheOtherTexts() {
        //the heap and the plates answered a NOT LIKE with no row at all; a null title matches neither
        assertEquals(Set.of(3, 5), idsEverywhere(w -> w.notLike(tabFilm.colTitle(), "%a%")));
        assertEquals(Set.of(3, 5), idsEverywhere(w -> not().like(tabFilm.colTitle(), "%a%")));
        assertEquals(Set.of(1, 2, 4), idsEverywhere(w -> not().notLike(tabFilm.colTitle(), "%a%")));
    }

    @Test
    void aNotClauseNests() {
        //a NOT inside an AND
        assertEquals(Set.of(2, 5, 6), idsEverywhere(w -> w.greater(tabFilm.colFilmId(), 1)
                .and(not().equal(tabFilm.colFilmId(), 3).equal(tabFilm.colFilmId(), 4))));
        //an OR and an AND inside a NOT, each negated as a whole: NOT (a OR b), NOT (a AND b)
        assertEquals(Set.of(3, 4, 5, 6), idsEverywhere(w -> not().or(or().equal(tabFilm.colFilmId(), 1).equal(tabFilm.colFilmId(), 2))));
        assertEquals(Set.of(1, 5, 6), idsEverywhere(w -> not().or(and().greater(tabFilm.colFilmId(), 1).less(tabFilm.colFilmId(), 5))));
        //and a NOT inside a NOT: NOT (id <> 1 AND id <> 2) AND id <> 2
        assertEquals(Set.of(1), idsEverywhere(w -> not().or(not().equal(tabFilm.colFilmId(), 1).equal(tabFilm.colFilmId(), 2))
                .equal(tabFilm.colFilmId(), 2)));
    }

    @Test
    void aLongInListIsAnsweredByLookup() {
        List<Object> ids = new ArrayList<>();
        for (int i = 3; i < 50_000; i++) {
            ids.add(i);
        }

        assertEquals(Set.of(3, 4, 5, 6), idsEverywhere(w -> w.inFields(tabFilm.colFilmId(), ids)));
    }
}
