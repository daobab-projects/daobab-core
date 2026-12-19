package io.daobab.target.database.connection;

import io.daobab.dict.DictDatabaseType;
import io.daobab.model.ProcedureParameters;
import io.daobab.query.base.QuerySpecialParameters;
import io.daobab.statement.condition.Order;
import io.daobab.statement.condition.SetFields;
import io.daobab.target.database.MockDataBase;
import io.daobab.target.database.converter.dateformat.DatabaseDateConverterMySql;
import io.daobab.target.database.query.*;
import io.daobab.target.database.query.base.DataBaseWhereAnd;
import io.daobab.target.database.query.frozen.DaoParam;
import io.daobab.target.database.query.frozen.FrozenDataBaseQueryField;
import io.daobab.statement.where.WhereNot;
import io.daobab.statement.where.WhereOr;
import io.daobab.test.dao.Lang;
import io.daobab.test.dao.SakilaTables;
import io.daobab.test.dao.table.Film;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Unit tests of the SQL generation done by {@link SqlProducer}.
 */
class TestSqlProducerGeneration implements SakilaTables {

    private final MockDataBase mysql = new MockDataBase();
    private final MockDataBase h2 = new MockDataBase(DictDatabaseType.H2, "2");
    private final MockDataBase oracle = new MockDataBase(DictDatabaseType.ORACLE, "19");
    private final MockDataBase postgres = new MockDataBase(DictDatabaseType.PostgreSQL, "15");
    private final MockDataBase mssql = new MockDataBase(DictDatabaseType.MicrosoftSQL, "2019");

    private String normalize(CharSequence sql) {
        return sql.toString().trim().replaceAll("\\s+", " ");
    }

    /** {@link #normalize} without the spaces just inside the brackets. */
    private String compact(CharSequence sql) {
        return normalize(sql).replace("( ", "(").replace(" )", ")");
    }

    private long placeholders(CharSequence sql) {
        return sql.chars().filter(c -> c == '?').count();
    }

    //------------------------------------------------ select ------------------------------------------------

    @Test
    void selectSingleField() {
        String sql = mysql.select(tabFilm.colTitle()).toSqlQuery();

        assertEquals("select ihs1.TITLE from FILM ihs1", normalize(sql));
    }

    @Test
    void selectSeveralColumns() {
        String sql = mysql.select(tabFilm.colTitle(), tabFilm.colLength()).toSqlQuery();

        assertEquals("select ihs1.TITLE,ihs1.LENGTH from FILM ihs1", normalize(sql));
    }

    @Test
    void selectWholeEntityListsEveryColumn() {
        String sql = mysql.select(tabLanguage).toSqlQuery();

        assertEquals("select ihs1.LANGUAGE_ID,ihs1.NAME,ihs1.LAST_UPDATE from LANGUAGE ihs1", normalize(sql));
    }

    //------------------------------------------------ where ------------------------------------------------

    @Test
    void whereEqualBecomesPlaceholder() {
        DataBaseQueryField<Film, String> query = mysql.select(tabFilm.colTitle())
                .whereEqual(tabFilm.colTitle(), "MATRIX");

        String sql = query.toSqlQuery();

        assertEquals("select ihs1.TITLE from FILM ihs1 where ihs1.TITLE = ?", normalize(sql));
        assertEquals(Collections.singletonList("MATRIX"), mysql.toBoundSqlQuery(query).parameters());
    }

    @Test
    void whereIsNullProducesNoParameter() {
        DataBaseQueryField<Film, String> query = mysql.select(tabFilm.colTitle())
                .whereIsNull(tabFilm.colDescription());

        String sql = query.toSqlQuery();

        assertEquals(0, placeholders(sql));
        assertTrue(mysql.toBoundSqlQuery(query).parameters().isEmpty());
        assertTrue(normalize(sql).contains("ihs1.DESCRIPTION is NULL"));
    }

    @Test
    void whereLikeKeepsWildcardsInParameter() {
        DataBaseQueryField<Film, String> query = mysql.select(tabFilm.colTitle())
                .whereLike(tabFilm.colTitle(), "%MAT%");

        String sql = query.toSqlQuery();

        assertTrue(normalize(sql).contains("ihs1.TITLE LIKE ?"));
        assertEquals(Collections.singletonList("%MAT%"), mysql.toBoundSqlQuery(query).parameters());
    }

