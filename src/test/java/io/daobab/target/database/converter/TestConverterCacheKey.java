package io.daobab.target.database.converter;

import io.daobab.statement.function.FunctionWhispererH2;
import io.daobab.target.database.MockDataBase;
import io.daobab.target.database.converter.standard.StandardTypeConverterBigDecimal;
import io.daobab.target.database.converter.standard.StandardTypeConverterInteger;
import io.daobab.target.database.converter.standard.StandardTypeConverterString;
import io.daobab.test.dao.SakilaTables;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The converter cache of a target is keyed by the column: a function aliased like a column of its entity
 * ({@code avg(tabFilm.colLength()).as("Length")}) shares the column's name but not its type. It used to share the
 * cache entry as well, so after such a select every Film read got its Integer LENGTH through the BigDecimal
 * converter of the function.
 */
class TestConverterCacheKey implements SakilaTables, FunctionWhispererH2 {

    private static Class<?> converterOf(MockDataBase db, io.daobab.model.Column<?, ?, ?> column) {
        return db.getConverterManager().getConverter(column)
                .orElseThrow(() -> new AssertionError("no converter for " + column))
                .getClass();
    }

    @Test
    void aFunctionAliasedLikeTheColumnDoesNotTakeOverTheColumnConverter() {
        MockDataBase db = new MockDataBase();

        assertEquals(StandardTypeConverterBigDecimal.class, converterOf(db, avg(tabFilm.colLength()).as("Length")));
        assertEquals(StandardTypeConverterInteger.class, converterOf(db, tabFilm.colLength()));
    }

    @Test
    void theColumnConverterIsNotTheOneOfAFunctionAliasedLikeIt() {
        MockDataBase db = new MockDataBase();

        assertEquals(StandardTypeConverterInteger.class, converterOf(db, tabFilm.colLength()));
        assertEquals(StandardTypeConverterBigDecimal.class, converterOf(db, avg(tabFilm.colLength()).as("Length")));
    }

    @Test
    void aColumnConverterIsUsedForTheColumnOnlyAndCanBeTakenBack() {
        MockDataBase db = new MockDataBase();
        assertEquals(StandardTypeConverterString.class, converterOf(db, tabFilm.colTitle()));

        db.getConverterManager().setColumnConverter(tabFilm.colTitle(), new CustomTitleConverter());
        assertEquals(CustomTitleConverter.class, converterOf(db, tabFilm.colTitle()));
        assertEquals(StandardTypeConverterString.class, converterOf(db, lower(tabFilm.colTitle()).as("Title")));

        db.getConverterManager().setColumnConverter(tabFilm.colTitle(), null);
        assertEquals(StandardTypeConverterString.class, converterOf(db, tabFilm.colTitle()));
    }

    private static final class CustomTitleConverter extends StandardTypeConverterString {
    }
}
