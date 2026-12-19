package io.daobab.target.database;

import io.daobab.model.Column;
import io.daobab.statement.condition.SetFields;
import io.daobab.target.database.query.DataBaseQueryUpdate;
import io.daobab.test.dao.table.Actor;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * An update of a whole entity sets every column to the value of that entity. The values used to be read from the
 * instance the column was taken from - the target caches the columns of a class, taken from the first instance it
 * met - so the update wrote that instance's values (often all nulls) instead.
 */
class TestUpdateEntityValues {

    @Test
    void theUpdateSetsTheValuesOfTheEntityGiven() {
        MockDataBase db = new MockDataBase();
        //the first instance of the class fills the column cache of the target
        db.getColumnsForTable(new Actor().setActorId(1).setFirstName("FIRST").setLastName("INSTANCE"));

        Actor actor = new Actor().setActorId(2).setFirstName("PENELOPE").setLastName("GUINESS");
        SetFields sets = new DataBaseQueryUpdate<>(db, actor).getSetFields();

        Map<String, Object> values = new HashMap<>();
        for (int i = 1; i < sets.getCounter(); i++) {
            values.put(((Column<?, ?, ?>) sets.getFieldForPointer(i)).getFieldName(), sets.getValueForPointer(i));
        }
        assertEquals("PENELOPE", values.get("FirstName"));
        assertEquals("GUINESS", values.get("LastName"));
    }
}