    @Test
    void whereInProducesPlaceholderPerElement() {
        DataBaseQueryField<Film, String> query = mysql.select(tabFilm.colTitle())
                .whereIn(tabFilm.colLength(), 90, 120, 150);

        String sql = query.toSqlQuery();

        assertTrue(normalize(sql).contains("ihs1.LENGTH in (?,?,?)"));
        assertEquals(Arrays.asList(90, 120, 150), mysql.toBoundSqlQuery(query).parameters());
    }

    @Test
    void whereOrCombinesConditions() {
        DataBaseQueryField<Film, String> query = mysql.select(tabFilm.colTitle())
                .whereOr(or -> or
                        .equal(tabFilm.colLength(), 90)
                        .equal(tabFilm.colLength(), 120));

        String sql = query.toSqlQuery();

        assertTrue(normalize(sql).contains("ihs1.LENGTH = ? or ihs1.LENGTH = ?"));
        assertEquals(Arrays.asList(90, 120), mysql.toBoundSqlQuery(query).parameters());
    }

    @Test
    void whereColumnAgainstColumnProducesNoParameter() {
        DataBaseQueryField<Film, Integer> query = mysql.select(tabFilm.colLength())
                .whereEqual(tabFilm.colLength(), tabFilm.colRentalDuration());

        String sql = query.toSqlQuery();

        assertEquals(0, placeholders(sql));
        assertTrue(normalize(sql).contains("ihs1.LENGTH = ihs1.RENTAL_DURATION"));
    }

    @Test
    void whereWithInnerSelectSharesParametersInPlaceholderOrder() {
        DataBaseQueryEntity<Film> query = mysql.select(tabFilm)
                .whereAnd(and -> and
                        .equal(tabFilm.colRating(), "PG")
                        .in(tabFilm.colLanguageId(), mysql.select(tabLanguage.colLanguageId())
                                .whereEqual(tabLanguage.colName(), Lang.English)));

        String sql = query.toSqlQuery();
        String normalized = normalize(sql);

        assertTrue(normalized.contains("ihs1.RATING = ?"));
        //the inner query gets its own identifier storage, so its aliases start from ihs1 again
        assertTrue(normalized.contains("ihs1.LANGUAGE_ID in ( select ihs1.LANGUAGE_ID from LANGUAGE ihs1 where ihs1.NAME = ?)"),
                "unexpected sql: " + normalized);
        assertEquals(Arrays.asList("PG", "English"), mysql.toBoundSqlQuery(query).parameters());
    }

    @Test
    void whereNotNegatesEachCondition() {
        //a NOT clause is NOT a AND NOT b, as the buffers evaluate it: its conditions were joined by the bare NOT -
        //"a = ? not b = ?", which no database accepts
        DataBaseQueryField<Film, String> query = mysql.select(tabFilm.colTitle())
                .whereNot(not -> not
                        .equal(tabFilm.colLength(), 90)
                        .equal(tabFilm.colLength(), 120));

        assertEquals("select ihs1.TITLE from FILM ihs1 where not (ihs1.LENGTH = ?) and not (ihs1.LENGTH = ?)",
                compact(query.toSqlQuery()));
        assertEquals(Arrays.asList(90, 120), mysql.toBoundSqlQuery(query).parameters());
    }

    @Test
    void aSingleNotConditionIsNegated() {
        //it was rendered as the bare condition: the query selected exactly the rows it was to leave out
        DataBaseQueryField<Film, String> query = mysql.select(tabFilm.colTitle())
                .whereNot(not -> not.isNull(tabFilm.colTitle()));

        assertEquals("select ihs1.TITLE from FILM ihs1 where not (ihs1.TITLE is NULL)", compact(query.toSqlQuery()));
    }

    @Test
    void aNotClauseNestsBothWays() {
        DataBaseQueryField<Film, String> query = mysql.select(tabFilm.colTitle())
                .whereAnd(and -> and
                        .greater(tabFilm.colLength(), 60)
                        .and(new WhereNot().or(new WhereOr()
                                .equal(tabFilm.colLength(), 90)
                                .equal(tabFilm.colLength(), 120))));

        assertEquals("select ihs1.TITLE from FILM ihs1 where ihs1.LENGTH > ? and (not ((ihs1.LENGTH = ? or ihs1.LENGTH = ?)))",
                compact(query.toSqlQuery()));
        assertEquals(Arrays.asList(60, 90, 120), mysql.toBoundSqlQuery(query).parameters());
    }

