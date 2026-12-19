package io.daobab.target.database.query;

import io.daobab.error.DaobabException;
import io.daobab.error.MandatoryQuery;
import io.daobab.generator.DictRemoteKey;
import io.daobab.model.*;
import io.daobab.query.base.Query;
import io.daobab.query.base.QueryType;
import io.daobab.statement.condition.SetFields;
import io.daobab.target.database.QueryTarget;
import io.daobab.transaction.Propagation;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static io.daobab.model.IdGeneratorType.*;


/**
 * An {@code INSERT} (or {@code REPLACE}) statement; nothing is sent until {@link #execute()}.
 *
 * @param <E> the inserted entity
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public final class DataBaseQueryInsert<E extends Entity> extends DataBaseQueryBase<E, DataBaseQueryInsert<E>> {

    public static final int MODE_REPLACE = 1;
    private static final int MODE_INSERT = 0;

    private SetFields setFields;
    private String sequenceName;
    private Object pkNo;
    private IdGeneratorType dictIdGenerator;
    private String pkColumnName;
    private boolean pkResolved = false;
    private E entity;
    private Query<?, ?, ?> selectQuery;
    private int mode = MODE_INSERT;


    private SetFields onDuplicateKeyUpdate;
    private boolean updateRowOnDuplicate = false;

    @SuppressWarnings("unused")
    private DataBaseQueryInsert() {
    }


    public DataBaseQueryInsert(QueryTarget target, Map<String, Object> remote) {
        fromRemote(target, remote);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    public DataBaseQueryInsert(QueryTarget target, E entity) {

        init(target, entity);
        setEntity(entity);

        List<TableColumn> tableColumns = target.getColumnsForTable(entity);
        setFields(new ArrayList<>(tableColumns.size() + 1));

        SetFields sd = new SetFields();

        entity.beforeInsert(target);

        boolean entityIsPk = entity instanceof PrimaryKey;
        IdGeneratorType idgeneratorType = null;
        if (entityIsPk) {
            PrimaryKey<E, Object, RelatedTo> pk = (PrimaryKey<E, Object, RelatedTo>) entity;

            idgeneratorType = pk.getIdGeneratorType();
            if (SEQUENCE.equals(idgeneratorType)) {
                setSequenceName(pk.getSequenceName());
            } else if (GENERATOR.equals(idgeneratorType)) {
                entity = (E) pk.colID().setValue((RelatedTo) entity, target.getPrimaryKeyGenerator(pk).generateId(target));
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

        for (TableColumn tableColumn : tableColumns) {

            Column column = tableColumn.getColumn();

            Object value = ((Column<E, Object, RelatedTo>) column).getValueOf((RelatedTo) entity);

            // no PK column into SEQUENCE,AUTO_INCREMENT
            if (entityIsPk && ((PrimaryKey) entity).colID().equals(column) && (SEQUENCE.equals(idgeneratorType) || AUTO_INCREMENT.equals(idgeneratorType))) {
                continue;
            }
            getFields().add(tableColumn);
            sd.setValue(column, value);
        }
        set(sd);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    public DataBaseQueryInsert(QueryTarget target, Column<E, ?, ?>... columns) {

        if (columns == null || columns.length == 0) {
            throw new DaobabException("At least one column has to be specified");
        }

        E entity = columns[0].getInstance();
        init(target, entity);
        setEntity(entity);
        setFields(new ArrayList<>(columns.length + 1));

        SetFields sd = new SetFields();

        entity.beforeInsert(target);

        boolean entityIsPk = entity instanceof PrimaryKey;
        IdGeneratorType idgeneratorType = null;
        if (entityIsPk) {
            PrimaryKey<E, Object, RelatedTo> pk = (PrimaryKey<E, Object, RelatedTo>) entity;

            idgeneratorType = pk.getIdGeneratorType();
            if (SEQUENCE.equals(idgeneratorType)) {
                setSequenceName(pk.getSequenceName());
            } else if (GENERATOR.equals(idgeneratorType)) {
                entity = (E) pk.colID().setValue((RelatedTo) entity, target.getPrimaryKeyGenerator(pk).generateId(target));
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

        for (Column column : columns) {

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


    /** Turns this into {@code INSERT ... SELECT}: the rows come from the query, which must use the same target. */
    public DataBaseQueryInsert<E> select(Query<?, ?, ?> query) {
        if (query == null) {
            throw new MandatoryQuery();
        }

        if ((!(query instanceof DataBaseQueryEntity)) && (!(query instanceof DataBaseQueryPlate)) && (!(query instanceof DataBaseQueryField))) {
            throw new DaobabException("Insert and Select operation is allowed only for entities, plates or a single field");
        }

        if (!getTarget().equals(query.getTarget())) {
            throw new DaobabException("Insert and select queries must have the same target.");
        }

        setSelectQuery(query);
        return this;
    }

    public SetFields getSetFields() {
        return setFields;
    }

    /** Sets the inserted columns and values, replacing those set before. */
    public DataBaseQueryInsert<E> set(SetFields setFields) {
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

    /** Runs the insert ({@link Propagation#REQUIRED}); returns the entity with its generated key (if any). */
    public E execute() {
        return getTarget().insert(this, Propagation.REQUIRED);
    }

    @SuppressWarnings("rawtypes")
    public <F, R extends RelatedTo> DataBaseQueryInsert<E> set(Column<E, F, R> key, R value) {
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
    public void fromRemote(QueryTarget target, Map<String, Object> rv) {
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
        if (entity != null) rv.put(DictRemoteKey.ENTITY, entity);
        if (setFields != null) rv.put(DictRemoteKey.SET_FIELDS, setFields);
        return rv;
    }

    public Query<?, ?, ?> getSelectQuery() {
        return selectQuery;
    }

    public void setSelectQuery(Query<?, ?, ?> selectQuery) {
        this.selectQuery = selectQuery;
    }

    @Override
    public QueryType getQueryType() {
        return QueryType.ENTITY;
    }

    /** MySQL {@code ON DUPLICATE KEY UPDATE}: on a key collision the existing row gets these values instead. */
    public DataBaseQueryInsert<E> onDuplicateKeyUpdate(SetFields fields) {
        this.onDuplicateKeyUpdate = fields;
        this.updateRowOnDuplicate = false;
        return this;
    }

    /**
     * MySQL upsert: on a key collision the existing row is updated with the values being inserted. The key columns
     * are left as they are.
     */
    public DataBaseQueryInsert<E> orUpdateRow() {
        //an empty set rendered a bare "on duplicate key update" - invalid SQL. The assignments are taken from the
        //inserted values when the SQL is rendered, so a set(...) made after this call is followed too.
        this.onDuplicateKeyUpdate = null;
        this.updateRowOnDuplicate = true;
        return this;
    }


    /** The {@code ON DUPLICATE KEY UPDATE} assignments, or {@code null} when there are none. */
    public SetFields getOnDuplicateKeyUpdate() {
        return updateRowOnDuplicate ? insertedValuesWithoutKey() : onDuplicateKeyUpdate;
    }

    /** The inserted assignments, minus the key columns: what {@link #orUpdateRow()} writes on a collision. */
    @SuppressWarnings({"unchecked", "rawtypes"})
    private SetFields insertedValuesWithoutKey() {
        if (setFields == null) {
            throw new DaobabException("orUpdateRow() needs the inserted values; an insert ... select has none");
        }
        List<Column<?, ?, ?>> keyColumns = new ArrayList<>();
        if (entity instanceof PrimaryKey pk) {
            keyColumns.add(pk.colID());
        } else if (entity instanceof PrimaryCompositeKey cpk) {
            for (Object tableColumn : cpk.colCompositeId()) {
                keyColumns.add(((TableColumn) tableColumn).getColumn());
            }
        }
        SetFields rv = new SetFields();
        for (int i = 1; i < setFields.getCounter(); i++) {
            Column column = setFields.getFieldForPointer(i);
            if (column == null || keyColumns.stream().anyMatch(column::equalsColumn)) continue;
            Object value = setFields.getValueForPointer(i);
            if (value == null) {
                rv.setNull(column);
            } else {
                rv.setValue(column, value);
            }
        }
        if (rv.size() == 0) {
            throw new DaobabException("orUpdateRow() needs a column to update besides the key columns of %s", getEntityName());
        }
        return rv;
    }

    public int getMode() {
        return mode;
    }

    public DataBaseQueryInsert<E> setMode(int mode) {
        this.mode = mode;
        return this;
    }

    public boolean isReplaceInto() {
        return mode == MODE_REPLACE;
    }
}
