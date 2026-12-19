package io.daobab.target.buffer.query;

import io.daobab.error.AtLeastOneColumnToUpdateIsRequired;
import io.daobab.error.MandatoryTargetException;
import io.daobab.model.*;
import io.daobab.parser.ParserGeneral;
import io.daobab.query.base.QueryType;
import io.daobab.statement.condition.SetFields;
import io.daobab.target.buffer.BufferQueryTarget;
import io.daobab.transaction.Propagation;

import java.util.Map;

import static io.daobab.statement.where.WhereAnd.and;


/**
 * An update of an in-memory target; nothing changes until {@link #execute()}.
 *
 * @param <E> the updated entity
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public final class BufferQueryUpdate<E extends Entity> extends BufferQueryBase<E, BufferQueryUpdate<E>> implements ParserGeneral {

    private SetFields setFields;
    private E entity;

    @SuppressWarnings("unused")
    private BufferQueryUpdate() {
    }

    public BufferQueryUpdate(BufferQueryTarget target, Map<String, Object> remote) {
        fromRemote(target, remote);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    //This is for the whole object update
    public <E1 extends PrimaryKey<E, F, ?>, F> BufferQueryUpdate(BufferQueryTarget target, E1 entity) {
        if (target == null) throw new MandatoryTargetException();
        init(target, entity);

        SetFields sf = new SetFields();
        for (TableColumn tableColumn : entity.columns()) {
            Column column = tableColumn.getColumn();
            if (column.getColumnName().equals(entity.colID().getColumnName())) continue;
            //the value of the entity given, not of the instance the column was taken from: the columns come from
            //a cache filled by the first instance of the class, so the update used to write that one's values
            Object value = column.getValue((RelatedTo) entity);
            if (value == null) {
                sf.setNull(column);
            } else {
                sf.setValue((Column<?, Object, ?>) column, value);
            }
        }
        set(sf);
        where(and().equal(entity.colID(), entity.getId()));

        setEntity((E) entity);
    }

    public BufferQueryUpdate(BufferQueryTarget target, E entity, boolean something) {
        if (target == null) throw new MandatoryTargetException();
        init(target, entity);

        setEntity(entity);
    }

    @SuppressWarnings("unchecked")
    public BufferQueryUpdate(BufferQueryTarget target, SetFields setFields) {
        // getCounter() is the next free pointer and starts at 1, so an empty set is size() == 0.
        if (setFields == null || setFields.size() == 0) {
            throw new AtLeastOneColumnToUpdateIsRequired();
        }
        init(target, target.getEntityName(setFields.getFieldForPointer(1).entityClass()));
        //the entity class tells a target of several tables (MultiEntityTarget) whose entities to update
        setEntityClass(setFields.getFieldForPointer(1).entityClass());

        set(setFields);
        setEntity((E) setFields.getFieldForPointer(1).getInstance());
    }

    /**
     * Runs the update, in a transaction of its own when {@code transaction} is {@code true}.
     *
     * @return the number of updated rows
     */
    public Integer execute(boolean transaction) {
        return getTarget().update(this, transaction);
    }

    /** Runs the update under the given {@link Propagation}. */
    public Integer execute(Propagation propagation) {
        return getTarget().update(this, propagation);
    }

    /** Runs the update; returns the number of updated rows. */
    public Integer execute() {
        return getTarget().update(this, Propagation.REQUIRED);
    }

    public SetFields getSetFields() {
        return setFields;
    }

    public BufferQueryUpdate<E> set(SetFields setFields) {
        this.setFields = setFields;
        return this;
    }

    @SuppressWarnings("rawtypes")
    public <F, R extends RelatedTo> BufferQueryUpdate<E> set(Column<E, F, R> key, R value) {
        set(new SetFields().setValue(key, value));
        return this;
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
