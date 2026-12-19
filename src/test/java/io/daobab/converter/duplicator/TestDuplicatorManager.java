package io.daobab.converter.duplicator;

import io.daobab.creation.EntityCreator;
import io.daobab.test.dao.table.Actor;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.sql.Timestamp;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;

class TestDuplicatorManager {

    /**
     * The duplication used to be kept per entity instance: every cloned entity added an entry (holding the entity)
     * to the shared manager, which never let it go.
     */
    @Test
    void cloningKeepsOneDuplicationPerEntityClass() throws Exception {
        for (int i = 0; i < 50; i++) {
            Actor actor = new Actor().setActorId(i).setFirstName("A" + i);
            Actor clone = EntityCreator.cloneEntity(actor);
            assertEquals(actor.getFirstName(), clone.getFirstName());
        }

        Field field = DuplicatorManager.class.getDeclaredField("entityDuplications");
        field.setAccessible(true);
        Map<?, ?> duplications = (Map<?, ?>) field.get(DuplicatorManager.INSTANCE);
        assertEquals(1, duplications.keySet().stream().filter(Actor.class::equals).count());
        assertEquals(0, duplications.keySet().stream().filter(Actor.class::isInstance).count());
    }

    /**
     * {@code new Timestamp(getTime())} kept the milliseconds only.
     */
    @Test
    void aClonedTimestampKeepsItsNanos() {
        Timestamp timestamp = Timestamp.valueOf("2024-01-02 03:04:05.123456789");
        Actor actor = new Actor().setActorId(1).setLastUpdate(timestamp);

        Actor clone = EntityCreator.cloneEntity(actor);

        assertNotSame(timestamp, clone.getLastUpdate());
        assertEquals(123456789, clone.getLastUpdate().getNanos());
    }
}
