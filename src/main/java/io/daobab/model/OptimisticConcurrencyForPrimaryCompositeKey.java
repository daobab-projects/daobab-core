package io.daobab.model;

import io.daobab.error.DaobabException;
import io.daobab.error.MandatoryEntity;
import io.daobab.error.MandatoryTargetException;
import io.daobab.parser.ParserGeneral;
import io.daobab.target.database.QueryTarget;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.util.Date;

/**
 * Optimistic concurrency for an entity with a {@link PrimaryCompositeKey} - the composite-key counterpart of
 * {@link OptimisticConcurrencyForPrimaryKey}. {@link #handleOCC} bumps the {@link #getOCCColumn() version column}
 * of the entity. The {@code PrimaryCompositeKey.update} methods call it automatically when the entity implements this
 * interface, and they put the version the entity was loaded with into the WHERE of the update: an update which
 * changes no row fails with a concurrency error, as the row was changed (or deleted) since the entity was loaded.
 *
 * @param <E> the entity type (a {@link PrimaryCompositeKey})
 * @param <F> the version column type
 * @param <R> the relation type
 * @param <K> the composite key type
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
@SuppressWarnings({"unchecked", "rawtypes"})
public interface OptimisticConcurrencyForPrimaryCompositeKey<E extends PrimaryCompositeKey<E, K>, F, R extends RelatedTo, K extends Composite> extends OptimisticConcurrencyIndicator<E>, ParserGeneral {

    /**
     * Returns the entity with the next version set. Nothing is read from the database: a concurrent change is
     * detected by the update itself, which requires the version the entity was loaded with.
     *
     * @throws DaobabException when the version column is neither a number nor a date
     */
    @Override
    default E handleOCC(QueryTarget target, E entityToUpdate) {
        if (target == null) throw new MandatoryTargetException();
        if (entityToUpdate == null) throw new MandatoryEntity();
        //the version the entity was loaded with: the update requires it in its WHERE, so the selects which checked
        //for a newer version and read the current one (leaving a window before the update) are not needed
        F cellval = getOCCColumn().getValue((R) entityToUpdate);

        Object val;

        Class<?> occFieldClass = getOCCColumn().getFieldClass();

        if (BigDecimal.class.isAssignableFrom(occFieldClass)) {
            if (cellval == null) {
                val = BigDecimal.ZERO;
            } else {
                BigDecimal bd = (BigDecimal) cellval;
                val = bd.add(BigDecimal.ONE);
            }

        } else if (Long.class.isAssignableFrom(occFieldClass)) {
            if (cellval == null) {
                val = 0L;
            } else {
                Long bd = (Long) cellval;
                val = bd + 1;
            }

        } else if (Integer.class.isAssignableFrom(occFieldClass)) {
            if (cellval == null) {
                val = 0;
            } else {
                Integer bd = (Integer) cellval;
                val = bd + 1;
            }

        } else if (Double.class.isAssignableFrom(occFieldClass)) {
            if (cellval == null) {
                val = 0D;
            } else {
                Double bd = (Double) cellval;
                val = bd + 1;
            }

            //the java.sql types are subclasses of java.util.Date, so they have to be matched before it
        } else if (Timestamp.class.isAssignableFrom(occFieldClass)) {
            val = toCurrentTimestampTimeZoneDefault();
        } else if (java.sql.Date.class.isAssignableFrom(occFieldClass)) {
            val = toCurrentDateSQL();
        } else if (Date.class.isAssignableFrom(occFieldClass)) {
            val = new Date();
        } else {
            throw new DaobabException("Optimistic Concurrency Control Exception for Entity " + target.getEntityName(entityToUpdate.entityClass()) + " pointed OCC column has to be either Number or Date related type ");
        }
        return (E) getOCCColumn().setValue((R) entityToUpdate, (F) val);
    }

    /**
     * The version (optimistic-concurrency) column.
     */
    Column<E, F, R> getOCCColumn();

}
