package io.daobab.target.buffer.query;

import io.daobab.error.DaobabException;
import io.daobab.error.MandatoryQuery;
import io.daobab.generator.DictRemoteKey;
import io.daobab.model.*;
import io.daobab.query.base.Query;
import io.daobab.query.base.QueryType;
import io.daobab.statement.condition.SetFields;
import io.daobab.target.buffer.BufferQueryTarget;
import io.daobab.transaction.Propagation;

import java.util.LinkedList;
import java.util.Map;

import static io.daobab.model.IdGeneratorType.*;


/**
 * An insert into an in-memory target; nothing changes until {@link #execute()}.
 *
 * @param <E> the inserted entity
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public final class BufferQueryInsert<E extends Entity> extends BufferQueryBase<E, BufferQueryInsert<E>> {

    private SetFields setFields;
    private String sequenceName;
    private Object pkNo;
    private IdGeneratorType dictIdGenerator;
    private String pkColumnName;
    private boolean pkResolved = false;
    private E entity;

    @SuppressWarnings("unused")
    private BufferQueryInsert() {
    }

    public BufferQueryInsert(BufferQueryTarget target, Map<String, Object> remote) {
        fromRemote(target, remote);
    }

    @SuppressWarnings("rawtypes")
    public BufferQueryInsert(BufferQueryTarget target, E entity) {

        init(target, entity);
        setEntity(entity);
        setFields(new LinkedList<>());

        SetFields sd = new SetFields();
        entity.beforeInsert(target);
        boolean entityIsPk = entity instanceof PrimaryKey;
        IdGeneratorType idgeneratorType = null;
        if (entityIsPk) {
            @SuppressWarnings("unchecked")
            PrimaryKey<E, Object, RelatedTo> pk = (PrimaryKey<E, Object, RelatedTo>) entity;

            idgeneratorType = pk.getIdGeneratorType();
            if (SEQUENCE.equals(idgeneratorType)) {
                setSequenceName(pk.getSequenceName());
            } else if (GENERATOR.equals(idgeneratorType) && pk.getId() == null) {
                //an entity is immutable: the one with the generated key is the entity of the insert
                entity = (E) pk.colID().setValue((RelatedTo) entity, target.getPrimaryKeyGenerator(pk).generateId(target));
                setEntity(entity);
            }

            setIdGenerator(idgeneratorType);
            setPkColumnName(pk.colID().getColumnName());
            setPkResolved(true);

            if (SEQUENCE.equals(idgeneratorType)) {
                Column pkcol = pk.colID();
                getFields().add(getInfoColumn(pkcol));
                sd.setValue(pkcol, 0L);
            }
        }


        for (TableColumn tableColumn : entity.columns()) {
            Column column = tableColumn.getColumn();
            @SuppressWarnings("unchecked")
            Object value = ((Column<E, Object, RelatedTo>) column).getValueOf((RelatedTo) entity);

            // no PK column into SEQUENCE,AUTO_INCREMENT
            if (entityIsPk && ((PrimaryKey) entity).colID().equals(column) && (SEQUENCE.equals(idgeneratorType) || AUTO_INCREMENT.equals(idgeneratorType))) {
                continue;
            }
            getFields().add(getInfoColumn(column));
            sd.setValue(column, value);
        }
        set(sd);
    }

    public BufferQueryInsert<E> select(Query<?, ?, ?> query) {
        if (query == null) {
            throw new MandatoryQuery();
        }

        if ((!(query instanceof BufferQueryEntity)) && (!(query instanceof BufferQueryPlate)) && (!(query instanceof BufferQueryField))) {
            throw new DaobabException("Insert and Select operation is allowed only for entities, plates or a single field");
        }

        if (!getTarget().equals(query.getTarget())) {
            throw new DaobabException("Insert and select queries must have the same target.");
        }

        return this;
    }

    public SetFields getSetFields() {
        return setFields;
    }

    public BufferQueryInsert<E> set(SetFields setFields) {
        this.setFields = setFields;
        return this;
    }

    /**
     * Runs the insert, in a transaction of its own when {@code transaction} is {@code true}.
     *
     * @return the inserted entity, carrying the generated primary key (if any)
     */
    public E execute(boolean transaction) {
        return getTarget().insert(this, transaction);
    }

    /** Runs the insert under the given {@link Propagation}. */
    public E execute(Propagation propagation) {
        return getTarget().insert(this, propagation);
    }

    /** Runs the insert; returns the inserted entity, carrying the generated primary key (if any). */
    public E execute() {
        return getTarget().insert(this, Propagation.REQUIRED);
    }

    @SuppressWarnings("rawtypes")
    public <F, R extends RelatedTo> BufferQueryInsert<E> set(Column<E, F, R> key, R value) {
        set(new SetFields().setValue(key, value));
        return this;
    }


    public String getSequenceName() {
        return sequenceName;
    }

    public void setSequenceName(String sequenceName) {
        this.sequenceName = sequenceName;
    }

    public IdGeneratorType getDictIdGenerator() {
        return dictIdGenerator;
    }

    public void setIdGenerator(IdGeneratorType dictIdGenerator) {
        this.dictIdGenerator = dictIdGenerator;
    }

    public boolean isPkResolved() {
        return pkResolved;
    }

    public void setPkResolved(boolean pkResolved) {
        this.pkResolved = pkResolved;
    }

    public String getPkColumnName() {
        return pkColumnName;
    }

    public void setPkColumnName(String pkColumnName) {
        this.pkColumnName = pkColumnName;
    }

    public Object getPkNo() {
        return pkNo;
    }

    public void setPkNo(Object pkNo) {
        this.pkNo = pkNo;
    }

    public E getEntity() {
        return entity;
    }

    public void setEntity(E entity) {
        this.entity = entity;
    }

    @SuppressWarnings("unchecked")
    @Override
    public void fromRemote(BufferQueryTarget target, Map<String, Object> rv) {
        super.fromRemote(target, rv);
        Object remoteSequenceName = rv.get(DictRemoteKey.SEQUENCE_NAME);
        Object remotePkNo = rv.get(DictRemoteKey.PK_NO);
        Object remoteDictIdGenerator = rv.get(DictRemoteKey.ID_GENERATOR);
        Object remotePkColumnName = rv.get(DictRemoteKey.PK_COLUMN_NAME);
        Object remoteEntity = rv.get(DictRemoteKey.ENTITY);
        Object remoteSetFields = rv.get(DictRemoteKey.SET_FIELDS);
        if (sequenceName != null) {
            setSequenceName((String) remoteSequenceName);
        }
        if (remotePkNo != null) {
            setPkNo(remotePkNo);
        }
        if (remoteDictIdGenerator != null) {
            this.dictIdGenerator = (IdGeneratorType) remoteDictIdGenerator;
        }
        if (remotePkColumnName != null) {
            setPkColumnName((String) remotePkColumnName);
        }
        if (remoteEntity != null) {
            setEntity((E) remoteEntity);
        }
        if (remoteSetFields != null) {
            this.set((SetFields) remoteSetFields);
        }
    }

    @Override
    public Map<String, Object> toRemote(boolean singleResult) {
        Map<String, Object> rv = super.toRemote(singleResult);
        if (sequenceName != null) rv.put(DictRemoteKey.SEQUENCE_NAME, sequenceName);
        if (pkNo != null) rv.put(DictRemoteKey.PK_NO, pkNo);
        if (dictIdGenerator != null) rv.put(DictRemoteKey.ID_GENERATOR, dictIdGenerator);
        if (pkColumnName != null) rv.put(DictRemoteKey.PK_COLUMN_NAME, pkColumnName);
//		if (pkResolved==true)rv.put(DictRemoteKey.ENTITY_NAME,pkResolved);
        if (entity != null) rv.put(DictRemoteKey.ENTITY, entity);
        if (setFields != null) rv.put(DictRemoteKey.SET_FIELDS, setFields);
        return rv;
    }

    @Override
    public QueryType getQueryType() {
        return QueryType.ENTITY;
    }

}
