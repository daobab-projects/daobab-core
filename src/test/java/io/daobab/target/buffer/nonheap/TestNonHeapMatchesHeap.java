package io.daobab.target.buffer.nonheap;

import io.daobab.model.Column;
import io.daobab.model.Field;
import io.daobab.query.base.QueryWhisperer;
import io.daobab.statement.where.WhereAnd;
import io.daobab.statement.where.WhereNot;
import io.daobab.statement.where.WhereOr;
import io.daobab.statement.where.base.Where;
import io.daobab.target.buffer.BufferQueryTarget;
import io.daobab.target.buffer.query.BufferQueryEntity;
import io.daobab.target.buffer.single.EntityList;
import io.daobab.target.buffer.single.PlateBuffer;
import io.daobab.test.dao.SakilaTables;
import io.daobab.test.dao.table.Film;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Random WHERE clauses - every operator, nested AND, OR and NOT clauses, nulls, values the rows do not hold, numbers of
 * other types than the column's - with and without an ORDER BY and a LIMIT: the off-heap buffer, whose indexes answer
 * most of them, returns the very rows the heap returns, in the same order; and so after rows are removed and added.
 */
@SuppressWarnings({"rawtypes", "unchecked"})
class TestNonHeapMatchesHeap implements SakilaTables, QueryWhisperer {

    private static final String[] TITLES = {"alpha", "Alpha", "ALPHA", "beta", "Beta", "gamma", "zażółć", "omega"};
    private static final String[] RATES = {"0.99", "1.5", "1.50", "2", "2.99"};
    private static final String[] RATINGS = {"G", "PG", "R"};
    private static final String[] PATTERNS = {"%a%", "a%", "%A", "%ż%", "b_ta"};

    private static Film film(Random random, int id) {
        Film film = new Film().setFilmId(id);
        if (random.nextInt(10) > 0) {
            film = film.setTitle(TITLES[random.nextInt(TITLES.length)]);
        }
        if (random.nextInt(10) > 0) {
            film = film.setLength(random.nextInt(50));
        }
        if (random.nextInt(10) > 0) {
            film = film.setRentalRate(new BigDecimal(RATES[random.nextInt(RATES.length)]));
        }
        if (random.nextInt(10) > 0) {
            film = film.setReleaseYear(LocalDateTime.of(2020, 1, 1 + random.nextInt(28), 12, 0));
        }
        if (random.nextInt(10) > 0) {
            film = film.setRating(RATINGS[random.nextInt(RATINGS.length)]);
        }
        return film;
    }

    private Column[] columns() {
        return new Column[]{tabFilm.colFilmId(), tabFilm.colTitle(), tabFilm.colLength(), tabFilm.colRentalRate(),
                tabFilm.colReleaseYear(), tabFilm.colRating()};
    }

    /**
     * A value for a condition on the column: mostly one the rows hold, sometimes another one or another type's.
     */
    private Object value(Random random, int column) {
        return switch (column) {
            case 0 -> random.nextInt(10) == 0 ? (Object) (long) random.nextInt(2_100) : random.nextInt(2_100);
            case 1 -> random.nextInt(8) == 0 ? "delta" : TITLES[random.nextInt(TITLES.length)];
            case 2 -> random.nextInt(8) == 0 ? (Object) new BigDecimal(random.nextInt(50) + ".0") : random.nextInt(55);
            case 3 -> random.nextInt(8) == 0 ? (Object) 2 : new BigDecimal(RATES[random.nextInt(RATES.length)]);
            case 4 -> LocalDateTime.of(2020, 1, 1 + random.nextInt(28), 12, random.nextInt(4) == 0 ? 30 : 0);
            default -> random.nextInt(8) == 0 ? "pg" : RATINGS[random.nextInt(RATINGS.length)];
        };
    }

