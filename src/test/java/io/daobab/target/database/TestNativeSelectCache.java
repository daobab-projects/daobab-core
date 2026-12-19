package io.daobab.target.database;

import io.daobab.test.dao.SakilaTables;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * The {@code nativeSelect} cache: the same SQL is reused, but only for the same result shape. It used to be keyed
 * by the SQL alone, so the same SQL read into another column (or into an entity) got the query cached for the
 * first one.
 */
class TestNativeSelectCache implements SakilaTables {

    private static final String SQL = "select title, length from film";

    @Test
    void theSameSqlAndColumnIsCachedOnce() {
        MockDataBase db = new MockDataBase();

        assertSame(db.nativeSelect(SQL, tabFilm.colTitle()), db.nativeSelect(SQL, tabFilm.colTitle()));
    }

    @Test
    void theSameSqlIntoAnotherColumnIsAnotherQuery() {
        MockDataBase db = new MockDataBase();

        assertNotSame(db.nativeSelect(SQL, tabFilm.colTitle()), db.nativeSelect(SQL, tabFilm.colLength()));
    }

    @Test
    void theSameSqlIntoAnEntityOrPlateIsAnotherQuery() {
        MockDataBase db = new MockDataBase();

        Object field = db.nativeSelect(SQL, tabFilm.colTitle());
        Object entity = db.nativeSelect(SQL, tabFilm);
        Object plate = db.nativeSelect(SQL, tabFilm.colTitle(), tabFilm.colLength());

        assertNotSame(field, entity);
        assertNotSame(field, plate);
        assertNotSame(entity, plate);
    }

    @Test
    void theNativeSqlIsWhatRuns() {
        //the native SQL used to be recorded only as the sent query, while the select generated from the column ran
        MockDataBase db = new MockDataBase();

        assertEquals(SQL, db.nativeSelect(SQL, tabFilm.colTitle()).getFrozenQuery());
        assertEquals(SQL, db.nativeSelect(SQL, tabFilm).getFrozenQuery());
        assertEquals(SQL, db.nativeSelect(SQL, tabFilm.colTitle(), tabFilm.colLength()).getFrozenQuery());
    }
}