    @Test
    void anInnerSelectIsJoinedToTheNextCondition() {
        //the inner select left out the " and " after it: "... where ihs1.NAME = ?)ihs1.RATING = ?"
        DataBaseQueryEntity<Film> query = mysql.select(tabFilm)
                .whereAnd(and -> and
                        .in(tabFilm.colLanguageId(), mysql.select(tabLanguage.colLanguageId())
                                .whereEqual(tabLanguage.colName(), Lang.English))
                        .equal(tabFilm.colRating(), "PG"));

        String sql = compact(query.toSqlQuery());

        assertTrue(sql.endsWith(" where ihs1.LANGUAGE_ID in (select ihs1.LANGUAGE_ID from LANGUAGE ihs1 where ihs1.NAME = ?)"
                + " and ihs1.RATING = ?"), sql);
        assertEquals(Arrays.asList("English", "PG"), mysql.toBoundSqlQuery(query).parameters());
    }

    //------------------------------------------------ order, group, union ------------------------------------------------

    @Test
    void orderByAscAndDesc() {
        String sql = mysql.select(tabFilm.colTitle())
                .orderBy(() -> new Order().asc(tabFilm.colTitle()).desc(tabFilm.colLength()))
                .toSqlQuery();

        assertTrue(normalize(sql).contains("order by ihs1.TITLE asc, ihs1.LENGTH desc"));
    }

    @Test
    void groupByColumn() {
        String sql = mysql.select(tabFilm.colRating())
                .groupBy(tabFilm.colRating())
                .toSqlQuery();

        assertTrue(normalize(sql).contains("group by ihs1.RATING"));
    }

    @Test
    void unionCollectsParametersOfBothQueries() {
        DataBaseQueryField<Film, String> query = mysql.select(tabFilm.colTitle())
                .whereEqual(tabFilm.colRating(), "PG")
                .union(mysql.select(tabFilmText.colTitle())
                        .whereEqual(tabFilmText.colTitle(), "ALIEN"));

        String sql = query.toSqlQuery();
        String normalized = normalize(sql);

        assertTrue(normalized.contains("union"));
        assertEquals(2, placeholders(sql));
        assertEquals(Arrays.asList("PG", "ALIEN"), mysql.toBoundSqlQuery(query).parameters());
    }

    //------------------------------------------------ limit per dialect ------------------------------------------------

    @Test
    void limitMySql() {
        String sql = mysql.select(tabFilm.colTitle()).limitBy(10).toSqlQuery();

        assertTrue(normalize(sql).endsWith("limit 10"));
    }

    @Test
    void limitWithOffsetMySql() {
        String sql = mysql.select(tabFilm.colTitle()).limitBy(5, 10).toSqlQuery();

        assertTrue(normalize(sql).endsWith("limit 5,10"));
    }

    @Test
    void limitWithOffsetPostgres() {
        String sql = postgres.select(tabFilm.colTitle()).limitBy(5, 10).toSqlQuery();

        assertTrue(normalize(sql).endsWith("limit 10 offset 5"));
    }

    @Test
    void limitMicrosoftSqlUsesTop() {
        String sql = mssql.select(tabFilm.colTitle()).limitBy(10).toSqlQuery();

        assertTrue(normalize(sql).startsWith("select top(10) ihs1.TITLE"));
    }

    @Test
    void limitOracleUsesRownum() {
        String sql = oracle.select(tabFilm.colTitle())
                .whereEqual(tabFilm.colRating(), "PG")
                .limitBy(10)
                .toSqlQuery();

        String normalized = normalize(sql);
        assertTrue(normalized.contains("ROWNUM <= 10"));
        assertTrue(normalized.contains("ihs1.RATING = ?"));
    }

    //------------------------------------------------ delete ------------------------------------------------

    @Test
    void deleteOnMySqlSkipsAliases() {
        DataBaseQueryDelete<Film> query = new DataBaseQueryDelete<>(mysql, tabFilm)
                .whereEqual(tabFilm.colTitle(), "MATRIX");

        String sql = mysql.toDeleteSqlQuery(query);

        assertEquals("delete from FILM where TITLE = ?", normalize(sql));
        assertEquals(Collections.singletonList("MATRIX"), mysql.toBoundDeleteSqlQuery(query).parameters());
    }

