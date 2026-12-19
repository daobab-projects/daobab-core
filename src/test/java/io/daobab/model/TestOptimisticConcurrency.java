package io.daobab.model;

import io.daobab.creation.ColumnCreator;
import io.daobab.error.DaobabException;
import io.daobab.error.MandatoryEntity;
import io.daobab.error.MandatoryTargetException;
import io.daobab.statement.condition.Operator;
import io.daobab.statement.condition.SetFields;
import io.daobab.statement.where.base.Where;
import io.daobab.target.database.MockDataBase;
import io.daobab.target.database.query.DataBaseQueryEntity;
import io.daobab.target.database.query.DataBaseQueryField;
import io.daobab.target.database.query.DataBaseQueryUpdate;
import io.daobab.test.dao.table.Actor;
import io.daobab.test.dao.table.VersionedComposite;
import io.daobab.transaction.Propagation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.Date;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Optimistic concurrency: {@link OptimisticConcurrencyForPrimaryKey#handleOCC} writes the next version onto the
 * entity - a number incremented by one (zero when there is none yet), or the current moment for a temporal column -
 * and the {@code update} methods require the version the entity was loaded with in their WHERE, so an update which
 * changes no row is a concurrency error.
 * <p>
 * {@code handleOCC} used to check for a newer version and read the current one with two selects made before the
 * update, which left a window for another writer; it reads nothing now, and every target here fails on a read.
 * <p>
 * The type dispatch used to test assignability the wrong way round ({@code fieldClass.isAssignableFrom(Long)}
 * instead of {@code Long.isAssignableFrom(fieldClass)}), which matters most for the temporal types, because
 * {@code java.sql.Timestamp} and {@code java.sql.Date} both extend {@code java.util.Date}: a
 * {@code java.util.Date} column was answered with a {@code Timestamp}. The order of the branches matters for the
 * same reason and is pinned here - the exact runtime class of the new version is asserted, not just its shape.
 */
class TestOptimisticConcurrency {

    private static final String VERSION = "Version";

    // ---------------------------------------------------------------- numbers

    @Test
    void aBigDecimalVersionIsIncremented() {
        assertEquals(new BigDecimal("6"), bumped(BigDecimal.class, new BigDecimal("5")));
    }

    @Test
    void aLongVersionIsIncremented() {
        assertEquals(6L, bumped(Long.class, 5L));
    }

    @Test
    void anIntegerVersionIsIncremented() {
        assertEquals(6, bumped(Integer.class, 5));
    }

    @Test
    void aDoubleVersionIsIncremented() {
        assertEquals(6D, bumped(Double.class, 5D));
    }

    @Test
    void aMissingVersionStartsAtZero() {
        //the entity (and so the row) carries no version yet, so the first one is zero rather than a null blowing up
        assertEquals(BigDecimal.ZERO, bumped(BigDecimal.class, null));
        assertEquals(0L, bumped(Long.class, null));
        assertEquals(0, bumped(Integer.class, null));
        assertEquals(0D, bumped(Double.class, null));
    }

    // ---------------------------------------------------------------- the temporal types, and their order

    @Test
    void aTimestampVersionBecomesTheCurrentTimestamp() {
        Object version = bumped(Timestamp.class, Timestamp.valueOf("2020-01-01 10:00:00"));

        assertNotNull(version);
        assertEquals(Timestamp.class, version.getClass());
    }

    @Test
    void anSqlDateVersionBecomesTheCurrentSqlDate() {
        //java.sql.Date extends java.util.Date, so it has to be matched before it - answering this column with a
        //java.util.Date breaks the moment anybody reads the column back as a java.sql.Date
        Object version = bumped(java.sql.Date.class, java.sql.Date.valueOf("2020-01-01"));

        assertNotNull(version);
        assertEquals(java.sql.Date.class, version.getClass());
    }

    @Test
    void aUtilDateVersionBecomesTheCurrentUtilDate() {
        //this one used to be answered with a Timestamp
        Object version = bumped(Date.class, new Date(0));

        assertNotNull(version);
        assertEquals(Date.class, version.getClass());
    }

    @Test
    void aTemporalVersionMovesForward() {
        Timestamp before = Timestamp.valueOf("2020-01-01 10:00:00");
        Timestamp version = (Timestamp) bumped(Timestamp.class, before);

        assertTrue(version.after(before), version + " is not after " + before);
    }

    // ---------------------------------------------------------------- rejections

    @Test
    void aVersionColumnOfAnUnsupportedTypeIsRejected() {
        DaobabException thrown = assertThrows(DaobabException.class, () -> bumped(String.class, "5"));
        assertTrue(thrown.getMessage().contains("Number or Date"), thrown.getMessage());
    }

    @Test
    void aMissingTargetOrEntityIsRejected() {
        Actor template = new Actor().setActorId(1);
        Column<Actor, Long, Actor> versionColumn = versionColumn(template, Long.class);
        Actor actor = versionColumn.setValue(template, 5L);
        OptimisticConcurrencyForPrimaryKey<Actor, Long, Actor> occ = () -> versionColumn;

        assertThrows(MandatoryTargetException.class, () -> occ.handleOCC(null, actor));
        assertThrows(MandatoryEntity.class, () -> occ.handleOCC(new ReadRefusingTarget(), null));
    }

    // ---------------------------------------------------------------- a composite primary key

    @Test
    void aCompositeKeyVersionIsIncremented() {
        //this whole path used to be dead: the version was read off the null the concurrency probe had just
        //returned, so handleOCC threw AttemptToReadFromNullEntityException on every composite keyed update
        assertEquals(6L, compositeBumped(5L));
    }

    @Test
    void aMissingCompositeKeyVersionStartsAtZero() {
        assertEquals(0L, compositeBumped(null));
    }

    @Test
    void aCompositeKeyRejectsAMissingTargetOrEntity() {
        VersionedComposite entity = compositeEntity(5L);
        Column<VersionedComposite, Long, VersionedComposite> versionColumn = entity.colVersion();
        OptimisticConcurrencyForPrimaryCompositeKey<VersionedComposite, Long, VersionedComposite, VersionedComposite> occ =
                () -> versionColumn;

        assertThrows(MandatoryTargetException.class, () -> occ.handleOCC(null, entity));
        assertThrows(MandatoryEntity.class, () -> occ.handleOCC(new ReadRefusingTarget(), null));
    }

    // ---------------------------------------------------------------- update() writes the bumped version

    /**
     * Entities are immutable, so the version {@code handleOCC} bumps exists only on the instance it returns. The
     * {@code update} methods used to drop that instance and write (and return) the original one, so the row kept
     * its version for ever and a concurrent change was never detected.
     */
    @Test
    void anUpdateWritesAndReturnsTheBumpedVersion() {
        VersionedSeat seat = new VersionedSeat().setVersion(5L);
        UpdateCapturingTarget target = new UpdateCapturingTarget();

        VersionedComposite updated = seat.update(target, seat.colSeatNo());

        assertEquals(6L, updated.getVersion());
        assertEquals(6L, target.writtenValueOf(VERSION));
    }

    @Test
    void anUpdateWithAPropagationAddsTheVersionColumn() {
        //used to throw ArrayIndexOutOfBoundsException: the version column was put one slot past the array end
        VersionedSeat seat = new VersionedSeat().setVersion(5L);
        UpdateCapturingTarget target = new UpdateCapturingTarget();

        VersionedComposite updated = seat.update(target, Propagation.REQUIRED, seat.colSeatNo());

        assertEquals(6L, updated.getVersion());
        assertEquals(6L, target.writtenValueOf(VERSION));
    }

    @Test
    void anUpdateWithATransactionFlagAddsTheVersionColumn() {
        VersionedSeat seat = new VersionedSeat().setVersion(5L);
        UpdateCapturingTarget target = new UpdateCapturingTarget();

        VersionedComposite updated = seat.update(target, false, seat.colSeatNo());

        assertEquals(6L, updated.getVersion());
        assertEquals(6L, target.writtenValueOf(VERSION));
    }

    // ---------------------------------------------------------------- update() requires the loaded version

    /**
     * The update used to be keyed by the primary key alone, after a select had checked the version: another writer
     * could change the row in between, and that change was overwritten. The update now requires the version the
     * entity was loaded with, and one which changes no row is a concurrency error.
     */
    @Test
    void anUpdateRequiresTheVersionTheEntityWasLoadedWith() {
        VersionedSeat seat = new VersionedSeat().setVersion(5L);
        UpdateCapturingTarget target = new UpdateCapturingTarget();

        seat.update(target, seat.colSeatNo());

        //the loaded version, not the bumped one it writes
        assertEquals(new Condition(Operator.EQ, 5L), target.conditionOn(VERSION));
        assertEquals(new Condition(Operator.EQ, 2), target.conditionOn("SeatNo"));
    }

    @Test
    void anUpdateWhichChangedNoRowIsAConcurrencyError() {
        VersionedSeat seat = new VersionedSeat().setVersion(5L);

        for (Executable update : List.<Executable>of(
                () -> seat.update(new UpdateCapturingTarget(0), seat.colSeatNo()),
                () -> seat.update(new UpdateCapturingTarget(0), Propagation.REQUIRED, seat.colSeatNo()),
                () -> seat.update(new UpdateCapturingTarget(0), false, seat.colSeatNo()),
                () -> seat.update(new UpdateCapturingTarget(0)))) {
            DaobabException thrown = assertThrows(DaobabException.class, update);
            assertTrue(thrown.getMessage().contains("Optimistic Concurrency Error"), thrown.getMessage());
        }
    }

    @Test
    void anUpdateOfARowWithoutAVersionRequiresItHasNoneYet() {
        //such an entity used to be refused outright: the select which probed for a newer version can't compare
        //with a null, so it threw ValueCanNotBeNullException
        VersionedSeat seat = new VersionedSeat();
        UpdateCapturingTarget target = new UpdateCapturingTarget();

        VersionedComposite updated = seat.update(target, seat.colSeatNo());

        assertEquals(0L, updated.getVersion());
        assertEquals(new Condition(Operator.IS_NULL, null), target.conditionOn(VERSION));
    }

    @Test
    void aPrimaryKeyUpdateRequiresTheVersionTheEntityWasLoadedWith() {
        VersionedActor actor = versionedActor(5L);
        UpdateCapturingTarget target = new UpdateCapturingTarget();

        Actor updated = actor.update(target, actor.colFirstName());

        assertEquals(6L, (Object) updated.readParam(VERSION));
        assertEquals(6L, target.writtenValueOf(VERSION));
        assertEquals(new Condition(Operator.EQ, 5L), target.conditionOn(VERSION));
        assertEquals(new Condition(Operator.EQ, 1), target.conditionOn("ActorId"));
    }

    @Test
    void aPrimaryKeyUpdateWhichChangedNoRowIsAConcurrencyError() {
        VersionedActor actor = versionedActor(5L);

        DaobabException thrown = assertThrows(DaobabException.class,
                () -> actor.update(new UpdateCapturingTarget(0), actor.colFirstName()));
        assertTrue(thrown.getMessage().contains("Optimistic Concurrency Error"), thrown.getMessage());
    }

    @Test
    void aPrimaryKeyUpdateOfARowWithoutAVersionRequiresItHasNoneYet() {
        VersionedActor actor = versionedActor(null);
        UpdateCapturingTarget target = new UpdateCapturingTarget();

        Actor updated = actor.update(target, actor.colFirstName());

        assertEquals(0L, (Object) updated.readParam(VERSION));
        assertEquals(new Condition(Operator.IS_NULL, null), target.conditionOn(VERSION));
    }

    @Test
    void anUpdateWithoutOptimisticConcurrencyMayChangeNoRow() {
        //only a versioned update treats "no row changed" as a conflict; a plain one keeps returning normally
        Actor actor = new Actor().setActorId(1).setFirstName("Jane");
        UpdateCapturingTarget target = new UpdateCapturingTarget(0);

        assertEquals(actor, actor.update(target, actor.colFirstName()));
        assertEquals(new Condition(Operator.EQ, 1), target.conditionOn("ActorId"));
    }

    // ---------------------------------------------------------------- fixture

    /** {@link Actor} with optimistic concurrency on a version column it does not declare itself. */
    @TableInformation(name = "ACTOR")
    public static final class VersionedActor extends Actor implements OptimisticConcurrencyForPrimaryKey<Actor, Long, Actor> {

        static final Column<Actor, Long, Actor> VERSION_COLUMN = ColumnCreator.createColumn(VERSION, "VERSION", new Actor(), Long.class);

        public VersionedActor() {
            super();
        }

        public VersionedActor(Map<String, Object> parameters) {
            super(parameters);
        }

        @Override
        public Column<Actor, Long, Actor> getOCCColumn() {
            return VERSION_COLUMN;
        }
    }

    private static VersionedActor versionedActor(Long version) {
        Actor loaded = new VersionedActor().setActorId(1).setFirstName("Jane");
        return (VersionedActor) VersionedActor.VERSION_COLUMN.setValue(loaded, version);
    }

    /** {@link VersionedComposite} with optimistic concurrency on its version column. */
    @TableInformation(name = "VERSIONED_COMPOSITE")
    public static final class VersionedSeat extends VersionedComposite
            implements OptimisticConcurrencyForPrimaryCompositeKey<VersionedComposite, Long, VersionedComposite, VersionedComposite> {

        public VersionedSeat() {
            super(Map.of("EventId", 1, "SeatNo", 2));
        }

        public VersionedSeat(Map<String, Object> parameters) {
            super(parameters);
        }

        @Override
        public VersionedSeat setVersion(Long val) {
            return (VersionedSeat) super.setVersion(val);
        }

        @Override
        public Column<VersionedComposite, Long, VersionedComposite> getOCCColumn() {
            return colVersion();
        }
    }

    /** A condition of a WHERE: the operator and the value it compares with ({@code null} for IS NULL). */
    private record Condition(Operator relation, Object value) {
    }

    /**
     * A {@link ReadRefusingTarget} which records the values the update would write, and its WHERE, instead of running
     * it, answering with the given number of changed rows.
     */
    private static final class UpdateCapturingTarget extends ReadRefusingTarget {

        private final int rowsChanged;
        private SetFields written;
        private Where where;

        private UpdateCapturingTarget() {
            this(1);
        }

        private UpdateCapturingTarget(int rowsChanged) {
            this.rowsChanged = rowsChanged;
        }

        @Override
        public <E extends Entity> int update(DataBaseQueryUpdate<E> query, Propagation propagation) {
            written = query.getSetFields();
            where = query.getWhereWrapper();
            return rowsChanged;
        }

        @Override
        public <E extends Entity> int update(DataBaseQueryUpdate<E> query, boolean transaction) {
            written = query.getSetFields();
            where = query.getWhereWrapper();
            return rowsChanged;
        }

        /** The condition the WHERE puts on the field, looked up in the nested groups as well. */
        private Condition conditionOn(String fieldName) {
            Condition condition = conditionOn(where, fieldName);
            if (condition == null) {
                throw new AssertionError(fieldName + " is not in the WHERE");
            }
            return condition;
        }

        private static Condition conditionOn(Where where, String fieldName) {
            for (int i = 1; i < where.getCounter(); i++) {
                Object value = where.getValueForPointer(i);
                if (value instanceof Where inner) {
                    Condition found = conditionOn(inner, fieldName);
                    if (found != null) {
                        return found;
                    }
                } else if (where.getKeyForPointer(i) != null && fieldName.equals(where.getKeyForPointer(i).getFieldName())) {
                    return new Condition(where.getRelationForPointer(i), value);
                }
            }
            return null;
        }

        private Object writtenValueOf(String fieldName) {
            for (int i = 1; i < written.getCounter(); i++) {
                if (fieldName.equals(written.getFieldForPointer(i).getFieldName())) {
                    return written.getValueForPointer(i);
                }
            }
            throw new AssertionError(fieldName + " was not written");
        }
    }

    /**
     * Runs {@code handleOCC} for a version column of the given type and returns the version it wrote onto the
     * entity. The column is built with {@link ColumnCreator}, so no column interface has to exist for every type
     * under test.
     *
     * @param version the version the entity was loaded with
     */
    private static <F> Object bumped(Class<F> versionType, F version) {
        Actor template = new Actor().setActorId(1);
        Column<Actor, F, Actor> versionColumn = versionColumn(template, versionType);
        Actor actor = versionColumn.setValue(template, version);
        OptimisticConcurrencyForPrimaryKey<Actor, F, Actor> occ = () -> versionColumn;

        Actor updated = occ.handleOCC(new ReadRefusingTarget(), actor);

        return updated.readParam(VERSION);
    }

    private static <F> Column<Actor, F, Actor> versionColumn(Actor actor, Class<F> versionType) {
        return ColumnCreator.createColumn(VERSION, "VERSION", actor, versionType);
    }

    private static VersionedComposite compositeEntity(Long version) {
        return new VersionedComposite().setEventId(1).setSeatNo(2).setVersion(version);
    }

    /**
     * The composite key counterpart of {@link #bumped}: runs {@code handleOCC} of
     * {@link OptimisticConcurrencyForPrimaryCompositeKey} and returns the version it wrote onto the entity.
     */
    private static Object compositeBumped(Long version) {
        VersionedComposite entity = compositeEntity(version);
        Column<VersionedComposite, Long, VersionedComposite> versionColumn = entity.colVersion();
        OptimisticConcurrencyForPrimaryCompositeKey<VersionedComposite, Long, VersionedComposite, VersionedComposite> occ =
                () -> versionColumn;

        VersionedComposite updated = occ.handleOCC(new ReadRefusingTarget(), entity);

        return updated.getVersion();
    }

    /**
     * Fails on any read: {@code handleOCC} must not query the database - the version check belongs to the update.
     */
    private static class ReadRefusingTarget extends MockDataBase {

        @Override
        public <E extends Entity> E readEntity(DataBaseQueryEntity<E> query) {
            throw new AssertionError("an entity was read: " + query.getEntityName());
        }

        @Override
        public <E extends Entity, F> F readField(DataBaseQueryField<E, F> query) {
            throw new AssertionError("a field was read: " + query.getFields().getFirst().getColumn().getFieldName());
        }
    }
}
