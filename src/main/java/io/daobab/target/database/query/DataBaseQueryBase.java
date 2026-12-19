package io.daobab.target.database.query;

import io.daobab.error.AttemptToSetWhereClauseSecondTimeException;
import io.daobab.error.DaobabEntityCreationException;
import io.daobab.error.MandatoryEntity;
import io.daobab.error.MandatoryTargetException;
import io.daobab.generator.DictRemoteKey;
import io.daobab.internallogger.ILoggerBean;
import io.daobab.model.Column;
import io.daobab.model.EnhancedEntity;
import io.daobab.model.Entity;
import io.daobab.model.TableColumn;
import io.daobab.query.base.*;
import io.daobab.query.marschal.Marshaller;
import io.daobab.statement.base.IdentifierStorage;
import io.daobab.statement.condition.Having;
import io.daobab.statement.condition.Limit;
import io.daobab.statement.condition.Order;
import io.daobab.statement.condition.SetOperator;
import io.daobab.statement.function.type.ColumnFunction;
import io.daobab.statement.join.JoinWrapper;
import io.daobab.statement.where.WhereAnd;
import io.daobab.statement.where.base.Where;
import io.daobab.statement.where.base.WhereBase;
import io.daobab.target.database.QueryTarget;
import io.daobab.target.database.query.base.DataBaseQueryHaving;
import io.daobab.target.database.query.base.DataBaseQueryLimit;
import io.daobab.target.database.query.base.DataBaseQueryWhere;
import io.daobab.target.statistic.StatisticCollectorProvider;
import org.slf4j.Logger;

import java.util.*;
import java.util.function.UnaryOperator;