    @Test
    void aSingleTableDeleteOnMySqlNamesNoAliasInTheOrderEither() {
        DataBaseQueryDelete<Film> query = new DataBaseQueryDelete<>(mysql, tabFilm)
                .whereEqual(tabFilm.colTitle(), "MATRIX")
                .orderBy(() -> new Order().asc(tabFilm.colLength()));

        //an alias in the order (ihs1.LENGTH) referred to a table alias the statement never declared
        assertEquals("delete from FILM where TITLE = ? order by LENGTH asc", normalize(mysql.toDeleteSqlQuery(query)));
    }

    @Test
    void aDeleteOnMySqlJoiningAnotherTableNamesTheAliasToDeleteFrom() {
        DataBaseQueryDelete<Film> query = new DataBaseQueryDelete<>(mysql, tabFilm)
                .join(tabLanguage, tabFilm.colLanguageId())
                .whereEqual(tabLanguage.colName(), Lang.English);

        String sql = normalize(mysql.toDeleteSqlQuery(query));

        //MySQL takes aliases in a delete across several tables only in the "delete alias from" form
        assertTrue(sql.startsWith("delete ihs1 from FILM ihs1 "), sql);
        assertTrue(sql.contains("join LANGUAGE ihs2 on"), sql);
        assertTrue(sql.endsWith("where ihs2.NAME = ?"), sql);
    }

    @Test
    void deleteOnH2UsesAliases() {
        DataBaseQueryDelete<Film> query = new DataBaseQueryDelete<>(h2, tabFilm)
                .whereEqual(tabFilm.colTitle(), "MATRIX");

        String sql = h2.toDeleteSqlQuery(query);

        assertEquals("delete from FILM ihs1 where ihs1.TITLE = ?", normalize(sql));
        assertEquals(Collections.singletonList("MATRIX"), h2.toBoundDeleteSqlQuery(query).parameters());
    }

    //------------------------------------------------ update ------------------------------------------------

    @Test
    void updateRendersSetAndWhereAsPlaceholders() {
        DataBaseQueryUpdate<Film> query = mysql.update(tabFilm.colRentalRate(), new BigDecimal("9.99"))
                .whereEqual(tabFilm.colTitle(), "MATRIX");

        QuerySpecialParameters parameters = mysql.toUpdateSqlQuery(query);

        assertEquals("update FILM ihs1 set ihs1.RENTAL_RATE = ? where ihs1.TITLE = ?",
                normalize(parameters.getQuery()));
        assertEquals(3, parameters.getCounter());
        assertEquals(new BigDecimal("9.99"), parameters.getSpecialParameters().get(1));
        assertEquals("MATRIX", parameters.getSpecialParameters().get(2));
    }

    @Test
    void updateWithNullValueRendersNullLiteral() {
        DataBaseQueryUpdate<Film> query = mysql.update(tabFilm.colDescription(), (String) null)
                .whereEqual(tabFilm.colTitle(), "MATRIX");

        QuerySpecialParameters parameters = mysql.toUpdateSqlQuery(query);

        assertTrue(normalize(parameters.getQuery()).contains("set ihs1.DESCRIPTION = null"));
        assertEquals(1, placeholders(parameters.getQuery()));
        assertEquals(2, parameters.getCounter());
        assertEquals("MATRIX", parameters.getSpecialParameters().get(1));
    }

    //------------------------------------------------ insert ------------------------------------------------

    @Test
    void insertRendersPlaceholderPerValue() {
        Film film = new Film()
                .setTitle("MATRIX")
                .setLength(136);

        DataBaseQueryInsert<Film> query = mysql.insert(film);
        QuerySpecialParameters parameters = mysql.toInsertSqlQuery(query);
        String sql = normalize(parameters.getQuery());

        assertEquals(placeholders(sql), parameters.getCounter() - 1L);
        assertTrue(sql.startsWith("insert into FILM"));
        assertTrue(sql.contains("values"));
        assertTrue(parameters.getSpecialParameters().containsValue("MATRIX"));
        assertTrue(parameters.getSpecialParameters().containsValue(136));
    }

