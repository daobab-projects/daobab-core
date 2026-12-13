package io.daobab.target.database.remote;

import io.daobab.model.Column;
import io.daobab.model.Entity;
import io.daobab.statement.condition.Operator;
import io.daobab.statement.condition.base.OrderDirection;
import io.daobab.target.database.MockDataBase;
import io.daobab.target.database.connection.JDBCResultSetReader;
import io.daobab.target.database.query.DataBaseQueryEntity;
import io.daobab.test.dao.SakilaTables;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A query sent to a remote target ({@link Endpoint}) is a map going through a JSON mapper. The order used to hold
 * the columns themselves, which reference their entity and back (a cycle for the mapper), and was never read back
 * on the other side - nor was the limit. An operator came back only when the mapper wrote an enum by its name,
 * while Jackson 3 writes it by its {@code toString()} (the SQL text, e.g. {@code " < "}).
 */
class TestRemoteQueryRoundTrip implements SakilaTables {

    private static final class Target extends MockDataBase {
        @Override
        protected List<Entity> initTables() {
            return List.of(tabFilm);
        }
    }

    @Test
    void whereOrderAndLimitSurviveTheTrip() {
        Target target = new Target();
        DataBaseQueryEntity<?> sent = target.select(tabFilm)
                .whereLess(tabFilm.colFilmId(), 30)
                .orderDescBy(tabFilm.colTitle())
                .limitBy(5);

        Map<String, Object> wire = asJsonMapperSendsIt(sent.toRemote(false));
        DataBaseQueryEntity<?> received = new DataBaseQueryEntity<>(target, wire);

        assertEquals(Operator.LT, received.getWhereWrapper().getRelationForPointer(1));
        assertEquals(30, received.getWhereWrapper().getValueForPointer(1));

        assertNotNull(received.getOrderBy(), "the order was not read back");
        assertEquals(OrderDirection.ORDERDESC, received.getOrderBy().getOrderKindForPointer(1));
        Column<?, ?, ?> orderColumn = (Column<?, ?, ?>) received.getOrderBy().getObjectForPointer(1);
        assertEquals(tabFilm.colTitle().getFieldName(), orderColumn.getFieldName());
        assertEquals(tabFilm.colTitle().entityClass(), orderColumn.entityClass());

        assertNotNull(received.getLimit(), "the limit was not read back");
        assertEquals(5, received.getLimit().getLimit());
    }

    @Test
    void theNextValueOfASequenceIsReadInTheDialectOfTheDatabase() {
        //the same kind of dialect gap: H2 2.x rejects the Oracle syntax which used to be sent to every database
        assertEquals("select next value for CATEGORY_SEQ", JDBCResultSetReader.sequenceNextValueSql("H2", "CATEGORY_SEQ"));
        assertEquals("select nextval('CATEGORY_SEQ')", JDBCResultSetReader.sequenceNextValueSql("PostgreSQL", "CATEGORY_SEQ"));
        assertEquals("select CATEGORY_SEQ.nextval from dual", JDBCResultSetReader.sequenceNextValueSql("Oracle", "CATEGORY_SEQ"));
        assertEquals("select CATEGORY_SEQ.nextval from dual", JDBCResultSetReader.sequenceNextValueSql(null, "CATEGORY_SEQ"));
    }

    @Test
    void anOperatorIsReadByItsNameOrByItsSqlText() {
        assertEquals(Operator.LT, Operator.fromRemote("LT"));
        assertEquals(Operator.LT, Operator.fromRemote(" < "));
        assertEquals(Operator.NOT_NULL, Operator.fromRemote(" is not NULL "));
        assertEquals(Operator.NOT_LIKE, Operator.fromRemote("NOT_LIKE"));
    }

    /**
     * What a JSON mapper writing enums by {@code toString()} gives back: plain maps, lists, strings and numbers.
     * Anything else (a column, an entity) would be serialized by its getters - and the test fails on it.
     */
    @SuppressWarnings("unchecked")
    private static <T> T asJsonMapperSendsIt(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> rv = new HashMap<>();
            map.forEach((k, v) -> rv.put(String.valueOf(k), asJsonMapperSendsIt(v)));
            return (T) rv;
        }
        if (value instanceof List<?> list) {
            List<Object> rv = new ArrayList<>();
            list.forEach(v -> rv.add(asJsonMapperSendsIt(v)));
            return (T) rv;
        }
        if (value instanceof Enum<?>) {
            return (T) value.toString();
        }
        assertTrue(value == null || value instanceof String || value instanceof Number || value instanceof Boolean,
                () -> "not a JSON value: " + value.getClass().getName());
        return (T) value;
    }
}
