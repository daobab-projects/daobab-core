package io.daobab.model;

import io.daobab.creation.ColumnCreator;
import io.daobab.error.DaobabException;
import io.daobab.error.MandatoryEntity;
import io.daobab.error.MandatoryTargetException;
import io.daobab.target.database.MockDataBase;
import io.daobab.target.database.query.DataBaseQueryEntity;
import io.daobab.target.database.query.DataBaseQueryField;
import io.daobab.test.dao.table.Actor;
import io.daobab.test.dao.table.VersionedComposite;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Version bumping of {@link OptimisticConcurrencyForPrimaryKey#handleOCC}: it first looks for a row carrying a
 * version greater than the one the entity was loaded with (a concurrent change), then reads the version stored
 * now and writes the next one onto the entity - a number incremented by one, or the current moment for a
 * temporal column.
 * <p>
 * The type dispatch used to test assignability the wrong way round ({@code fieldClass.isAssignableFrom(Long)}
 * instead of {@code Long.isAssignableFrom(fieldClass)}), which matters most for the temporal types, because
 * {@code java.sql.Timestamp} and {@code java.sql.Date} both extend {@code java.util.Date}: a
 * {@code java.util.Date} column was answered with a {@code Timestamp}. The order of the branches matters for the
 * same reason and is pinned here - the exact runtime class of the new version is asserted, not just its shape.
 * <p>
 * The two reads {@code handleOCC} performs are stubbed, so no database is involved.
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
    void aVersionMissingFromTheRowStartsOver() {
        //the row carries no version yet, so the new one starts at zero rather than blowing up on a null
        assertEquals(BigDecimal.ZERO, bumped(BigDecimal.class, new BigDecimal("5"), null));
        assertEquals(0L, bumped(Long.class, 5L, null));
        assertEquals(0, bumped(Integer.class, 5, null));
        assertEquals(0D, bumped(Double.class, 5D, null));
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
    void aNewerVersionInTheRowIsAConcurrencyError() {
        Actor template = new Actor().setActorId(1);
        Column<Actor, Long, Actor> versionColumn = versionColumn(template, Long.class);
        Actor actor = versionColumn.setValue(template, 5L);
        OptimisticConcurrencyForPrimaryKey<Actor, Long, Actor> occ = () -> versionColumn;

        //the probe finds a row whose version is greater than the one this entity was loaded with
        OccTarget target = new OccTarget(versionColumn, 5L, new Actor().setActorId(1));

        DaobabException thrown = assertThrows(DaobabException.class, () -> occ.handleOCC(target, actor));
        assertTrue(thrown.getMessage().contains("Optimistic Concurrency Error"), thrown.getMessage());
    }

    @Test
    void aMissingTargetOrEntityIsRejected() {
        Actor template = new Actor().setActorId(1);
        Column<Actor, Long, Actor> versionColumn = versionColumn(template, Long.class);
        Actor actor = versionColumn.setValue(template, 5L);
        OptimisticConcurrencyForPrimaryKey<Actor, Long, Actor> occ = () -> versionColumn;

        assertThrows(MandatoryTargetException.class, () -> occ.handleOCC(null, actor));
        assertThrows(MandatoryEntity.class, () -> occ.handleOCC(new OccTarget(versionColumn, 1L, null), null));
    }

    // ---------------------------------------------------------------- a composite primary key

    @Test
    void aCompositeKeyVersionIsIncremented() {
        //this whole path used to be dead: the version was read off the null the concurrency probe had just
        //returned, so handleOCC threw AttemptToReadFromNullEntityException on every composite keyed update
        assertEquals(6L, compositeBumped(5L, 5L, null));
    }

    @Test
    void aCompositeKeyVersionComesFromTheRowNotFromTheEntity() {
        //the entity was loaded when the version was 5, the row now holds 41
        assertEquals(42L, compositeBumped(5L, 41L, null));
    }

    @Test
    void aCompositeKeyVersionMissingFromTheRowStartsOver() {
        assertEquals(0L, compositeBumped(5L, null, null));
    }

    @Test
    void aNewerVersionInACompositeKeyedRowIsAConcurrencyError() {
        DaobabException thrown = assertThrows(DaobabException.class,
                () -> compositeBumped(5L, 5L, new VersionedComposite().setEventId(1).setSeatNo(2)));
        assertTrue(thrown.getMessage().contains("Optimistic Concurrency Error"), thrown.getMessage());
    }

    @Test
    void aCompositeKeyRejectsAMissingTargetOrEntity() {
        VersionedComposite entity = compositeEntity(5L);
        Column<VersionedComposite, Long, VersionedComposite> versionColumn = entity.colVersion();
        OptimisticConcurrencyForPrimaryCompositeKey<VersionedComposite, Long, VersionedComposite, VersionedComposite> occ =
                () -> versionColumn;

        assertThrows(MandatoryTargetException.class, () -> occ.handleOCC(null, entity));
        assertThrows(MandatoryEntity.class, () -> occ.handleOCC(new OccTarget(versionColumn, 1L, null), null));
    }

    // ---------------------------------------------------------------- fixture

    /** The entity carries the same version the row does - the ordinary case. */
    private static <F> Object bumped(Class<F> versionType, F version) {
        return bumped(versionType, version, version);
    }

    /**
     * Runs {@code handleOCC} for a version column of the given type and returns the version it wrote onto the
     * entity. The column is built with {@link ColumnCreator}, so no column interface has to exist for every type
     * under test.
     *
     * @param versionInEntity the version the entity was loaded with; it feeds the concurrent-change probe, so it
     *                        has to be present
     * @param versionInRow    the version currently stored in the row, which the new one is derived from
     */
    private static <F> Object bumped(Class<F> versionType, F versionInEntity, F versionInRow) {
        Actor template = new Actor().setActorId(1);
        Column<Actor, F, Actor> versionColumn = versionColumn(template, versionType);
        Actor actor = versionColumn.setValue(template, versionInEntity);
        OptimisticConcurrencyForPrimaryKey<Actor, F, Actor> occ = () -> versionColumn;

        Actor updated = occ.handleOCC(new OccTarget(versionColumn, versionInRow, null), actor);

        return updated.readParam(VERSION);
    }

    private static <F> Column<Actor, F, Actor> versionColumn(Actor actor, Class<F> versionType) {
        return ColumnCreator.createColumn(VERSION, "VERSION", actor, versionType);
    }

    private static VersionedComposite compositeEntity(Long versionInEntity) {
        return new VersionedComposite().setEventId(1).setSeatNo(2).setVersion(versionInEntity);
    }

    /**
     * The composite key counterpart of {@link #bumped}: runs {@code handleOCC} of
     * {@link OptimisticConcurrencyForPrimaryCompositeKey} and returns the version it wrote onto the entity.
     */
    private static Object compositeBumped(Long versionInEntity, Long versionInRow, VersionedComposite rowWithANewerVersion) {
        VersionedComposite entity = compositeEntity(versionInEntity);
        Column<VersionedComposite, Long, VersionedComposite> versionColumn = entity.colVersion();
        OptimisticConcurrencyForPrimaryCompositeKey<VersionedComposite, Long, VersionedComposite, VersionedComposite> occ =
                () -> versionColumn;

        VersionedComposite updated = occ.handleOCC(new OccTarget(versionColumn, versionInRow, rowWithANewerVersion), entity);

        return updated.getVersion();
    }

    /**
     * Answers the two reads {@code handleOCC} makes: the probe for a row carrying a newer version (which selects
     * the primary key) and the read of the version stored now (which selects the version column).
     */
    private static final class OccTarget extends MockDataBase {

        private final Column<?, ?, ?> versionColumn;
        private final Object versionInRow;
        private final Object rowWithANewerVersion;

        private OccTarget(Column<?, ?, ?> versionColumn, Object versionInRow, Object rowWithANewerVersion) {
            this.versionColumn = versionColumn;
            this.versionInRow = versionInRow;
            this.rowWithANewerVersion = rowWithANewerVersion;
        }

        /**
         * A synthesized version column is not among the entity's declared columns, and a query can only select a
         * column the target knows about. An entity that declares its own version column needs nothing added.
         */
        @Override
        public List<TableColumn> getColumnsForTable(ColumnsProvider entity) {
            List<TableColumn> rv = new ArrayList<>(entity.columns());
            if (rv.stream().noneMatch(tableColumn -> tableColumn.getColumn().equalsColumn(versionColumn))) {
                rv.add(new TableColumn(versionColumn));
            }
            return rv;
        }

        /**
         * The composite key probes for a concurrent change by reading a whole entity, where the single column key
         * reads just the key column.
         */
        @SuppressWarnings("unchecked")
        @Override
        public <E extends Entity> E readEntity(DataBaseQueryEntity<E> query) {
            return (E) rowWithANewerVersion;
        }

        @SuppressWarnings("unchecked")
        @Override
        public <E extends Entity, F> F readField(DataBaseQueryField<E, F> query) {
            String selected = query.getFields().getFirst().getColumn().getFieldName();
            return (F) (VERSION.equals(selected) ? versionInRow : rowWithANewerVersion);
        }
    }
}