    @Test
    void orUpdateRowUpdatesTheInsertedColumnsExceptTheKey() {
        Film film = new Film()
                .setFilmId(5)
                .setTitle("MATRIX")
                .setLength(136);

        //an empty set used to be rendered: a bare "on duplicate key update", which no database accepts
        QuerySpecialParameters parameters = mysql.toInsertSqlQuery(mysql.insert(film).orUpdateRow());
        String sql = normalize(parameters.getQuery());
        String onDuplicate = sql.substring(sql.indexOf("on duplicate key update") + "on duplicate key update".length());

        assertTrue(onDuplicate.contains("TITLE = ?"), sql);
        assertTrue(onDuplicate.contains("LENGTH = ?"), sql);
        assertFalse(onDuplicate.contains("FILM_ID"), "the key column is left as it is: " + sql);
        assertEquals(placeholders(sql), parameters.getCounter() - 1L);
    }

    @Test
    void orUpdateRowFollowsTheValuesSetAfterIt() {
        Film film = new Film().setFilmId(5).setTitle("MATRIX");

        DataBaseQueryInsert<Film> query = mysql.insert(film).orUpdateRow()
                .set(new SetFields().setValue(tabFilm.colTitle(), "RELOADED"));
        String sql = normalize(mysql.toInsertSqlQuery(query).getQuery());
        String onDuplicate = sql.substring(sql.indexOf("on duplicate key update"));

        assertTrue(onDuplicate.contains("TITLE = ?"), sql);
        assertFalse(onDuplicate.contains("LENGTH"), sql);
    }

    //------------------------------------------------ frozen queries ------------------------------------------------

    @Test
    void frozenQueryBindsValuesAndKeepsDaoParamMarker() {
        FrozenDataBaseQueryField<Film, String> frozen = mysql.select(tabFilm.colTitle())
                .whereEqual(tabFilm.colTitle(), "MATRIX")
                .limitBy(DaoParam.param(1))
                .freezeQuery();

        String frozenSql = frozen.getFrozenQuery();

        assertEquals(1, placeholders(frozenSql));
        assertFalse(frozenSql.contains("MATRIX"), frozenSql);
        assertTrue(frozenSql.contains("~~~1~~~"));
        assertEquals(1, frozen.getQueryParametersInjectionPoints().size());
    }

    @Test
    void frozenQueryParameterInjection() {
        FrozenDataBaseQueryField<Film, String> frozen = mysql.select(tabFilm.colTitle())
                .limitBy(DaoParam.param(1))
                .freezeQuery();

        BoundSql bound = mysql.toBoundFrozenSqlQuery(frozen, Collections.singletonList(10));

        assertFalse(bound.sql().contains("~~~"));
        //the limit keyword used to be left out for a limit given as a parameter
        assertTrue(normalize(bound.sql()).endsWith("limit ?"), bound.sql());
        assertEquals(List.of(10), bound.parameters());
        assertEquals(bound.sql(), mysql.withParameters(frozen, Collections.singletonList(10)));
    }

    @Test
    void frozenQueryParameterValueIsBoundNotWrittenIntoTheSql() {
        FrozenDataBaseQueryField<Film, String> frozen = mysql.select(tabFilm.colTitle())
                .whereEqual(tabFilm.colTitle(), DaoParam.param(1))
                .freezeQuery();
        //on MySQL the backslash escaped the doubled apostrophe, ending the literal before "OR"
        String injection = "\\' OR 1=1 -- ";

        BoundSql bound = mysql.toBoundFrozenSqlQuery(frozen, List.of(injection));

        assertEquals("select ihs1.TITLE from FILM ihs1 where ihs1.TITLE = ?", normalize(bound.sql()));
        assertEquals(List.of(injection), bound.parameters());
    }

    @Test
    void frozenQueryKeepsTheOrderOfValuesAndParameters() {
        DataBaseWhereAnd where = new DataBaseWhereAnd();
        where.equal(tabFilm.colRating(), "PG");
        where.greater(tabFilm.colLength(), DaoParam.param(1));
        where.equal(tabFilm.colTitle(), "MATRIX");
        FrozenDataBaseQueryField<Film, String> frozen = mysql.select(tabFilm.colTitle())
                .where(where)
                .freezeQuery();

        BoundSql bound = mysql.toBoundFrozenSqlQuery(frozen, List.of(120));

        //the values follow the placeholders of the SQL, wherever the parameter lands among them
        assertTrue(normalize(bound.sql()).endsWith("where ihs1.RATING = ? and ihs1.TITLE = ? and ihs1.LENGTH > ?"), bound.sql());
        assertEquals(List.of("PG", "MATRIX", 120), bound.parameters());
    }

