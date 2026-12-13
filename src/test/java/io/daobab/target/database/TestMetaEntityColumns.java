package io.daobab.target.database;

import io.daobab.model.TableColumn;
import io.daobab.target.database.meta.table.MetaColumn;
import io.daobab.target.database.meta.table.MetaEntity;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * An entity built out of meta data: addColumn(MetaColumn) used to return the column without adding it, so the
 * entity never had any columns.
 */
class TestMetaEntityColumns {

    @Test
    void anAddedMetaColumnIsAColumnOfTheEntity() {
        MetaEntity film = new MetaEntity("FILM");

        TableColumn title = film.addColumn(new MetaColumn().setTableName("FILM").setColumnName("TITLE").setFieldClass(String.class));

        assertEquals(1, film.columns().size());
        assertSame(title, film.columns().getFirst());
        assertEquals("TITLE", film.getColumnByName("TITLE").getColumnName());
        assertSame(film, title.getColumn().getInstance());
    }
}