/**
 * The common part of the database queries: where, joins, order, limit, group by and having (from the
 * {@code Query...} mix-ins) plus the helpers below.
 *
 * @param <E> the queried entity
 * @param <Q> the concrete query type, returned by every builder method
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
@SuppressWarnings({"unchecked", "rawtypes"})
public abstract class DataBaseQueryBase<E extends Entity, Q extends DataBaseQueryBase> implements Query<E, QueryTarget, Q>, QueryJoin<Q>, DataBaseQueryWhere<Q>, QueryOrder<Q>, DataBaseQueryLimit<Q>, DataBaseQueryHaving<Q>, QuerySetOperator<Q>, QueryGroupBy<Q>, RemoteQuery<Q>, ILoggerBean {

    public List<Column<?, ?, ?>> _groupBy = new ArrayList<>();
    public String _groupByAlias = null;
    public boolean _calcJoins = false;
    protected Order orderBy;

    protected List<TableColumn> fields = new ArrayList<>();
    private boolean logQueryEnabled = false;
    private List<JoinWrapper> joins = new ArrayList<>();
    private IdentifierStorage identifierStorage;
    private QueryTarget target;
    private String entityName;
    private Class<E> entityClass;
    private Where whereWrapper;
    private Having havingWrapper;
    private Limit limit;
    private String identifier;
    private String sentQuery;
    private List<SetOperator> setOperatorList;
    private int deep = 1;

    protected DataBaseQueryBase() {
    }

    public static <E extends Entity, RV extends DataBaseQueryBase> RV clone(DataBaseQueryBase<E, RV> from, DataBaseQueryBase<E, RV> to) {
        if (from == null || to == null) return null;
        to.fields.addAll(from.fields);
        to.joins.addAll(from.joins);
        to._groupBy.addAll(from._groupBy);
        to.identifierStorage = from.identifierStorage;
        to.target = from.target;
        to.entityName = from.entityName;
        to.entityClass = from.entityClass;
        to.whereWrapper = from.whereWrapper; //TODO
        to.havingWrapper = from.havingWrapper; //TODO
        to.limit = from.limit;
        to._calcJoins = from._calcJoins;
        to.identifier = from.identifier;
        // to.logQueryConsumer = from.logQueryConsumer;

        return (RV) to;
    }

    public List<SetOperator> getSetOperatorList() {
        return setOperatorList;
    }

    public void addSetOperator(SetOperator union) {
        if (setOperatorList == null) {
            setOperatorList = new LinkedList<>();
        }
        this.setOperatorList.add(union);
    }

    /** Applies {@code logicIf} or {@code logicElse} to the query, keeping the chain fluent. */
    public Q doIfElse(boolean active, UnaryOperator<Q> logicIf, UnaryOperator<Q> logicElse) {
        if (active) {
            return logicIf.apply((Q) this);
        } else {
            return logicElse.apply((Q) this);
        }
    }

    /**
     * Applies {@code logic} only when {@code active} - an optional condition without breaking the chain:
     * <pre>{@code
     * db.select(tabCustomer).doIf(name != null, q -> q.whereEqual(tabCustomer.colLastName(), name)).findMany();
     * }</pre>
     */
    public Q doIf(boolean active, UnaryOperator<Q> logic) {
        if (active) return logic.apply((Q) this);
        return (Q) this;
    }

    @Override
    public Q groupBy(String alias) {
        this._groupByAlias = alias;
        return (Q) this;
    }

    @Override
    public Q groupBy(Column<?, ?, ?>... columns) {
        if (columns == null || columns.length == 0) return (Q) this;
        getGroupBy().clear();
        getGroupBy().addAll(Arrays.asList(columns));
        return (Q) this;
    }

    public List<Column<?, ?, ?>> getGroupBy() {
        return _groupBy;
    }

    protected void init(QueryTarget target, String entityName) {
        if (target == null) throw new MandatoryTargetException();
        setTarget(target);
        setEntityName(entityName);
        IdentifierStorage storage = new IdentifierStorage();
        storage.registerIdentifiers(getEntityName());
        setIdentifierStorage(storage);
    }

    protected void init(QueryTarget target, Entity entity) {
        if (target == null) throw new MandatoryTargetException();
        if (entity == null) throw new MandatoryEntity();
        setTarget(target);
        setEntityName(target.getEntityName(entity.entityClass()));
        setEntityClass(entity.entityClass());
        IdentifierStorage storage = new IdentifierStorage();
        setIdentifierStorage(storage);
    }

    @Override
    public Where getWhereWrapper() {
        return whereWrapper;
    }

    public void setWhereWrapper(Where whereWrapper) {
        if (this.whereWrapper != null) {
            throw new AttemptToSetWhereClauseSecondTimeException();
        }
        this.whereWrapper = whereWrapper;
    }

    public List<TableColumn> getFields() {
        return fields;
    }

    protected void setFields(List<TableColumn> fields) {
        this.fields = fields;
    }

    /**
     * Get all DAO related withoutTransactionTo this statement
     */
    public Set<String> getAllEntitiesRelated(QueryTarget target) {
        Set<String> rv = new HashSet<>();
        if (getEntityName() != null) rv.add(getEntityName());
        if (getWhereWrapper() != null) {
            rv.addAll(getWhereWrapper().getAllDaoInWhereClause(target));
        }

        if (getFields() == null) return rv;

        for (TableColumn df : getFields()) {
            String ndao = target.getEntityName(df.getColumn().entityClass());
            if (ndao != null) {
                rv.add(ndao);
            }
        }
        return rv;
    }

    public IdentifierStorage getIdentifierStorage() {
        return identifierStorage;
    }

    protected void setIdentifierStorage(IdentifierStorage identifierStorage) {
        this.identifierStorage = identifierStorage;
    }

    @Override
    public Q where(Where whereWrapper) {
        if (whereWrapper == null) return (Q) this;
        if (this.whereWrapper == null) {
            whereWrapper.optimize();
            setWhereWrapper(whereWrapper);
            return (Q) this;
        }
        WhereAnd merged = new WhereAnd();
        if (this.whereWrapper instanceof WhereAnd) {
            merged = (WhereAnd) this.whereWrapper;
            merged.optimize();
            merged.and(whereWrapper);
        } else {
            merged.and(this.whereWrapper).and(whereWrapper);
        }
        this.whereWrapper = merged;
        return (Q) this;
    }

    public QueryTarget getTarget() {
        return target;
    }

    protected void setTarget(QueryTarget target) {
        if (target == null) throw new MandatoryTargetException();
        this.target = target;
    }

    @Override
    public Q having(Having having) {
        having.optimize();
        setHavingWrapper(having);
        return (Q) this;
    }

    public Order getOrderBy() {
        return orderBy;
    }

    public Q orderBy(Order orderBy) {
        //each call orders by its columns after those of the calls before (it replaced them); the Order given is
        //not changed, so it may serve other queries too
        if (orderBy != null) {
            this.orderBy = this.orderBy == null ? orderBy : this.orderBy.then(orderBy);
        }
        return (Q) this;
    }

    public Limit getLimit() {
        return limit;
    }

    public void setTempLimit(Limit limit) {
        this.limit = limit;
    }


    public void handleException(String statement, Throwable t) {
        if (getTarget() == null) {
            t.printStackTrace();
            return;
        }
        getTarget().getLog().error("Query: " + statement + " produces error. ", t);
    }


    /** Logs this query's SQL when it runs (like {@code setShowSql(true)}, for one query). */
    public Q logQuery() {
        logQueryEnabled = true;
        return (Q) this;
    }

    public boolean isLogQueryEnabled() {
        return logQueryEnabled;
    }

    @Override
    public boolean isJoin() {
        return _calcJoins;
    }

    @Override
    public String getGroupByAlias() {
        return _groupByAlias;
    }

    public boolean isGroupBy() {
        return !_groupBy.isEmpty() && getGroupByAlias() != null;
    }

    /** Lets Daobab add the joins itself, from the tables the query uses and the shared key columns between them. */
    public Q smartJoins() {
        _calcJoins = true;
        return (Q) this;
    }

    @Override
    public String getEntityName() {
        return entityName;
    }

    public void setEntityName(String entityName) {
        this.entityName = entityName;
    }

    public Class<E> getEntityClass() {
        return entityClass;
    }

    public void setEntityClass(Class entityClass) {
        this.entityClass = entityClass;
    }

    public Having getHavingWrapper() {
        return havingWrapper;
    }

    public void setHavingWrapper(Having havingWrapper) {
        this.havingWrapper = havingWrapper;
    }

    public List<JoinWrapper> getJoins() {
        return joins;
    }

    public void setJoins(List<JoinWrapper> joins) {
        this.joins = joins;
    }

    @Override
    public Map<String, Object> toRemote(boolean singleResult) {
        Map<String, Object> rv = new HashMap<>();
        rv.put(DictRemoteKey.QUERY_CLASS, this.getClass().getName());
        rv.put(DictRemoteKey.SINGLE_RESULT, singleResult);
        if (fields != null && !fields.isEmpty())
            rv.put(DictRemoteKey.FIELDS, Marshaller.marshalColumnList(fields));
        if (entityName != null) rv.put(DictRemoteKey.ENTITY_NAME, entityName);
        if (entityClass != null) rv.put(DictRemoteKey.ENTITY_CLASS, entityClass.getName());
        if (_calcJoins) rv.put(DictRemoteKey.SMART_JOINS, _calcJoins);
        if (getWhereWrapper() != null && !getWhereWrapper().isEmpty())
            rv.put(DictRemoteKey.WHERE, getWhereWrapper().toMap());
        if (getHavingWrapper() != null && !getHavingWrapper().isEmpty())
            rv.put(DictRemoteKey.HAVING, getHavingWrapper().toMap());
        if (getLimit() != null) rv.put(DictRemoteKey.LIMIT, getLimit().getLimitMap());
        if (getOrderBy() != null) rv.put(DictRemoteKey.ORDER, getOrderBy().toMap());
        if (_groupBy != null && !_groupBy.isEmpty()) rv.put(DictRemoteKey.GROUP_BY, _groupBy);
        if (joins != null && !joins.isEmpty()) {
            Map<String, Object> joinMap = new HashMap<>();
            for (int i = 0; i < joins.size(); i++) {
                joinMap.put(String.valueOf(i), joins.get(i).toMap());
            }
            rv.put(DictRemoteKey.JOINS, joinMap);
        }
        if (identifier != null) rv.put(DictRemoteKey.IDENTIFIER, identifier);
        return rv;
    }


    public void fromRemote(QueryTarget target, Map<String, Object> rv) {
        setTarget(target);
        if (!this.getClass().getName().equals(rv.get(DictRemoteKey.QUERY_CLASS))) {
            System.out.println("classname is wrong"); //TODO: exception
        }

        Object where = rv.get(DictRemoteKey.WHERE);
        Object fields = rv.get(DictRemoteKey.FIELDS);
        Object remoteEntityName = rv.get(DictRemoteKey.ENTITY_NAME);
        Object remoteEntityClass = rv.get(DictRemoteKey.ENTITY_CLASS);
        Object cache = rv.get(DictRemoteKey.CACHE);
        Object order = rv.get(DictRemoteKey.ORDER);

        Entity ent = Marshaller.fromRemote(target, (String) remoteEntityName);

        if (ent != null) setEntityClass(ent.entityClass());
        setEntityName((String) remoteEntityName);

        if (where != null) {
            setWhereWrapper(WhereBase.fromRemote(target, (Map<String, Object>) where));
        }
        if (fields != null) {
            setFields(Marshaller.unMarshallColumns((Map<String, Object>) fields, target));
        }
        //the order and limit used to be sent, but never read back: the remote query ran unordered and unlimited
        if (order instanceof Map) {
            orderBy(Order.fromRemote(target, (Map<String, Object>) order));
        }
        Object limit = rv.get(DictRemoteKey.LIMIT);
        if (limit instanceof Map) {
            setTempLimit(Limit.fromRemote((Map<String, Object>) limit));
        }


        IdentifierStorage storage = new IdentifierStorage();
        storage.registerIdentifiers(getEntityName());
        setIdentifierStorage(storage);

        setIdentifier((String) rv.get(DictRemoteKey.IDENTIFIER));
    }

    protected <Q1 extends Query> Q1 modifyQuery(Q1 query) {
        if (getTarget() instanceof StatisticCollectorProvider && ((StatisticCollectorProvider) getTarget()).isStatisticCollectingEnabled()) {
            query.setIdentifier(UUID.randomUUID().toString());
        }
        if (query.getEntityClass() == null) return query;

        if (EnhancedEntity.class.isAssignableFrom(query.getEntityClass())) {
            try {
                EnhancedEntity emb = (EnhancedEntity) query.getEntityClass().getDeclaredConstructor().newInstance();
                if (emb.joinedColumns() != null) {
                    for (Column<?, ?, ?> joinedColumn : emb.joinedColumns()) {
                        for (TableColumn col : emb.columns()) {
                            if (col.getColumn().equalsColumn(joinedColumn)) {
                                query.getFields().add(col);
                            }
                        }
                    }
                }
                return (Q1) emb.enhanceQuery((Q) query);
            } catch (Exception e) {
                throw new DaobabEntityCreationException(query.getEntityClass(), e);
            }
        }
        return query;
    }

    @Override
    public Logger getLog() {
        return getTarget().getLog();
    }

    public String getIdentifier() {
        return identifier;
    }

    public void setIdentifier(String identifier) {
        this.identifier = identifier;
    }


    protected TableColumn getInfoColumn(ColumnFunction column) {
        if (column == null) return null;
        return new TableColumn(column);
    }

    protected TableColumn getInfoColumn(Column column) {
        if (column == null) return null;
        if (column instanceof ColumnFunction) {
            return new TableColumn(column);
        }

        for (TableColumn tableColumn : target.getColumnsForTable(column.getInstance())) {
            if (tableColumn.getColumn().equalsColumn(column)) {
                return tableColumn;
            }
        }
        return null;
    }

    /** The SQL last sent to the database for this query, or {@code null} before it ran. */
    public String getSentQuery() {
        return sentQuery;
    }

    public void setSentQuery(String sentQuery) {
        this.sentQuery = sentQuery;
    }

    /** Sets the table the query starts {@code FROM}, when it is not the one of the first selected column. */
    public <E1 extends Entity> Q from(E1 entity) {
        if (entity == null) throw new MandatoryEntity();
        setEntityClass(entity.entityClass());
        setEntityName(target.getEntityName(entity.entityClass()));
        setIdentifierStorage(new IdentifierStorage());
        getIdentifierStorage().registerIdentifiers(getEntityName());
        return (Q) this;
    }

    /** The SQL this query renders to, without running it. */
    @SuppressWarnings("unused")
    public String toSqlQuery() {
        return getTarget().toSqlQuery(this);
    }

    public Q deepness(int deep) {
        this.deep = deep;
        return (Q) this;
    }

    public int getDeepness() {
        return deep;
    }

}