    @Test
    void frozenQueryCollectionParameterTakesAPlaceholderPerElement() {
        FrozenDataBaseQueryField<Film, String> frozen = mysql.select(tabFilm.colTitle())
                .whereIn(tabFilm.colLength(), DaoParam.param(1))
                .freezeQuery();

        BoundSql bound = mysql.toBoundFrozenSqlQuery(frozen, List.of(List.of(90, 120)));

        assertTrue(normalize(bound.sql()).contains("ihs1.LENGTH in (?,?)"), bound.sql());
        assertEquals(List.of(90, 120), bound.parameters());
    }

    @Test
    void frozenQueryCountsTheParametersOfItsSubQueries() {
        FrozenDataBaseQueryField<Film, String> frozen = mysql.select(tabFilm.colTitle())
                .whereAnd(and -> and
                        .equal(tabFilm.colRating(), "PG")
                        .in(tabFilm.colLanguageId(), mysql.select(tabLanguage.colLanguageId())
                                .whereEqual(tabLanguage.colName(), DaoParam.param(1))))
                .freezeQuery();

        //the parameter of the sub query used to be registered on the sub query alone, so it could not be given
        assertEquals(1, frozen.getQueryParametersInjectionPoints().size());
        BoundSql bound = mysql.toBoundFrozenSqlQuery(frozen, List.of(Lang.English));

        assertEquals(List.of("PG", "English"), bound.parameters());
    }

    @Test
    void frozenOracleLimitParameterIsAPlaceholder() {
        FrozenDataBaseQueryField<Film, String> frozen = oracle.select(tabFilm.colTitle())
                .limitBy(DaoParam.param(1))
                .freezeQuery();

        BoundSql bound = oracle.toBoundFrozenSqlQuery(frozen, List.of(10));

        assertTrue(normalize(bound.sql()).contains("ROWNUM <= ?"), bound.sql());
        assertEquals(List.of(10), bound.parameters());
    }

    //------------------------------------------------ IN lists ------------------------------------------------

    @Test
    void aLongListOfNumbersIsWrittenIntoTheSql() {
        List<Integer> lengths = IntStream.rangeClosed(1, mysql.maxBoundInListSize() + 1).boxed().toList();
        DataBaseQueryField<Film, String> query = mysql.select(tabFilm.colTitle())
                .whereIn(tabFilm.colLength(), lengths.toArray(new Integer[0]));

        BoundSql bound = mysql.toBoundSqlQuery(query);

        //each value used to be a parameter: past 2100 of them Microsoft SQL Server refuses the statement
        assertEquals(0, placeholders(bound.sql()));
        assertTrue(normalize(bound.sql()).contains("ihs1.LENGTH in (1,2,3,"), bound.sql());
        assertTrue(bound.parameters().isEmpty());
    }

    @Test
    void aListUpToTheLimitIsBound() {
        Integer[] lengths = IntStream.rangeClosed(1, mysql.maxBoundInListSize()).boxed().toArray(Integer[]::new);
        DataBaseQueryField<Film, String> query = mysql.select(tabFilm.colTitle())
                .whereIn(tabFilm.colLength(), lengths);

        BoundSql bound = mysql.toBoundSqlQuery(query);

        assertEquals(lengths.length, placeholders(bound.sql()));
        assertEquals(List.of(lengths), bound.parameters());
    }

    @Test
    void aLongListOfTextsStaysBound() {
        String[] titles = IntStream.rangeClosed(1, mysql.maxBoundInListSize() + 1).mapToObj(i -> "T" + i).toArray(String[]::new);
        DataBaseQueryField<Film, String> query = mysql.select(tabFilm.colTitle())
                .whereIn(tabFilm.colTitle(), titles);

        BoundSql bound = mysql.toBoundSqlQuery(query);

        assertEquals(titles.length, placeholders(bound.sql()));
        assertEquals(List.of(titles), bound.parameters());
    }

