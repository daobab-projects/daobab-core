package io.daobab.target.buffer.query;

import io.daobab.error.DaobabException;
import io.daobab.error.MandatoryTargetException;
import io.daobab.model.Column;
import io.daobab.model.Entity;
import io.daobab.query.base.QueryType;
import io.daobab.target.buffer.BufferQueryTarget;
import io.daobab.transaction.Propagation;

import java.util.Collections;
import java.util.Map;


/**
 * A delete from an in-memory target; nothing changes until {@link #execute()}.
 *
 * @param <E> the entity whose rows are deleted
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public final class BufferQueryDelete<E extends Entity> extends BufferQueryBase<E, BufferQueryDelete<E>> {

    private E entity;

    @SuppressWarnings("unused")
    private BufferQueryDelete() {
    }

    public BufferQueryDelete(BufferQueryTarget target, Map<String, Object> remote) {
        fromRemote(target, remote);
    }

    public BufferQueryDelete(BufferQueryTarget target, E entity) {
        init(target, entity);
        setEntity(entity);
    }

    public BufferQueryDelete(BufferQueryTarget target, Column<E, ?, ?> column) {
        if (column == null) throw new MandatoryTargetException();
        init(target, target.getEntityName(column.entityClass()));
        //a target of several tables finds the entities by their class
        setEntityClass(column.entityClass());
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

    /** Runs the delete under the given {@link Propagation}. */
    public int execute(Propagation propagation) {
        return getTarget().delete(this, propagation);
    }

    /** Runs the delete; returns the number of deleted rows. */
    public int execute() {
        return getTarget().delete(this, Propagation.REQUIRED);
    }

    public E getEntity() {
        return entity;
    }

    public void setEntity(E entity) {
        this.entity = entity;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public BufferQueryEntity<E> toSelect() {
        BufferQueryEntity<E> query;
        if (getEntity() == null) {
            if (getFields().isEmpty()) {
                throw new DaobabException("You cannot convert a delete query to a select query without an entity or column provided.");
            }
            query = new BufferQueryEntity<>(getTarget(), getFields().getFirst().getColumn());
        } else {
            query = new BufferQueryEntity<>(getTarget(), getEntity());
        }

        query.setWhereWrapper(getWhereWrapper());
        query.setJoins(getJoins());
        query.setLimit(getLimit());
        query.orderBy(getOrderBy());
        query.having(getHavingWrapper());
        query._groupBy = (getGroupBy());
        return query;
    }

    @Override
    public QueryType getQueryType() {
        return QueryType.ENTITY;
    }

}
