package io.daobab.target.database.query;

import io.daobab.error.MandatoryTargetException;
import io.daobab.model.Column;
import io.daobab.model.Entity;
import io.daobab.query.base.QueryType;
import io.daobab.target.database.QueryTarget;
import io.daobab.transaction.Propagation;

import java.util.Collections;
import java.util.Map;


/**
 * A {@code DELETE} statement; nothing is sent until {@link #execute()}. A where clause is required - a delete
 * without one is refused rather than applied to the whole table.
 *
 * @param <E> the entity whose rows are deleted
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public final class DataBaseQueryDelete<E extends Entity> extends DataBaseQueryBase<E, DataBaseQueryDelete<E>> {

    private E entity;

    @SuppressWarnings("unused")
    private DataBaseQueryDelete() {
    }

    public DataBaseQueryDelete(QueryTarget target, Map<String, Object> remote) {
        fromRemote(target, remote);
    }

    public DataBaseQueryDelete(QueryTarget target, E entity) {
        init(target, entity);
        setEntity(entity);
    }

    public DataBaseQueryDelete(QueryTarget target, Column<E, ?, ?> column) {
        if (column == null) throw new MandatoryTargetException();
        init(target, target.getEntityName(column.entityClass()));
        setFields(Collections.singletonList(getInfoColumn(column)));
    }

    /**
     * Runs the delete, in a transaction of its own when {@code transaction} is {@code true}.
     *
     * @return the number of deleted rows
     */
    public int execute(boolean transaction) {
        return getTarget().delete(this, transaction);
    }

    /** Runs the delete under the given {@link Propagation}; returns the number of deleted rows. */
    public int execute(Propagation propagation) {
        return getTarget().delete(this, propagation);
    }

    /** Runs the delete ({@link Propagation#REQUIRED}); returns the number of deleted rows. */
    public int execute() {
        return getTarget().delete(this, Propagation.REQUIRED);
    }

    public E getEntity() {
        return entity;
    }

    public void setEntity(E entity) {
        this.entity = entity;
    }

    @Override
    public QueryType getQueryType() {
        return QueryType.ENTITY;
    }

}