    private Where condition(Random random, Where where) {
        int c = random.nextInt(6);
        Field column = columns()[c];
        int operator = random.nextInt(c == 1 || c == 5 ? 12 : 11);
        return switch (operator) {
            case 0, 1 -> where.equal(column, value(random, c));
            case 2 -> where.notEqual(column, value(random, c));
            case 3 -> where.greater(column, value(random, c));
            case 4 -> where.greaterOrEqual(column, value(random, c));
            case 5 -> where.less(column, value(random, c));
            case 6 -> where.lessOrEqual(column, value(random, c));
            case 7 -> where.inFields(column, values(random, c));
            case 8 -> where.notInFields(column, values(random, c));
            case 9 -> where.isNull(column);
            case 10 -> where.notNull(column);
            default -> random.nextBoolean()
                    ? where.like(column, PATTERNS[random.nextInt(PATTERNS.length)])
                    : where.notLike(column, PATTERNS[random.nextInt(PATTERNS.length)]);
        };
    }

    private List<Object> values(Random random, int column) {
        List<Object> values = new ArrayList<>();
        int count = 1 + random.nextInt(4);
        for (int i = 0; i < count; i++) {
            values.add(value(random, column));
        }
        return values;
    }

    private Where clause(Random random, int depth) {
        int kind = random.nextInt(3);
        Where where = kind == 0 ? and() : kind == 1 ? or() : not();
        int conditions = 1 + random.nextInt(3);
        for (int i = 0; i < conditions; i++) {
            if (depth < 2 && random.nextInt(4) == 0) {
                Where inner = clause(random, depth + 1);
                if (where instanceof WhereAnd whereAnd) {
                    whereAnd.and(inner);
                } else if (where instanceof WhereOr whereOr) {
                    whereOr.or(inner);
                } else {
                    ((WhereNot) where).or(inner);
                }
            } else {
                where = condition(random, where);
            }
        }
        return where;
    }

    /**
     * The query of the case: built anew for each buffer (a WHERE belongs to one query).
     */
    private BufferQueryEntity<Film> query(BufferQueryTarget target, long seed) {
        Random random = new Random(seed);
        BufferQueryEntity<Film> query = target.select(tabFilm).where(clause(random, 0));
        return switch (random.nextInt(4)) {
            case 0 -> query.orderAscBy(tabFilm.colTitle());
            case 1 -> query.orderDescBy(tabFilm.colLength()).limitBy(7);
            case 2 -> query.limitBy(5);
            default -> query;
        };
    }

    private static List<Integer> ids(List<Film> films) {
        return films.stream().map(Film::getFilmId).toList();
    }

    private void assertSameRows(List<Film> heapFilms, NonHeapEntities<Film> offHeap, int cases, long firstSeed) {
        EntityList<Film> heap = new EntityList<>(heapFilms, Film.class);
        PlateBuffer plates = new PlateBuffer(heap);
        for (long next = firstSeed; next < firstSeed + cases; next++) {
            long seed = next;
            List<Integer> expected = ids(query(heap, seed).findMany());
            String where = query(heap, seed).getWhereWrapper().toString();
            assertEquals(expected, ids(query(offHeap, seed).findMany()), "case " + seed + ": " + where);
            //again, now from the indexes the first run built
            assertEquals(expected, ids(query(offHeap, seed).findMany()), "case " + seed + " again: " + where);
            Function<BufferQueryTarget, Integer> first = target -> {
                Film film = query(target, seed).findOne();
                return film == null ? null : film.getFilmId();
            };
            assertEquals(first.apply(heap), first.apply(offHeap), "findOne of case " + seed + ": " + where);
            assertEquals(expected.size(), query(plates, seed).findMany().size(), "plates of case " + seed + ": " + where);
        }
    }

    @Test
    void randomQueriesFindTheRowsTheHeapFinds() {
        Random random = new Random(7);
        List<Film> films = new ArrayList<>();
        for (int id = 1; id <= 2_000; id++) {
            films.add(film(random, id));
        }
        NonHeapEntities<Film> offHeap = new NonHeapEntities<>(films);

        assertSameRows(films, offHeap, 400, 1_000);

        //the indexes have to follow a change of the rows
        for (int i = 0; i < 300; i++) {
            int position = random.nextInt(films.size());
            films.remove(position);
            offHeap.remove(position);
        }
        for (int id = 2_001; id <= 2_100; id++) {
            Film film = film(random, id);
            films.add(film);
            offHeap.add(film);
        }

        assertSameRows(films, offHeap, 400, 5_000);
    }
}