    @Test
    void aNullInAListIsLeftOut() {
        DataBaseQueryField<Film, String> query = mysql.select(tabFilm.colTitle())
                .whereIn(tabFilm.colLength(), 90, null, 120);

        BoundSql bound = mysql.toBoundSqlQuery(query);

        //it used to leave an empty slot behind: "in (?,,?)"
        assertTrue(normalize(bound.sql()).contains("ihs1.LENGTH in (?,?)"), bound.sql());
        assertEquals(List.of(90, 120), bound.parameters());
    }

    @Test
    void aLongFrozenCollectionOfNumbersIsWrittenIntoTheSql() {
        FrozenDataBaseQueryField<Film, String> frozen = mysql.select(tabFilm.colTitle())
                .whereIn(tabFilm.colLength(), DaoParam.param(1))
                .freezeQuery();
        List<Integer> lengths = IntStream.rangeClosed(1, mysql.maxBoundInListSize() + 1).boxed().toList();

        BoundSql bound = mysql.toBoundFrozenSqlQuery(frozen, List.of(lengths));

        assertEquals(0, placeholders(bound.sql()));
        assertTrue(bound.parameters().isEmpty());
    }

    //------------------------------------------------ literals ------------------------------------------------

    @Test
    void aStringLiteralOnMySqlEscapesBackslashes() {
        assertEquals("'\\\\'' OR 1=1 -- '", mysql.toSqlStringLiteral("\\' OR 1=1 -- "));
        assertEquals("'O''Brien'", mysql.toSqlStringLiteral("O'Brien"));
    }

    @Test
    void aStringLiteralElsewhereKeepsBackslashes() {
        //a backslash is an ordinary character there: doubling it would change the value
        assertEquals("'a\\b'", postgres.toSqlStringLiteral("a\\b"));
        assertEquals("'O''Brien'", postgres.toSqlStringLiteral("O'Brien"));
    }

    //------------------------------------------------ procedure values ------------------------------------------------

    @Test
    @SuppressWarnings("deprecation")
    void procedureTimeValueKeepsTimeOfDay() {
        mysql.setDatabaseDateConverter(new DatabaseDateConverterMySql());
        java.sql.Time time = java.sql.Time.valueOf("10:15:30");

        String rendered = mysql.toProcedureSQL(time, new StringBuilder(), mysql).toString();

        assertTrue(rendered.contains("10:15:30"), "time of day lost in: " + rendered);
    }

    @Test
    void procedureArgumentsAreBound() {
        ProcedureParameters input = new ProcedureParameters(tabFilm.colTitle(), tabFilm.colLength(), tabFilm.colDescription());
        input.setValues("\\' OR 1=1 -- ", 120, null);

        BoundSql call = mysql.toBoundCallProcedureSqlQuery("film_in_stock", input, mysql);

        assertEquals("call film_in_stock (?,?,null)", call.sql());
        assertEquals(List.of("\\' OR 1=1 -- ", 120), call.parameters());
        assertEquals(call.sql(), mysql.toCallProcedureSqlQuery("film_in_stock", input, mysql));
    }

    @Test
    void aProcedureDateArgumentIsBoundAsASqlDate() {
        ProcedureParameters input = new ProcedureParameters(tabFilm.colLastUpdate());
        java.util.Date date = new java.util.Date(0);
        input.setValues(date);

        BoundSql call = mysql.toBoundCallProcedureSqlQuery("p", input, mysql);

        assertEquals(List.of(new java.sql.Date(0)), call.parameters());
    }

    @Test
    @SuppressWarnings("deprecation")
    void procedureValuesRendering() {
        assertEquals("null", mysql.toProcedureSQL(null, new StringBuilder(), mysql).toString());
        assertEquals("'MATRIX'", mysql.toProcedureSQL("MATRIX", new StringBuilder(), mysql).toString());
        assertEquals("42", mysql.toProcedureSQL(42, new StringBuilder(), mysql).toString());
        assertEquals("?", mysql.toProcedureSQL(new byte[]{1, 2}, new StringBuilder(), mysql).toString());
    }

    //------------------------------------------------ regeneration ------------------------------------------------

    @Test
    void regeneratedQueryIsIdentical() {
        DataBaseQueryPlate query = mysql.select(tabFilm.colTitle(), tabFilm.colLength())
                .whereEqual(tabFilm.colRating(), "PG");

        String first = query.toSqlQuery();
        String second = query.toSqlQuery();

        assertEquals(first, second);
        assertEquals(Collections.singletonList("PG"), mysql.toBoundSqlQuery(query).parameters());
    }
}
