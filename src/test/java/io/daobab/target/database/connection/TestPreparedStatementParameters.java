package io.daobab.target.database.connection;

import io.daobab.error.DaobabException;
import io.daobab.query.base.QuerySpecialParameters;
import io.daobab.target.database.MockDataBase;
import io.daobab.target.database.query.DataBaseQueryDelete;
import io.daobab.target.database.query.DataBaseQueryEntity;
import io.daobab.target.database.query.DataBaseQueryField;
import io.daobab.target.database.query.DataBaseQueryUpdate;
import io.daobab.target.database.query.frozen.DaoParam;
import io.daobab.target.database.query.frozen.FrozenDataBaseQueryEntity;
import io.daobab.test.dao.Lang;
import io.daobab.test.dao.SakilaTables;
import io.daobab.test.dao.table.Film;
import io.daobab.test.dao.table.Language;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Checks that the values are rendered as '?' placeholders
 * and collected as PreparedStatement parameters in the placeholders order.
 */
class TestPreparedStatementParameters implements SakilaTables {

    private final MockDataBase db = new MockDataBase();

    private long countPlaceholders(CharSequence sql) {
        return sql.chars().filter(c -> c == '?').count();
    }

    @Test
    void selectWhereScalar() {
        DataBaseQueryEntity<Film> query = db.select(tabFilm)
                .whereAnd(and -> and
                        .equal(tabFilm.colTitle(), "MATRIX")
                        .greater(tabFilm.colLength(), 120));

        String sql = query.toSqlQuery();
        List<Object> parameters = db.toBoundSqlQuery(query).parameters();

        assertEquals(2, countPlaceholders(sql));
        assertEquals(Arrays.asList("MATRIX", 120), parameters);
    }

    @Test
    void selectWhereInCollection() {
        DataBaseQueryEntity<Film> query = db.select(tabFilm)
                .whereIn(tabFilm.colLength(), 90, 120, 150);

        String sql = query.toSqlQuery();
        List<Object> parameters = db.toBoundSqlQuery(query).parameters();

        assertEquals(3, countPlaceholders(sql));
        assertEquals(Arrays.asList(90, 120, 150), parameters);
    }

    @Test
    void regenerationDoesNotDuplicateParameters() {
        DataBaseQueryEntity<Film> query = db.select(tabFilm)
                .whereEqual(tabFilm.colTitle(), "MATRIX");

        query.toSqlQuery();
        String sql = query.toSqlQuery();

        assertEquals(1, countPlaceholders(sql));
        assertEquals(1, db.toBoundSqlQuery(query).parameters().size());
    }

    @Test
    void updateSetAndWhereKeepPlaceholdersOrder() {
        DataBaseQueryUpdate<Film> query = db.update(tabFilm.colRentalRate(), new BigDecimal("9.99"))
                .whereEqual(tabFilm.colTitle(), "MATRIX");

        QuerySpecialParameters querySpecialParameters = db.toUpdateSqlQuery(query);
        String sql = querySpecialParameters.getQuery().toString();

        assertEquals(2, countPlaceholders(sql));
        assertEquals(3, querySpecialParameters.getCounter());
        assertEquals(new BigDecimal("9.99"), querySpecialParameters.getSpecialParameters().get(1));
        assertEquals("MATRIX", querySpecialParameters.getSpecialParameters().get(2));
    }

    @Test
    void deleteWhereCollectsParameters() {
        DataBaseQueryDelete<Film> query = new DataBaseQueryDelete<>(db, tabFilm)
                .whereEqual(tabFilm.colTitle(), "MATRIX");

        String sql = db.toDeleteSqlQuery(query);
        List<Object> parameters = db.toBoundDeleteSqlQuery(query).parameters();

        assertEquals(1, countPlaceholders(sql));
        assertEquals(Arrays.asList("MATRIX"), parameters);
    }

    @Test
    void frozenQueryBindsItsValuesToo() {
        FrozenDataBaseQueryEntity<Film> frozen = db.select(tabFilm)
                .whereEqual(tabFilm.colTitle(), "MATRIX")
                .freezeQuery();

        String sql = frozen.getFrozenQuery();

        assertEquals(1, countPlaceholders(sql));
        assertFalse(sql.contains("MATRIX"), sql);
        assertEquals(List.of("MATRIX"), frozen.getFrozenParameters());
        assertEquals(List.of("MATRIX"), db.toBoundFrozenSqlQuery(frozen, List.of()).parameters());
    }

    // ---------------------------------------------------------------- one query generated many times

    @Test
    void generatingAQueryLeavesTheQueryObjectUntouched() {
        DataBaseQueryEntity<Film> query = db.select(tabFilm)
                .whereEqual(tabFilm.colTitle(), "MATRIX");

        BoundSql first = db.toBoundSqlQuery(query);
        BoundSql second = db.toBoundSqlQuery(query);

        assertEquals(List.of("MATRIX"), first.parameters());
        assertEquals(List.of("MATRIX"), second.parameters());
        assertTrue(query.getIdentifierStorage().getBoundParameters().isEmpty(),
                "the parameters belong to one generation, not to the query");
    }

    @Test
    void aSubQueryKeepsItsOwnParametersWhenRunOnItsOwn() {
        DataBaseQueryField<Language, Integer> english = db.select(tabLanguage.colLanguageId())
                .whereEqual(tabLanguage.colName(), Lang.English);
        DataBaseQueryEntity<Film> films = db.select(tabFilm)
                .whereAnd(and -> and
                        .equal(tabFilm.colRating(), "PG")
                        .in(tabFilm.colLanguageId(), english));

        assertEquals(List.of("PG", "English"), db.toBoundSqlQuery(films).parameters());
        assertEquals(List.of("English"), db.toBoundSqlQuery(english).parameters());
        assertEquals(List.of("PG", "English"), db.toBoundSqlQuery(films).parameters());
    }

    @Test
    void aQueryRunFromSeveralThreadsAtOnceBindsTheSameValuesInEach() throws Exception {
        DataBaseQueryEntity<Film> query = db.select(tabFilm)
                .whereAnd(and -> and
                        .equal(tabFilm.colTitle(), "MATRIX")
                        .in(tabFilm.colLength(), 90, 120, 150)
                        .in(tabFilm.colLanguageId(), db.select(tabLanguage.colLanguageId())
                                .whereEqual(tabLanguage.colName(), Lang.English)));
        List<Object> expected = List.of("MATRIX", 90, 120, 150, "English");

        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<List<List<Object>>>> runs = new ArrayList<>();
            for (int thread = 0; thread < 8; thread++) {
                runs.add(pool.submit(() -> {
                    List<List<Object>> seen = new ArrayList<>();
                    for (int i = 0; i < 300; i++) {
                        seen.add(db.toBoundSqlQuery(query).parameters());
                    }
                    return seen;
                }));
            }
            for (Future<List<List<Object>>> run : runs) {
                for (List<Object> parameters : run.get(1, TimeUnit.MINUTES)) {
                    assertEquals(expected, parameters);
                }
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void aQueryWithAnUnresolvedParameterCannotBeRunUnfrozen() {
        DataBaseQueryEntity<Film> query = db.select(tabFilm)
                .whereEqual(tabFilm.colTitle(), DaoParam.param(1));

        DaobabException thrown = assertThrows(DaobabException.class, () -> db.toBoundSqlQuery(query));
        assertTrue(thrown.getMessage().contains("freeze"), thrown.getMessage());
    }
}
