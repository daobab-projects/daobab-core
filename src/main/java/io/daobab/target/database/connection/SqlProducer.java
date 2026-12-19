package io.daobab.target.database.connection;

import io.daobab.converter.TypeConverter;
import io.daobab.dict.DictDatabaseType;
import io.daobab.error.DaobabException;
import io.daobab.model.*;
import io.daobab.query.base.QueryExpressionProvider;
import io.daobab.query.base.QuerySpecialParameters;
import io.daobab.result.EntitiesProvider;
import io.daobab.result.FieldsProvider;
import io.daobab.statement.base.IdentifierStorage;
import io.daobab.statement.condition.*;
import io.daobab.statement.function.base.CastType;
import io.daobab.statement.function.base.FunctionKey;
import io.daobab.statement.function.type.CastColumnRelation;
import io.daobab.statement.function.type.ColumnFunction;
import io.daobab.statement.function.type.DummyColumnRelation;
import io.daobab.statement.function.type.ManyArgumentsFunction;
import io.daobab.statement.inner.InnerQueryFields;
import io.daobab.statement.join.JoinTracker;
import io.daobab.statement.join.JoinWrapper;
import io.daobab.statement.where.base.Where;
import io.daobab.statement.where.base.WhereBase;
import io.daobab.target.database.DataBaseTargetLogic;
import io.daobab.target.database.QueryTarget;
import io.daobab.target.database.converter.standard.StandardTypeConverterInteger;
import io.daobab.target.database.converter.standard.StandardTypeConverterString;
import io.daobab.target.database.converter.type.DatabaseTypeConverter;
import io.daobab.target.database.query.DataBaseQueryBase;
import io.daobab.target.database.query.DataBaseQueryDelete;
import io.daobab.target.database.query.DataBaseQueryInsert;
import io.daobab.target.database.query.DataBaseQueryUpdate;
import io.daobab.target.database.query.frozen.DaoParam;
import io.daobab.target.database.query.frozen.FrozenQueryProvider;
import io.daobab.target.database.query.frozen.ParameterInjectionPoint;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.Time;
import java.sql.Timestamp;
import java.util.*;
import java.util.stream.Collectors;

/**
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public interface SqlProducer extends QueryResolverTransmitter, DataBaseTargetLogic {

    String LINE_SEPARATOR = System.lineSeparator();
    String LIMIT = " limit  ";
    String QUESTION_MARK = "?";
    String SPACE = " ";
    String APOSTROPHE = "'";
    String NULL = "null";
    String COMMA = ",";
    String DOT = ".";
    String COMMA_SPACE = ", ";
    String OPEN_BRACKET = "(";
    String SPACE_OPEN_BRACKET = " (";
    String CLOSED_BRACKET = ")";
    String SPACE_COMMA = SPACE + COMMA;

    String getDataBaseProductName();

    default boolean useDeleteSyntaxWithTableIdentifier() {
        return false;
    }

    default void logQuery(String query, boolean queryLogEnabled) {
        if (getShowSql() || queryLogEnabled) {
            getLog().info(query);
        } else {
            getLog().debug(query);
        }
    }

    /**
     * Registers the next PreparedStatement parameter into the special parameters container.
     */
    default void addSpecialParameter(QuerySpecialParameters parameters, Object value) {
        parameters.getSpecialParameters().put(parameters.getCounter(), value);
        parameters.setCounter(parameters.getCounter() + 1);
    }


    default <E extends Entity> String toDeleteSqlQuery(DataBaseQueryDelete<E> base) {
        return toBoundDeleteSqlQuery(base).sql();
    }

    @SuppressWarnings("java:S3776")
    default <E extends Entity> BoundSql toBoundDeleteSqlQuery(DataBaseQueryDelete<E> base) {

        IdentifierStorage storage = base.getIdentifierStorage().copyForGeneration();
        StringBuilder sb = new StringBuilder();
        boolean mySql = DictDatabaseType.MYSQL.equals(this.getDataBaseProductName());

        if (base._calcJoins) {
            List<String> from = new ArrayList<>();
            from.add(base.getEntityName());
            base.setJoins(JoinTracker.calculateJoins(this, getTables(), from, (base.getWhereWrapper() == null ? new HashSet<>() : base.getWhereWrapper().getAllDaoInWhereClause(this)), base.getJoins()));
        }

        //MySQL refuses an alias in a single table delete (before 8.0.16), so such a delete names no alias anywhere:
        //neither in the where clause nor in the order or a function. Several tables take the "delete alias from" form.
        boolean singleTable = base.getJoins().isEmpty() && (base.getWhereWrapper() == null
                || base.getWhereWrapper().getAllDaoInWhereClause(this).stream().allMatch(base.getEntityName()::equals));
        boolean useAliases = !(mySql && singleTable);
        if (!useAliases) {
            storage.renderColumnsWithoutAlias();
        }

        sb.append("delete ");
        if (useDeleteSyntaxWithTableIdentifier() || (mySql && !singleTable)) {
            sb.append(storage.getIdentifierFor(base.getEntityName()));
            sb.append(SPACE);
        } else {
            storage.getIdentifierFor(base.getEntityName());
        }
        sb.append("from ");

        boolean thereWasAValue = false;
        for (String d : storage.getQueryEntities()) {
            if (!storage.isEntityInJoinClause(d)) {
                if (thereWasAValue) sb.append(COMMA_SPACE);
                thereWasAValue = true;
                sb.append(d);
                sb.append(SPACE);
                if (useAliases) {
                    sb.append(storage.getIdentifierFor(d));
                }
            }

        }
        sb.append(SPACE);

        for (JoinWrapper<?> joinWrapper : base.getJoins()) {
            sb.append(joinToExpression(joinWrapper, storage));
        }

        if (base.getWhereWrapper() != null) {
            sb.append(LINE_SEPARATOR)
                    .append(" where ")
                    .append(whereToExpression(base.getWhereWrapper(), storage, useAliases));
        }

        if (base.getOrderBy() != null) {
            sb.append(LINE_SEPARATOR)
                    .append(" order by ")
                    .append(orderToExpression(base.getOrderBy(), storage));
        }

        String query = sb.toString();
        logQuery(query, base.isLogQueryEnabled());
        return new BoundSql(query, storage.getBoundParameters());
    }

    @SuppressWarnings("java:S3776")
    default <E extends Entity> QuerySpecialParameters toInsertSqlQuery(DataBaseQueryInsert<E> base) {

        QuerySpecialParameters rv = new QuerySpecialParameters();
        StringBuilder sb = new StringBuilder();

        sb.append(base.isReplaceInto() ? "replace into " : "insert into ")
                .append(base.getEntityName());

        boolean select = base.getSelectQuery() != null;
        SetFields setFields = base.getSetFields();

        if (setFields != null) {

            StringBuilder values = new StringBuilder();

            sb.append(LINE_SEPARATOR).append(OPEN_BRACKET);
            for (int i = 1; i < setFields.getCounter(); i++) {
                Column<?, ?, ?> column = setFields.getFieldForPointer(i);
                String columnName = column.getColumnName();

                DatabaseTypeConverter typeConverter = getConverterManager().getConverter(column).orElse(null);
                Object value;

                if (base.isPkResolved() && columnName != null && columnName.equals(base.getPkColumnName()) && base.getDictIdGenerator().equals(IdGeneratorType.SEQUENCE)) {
                    value = base.getPkNo();
                } else {
                    value = setFields.getValueForPointer(i);
                }

                if (select) {
                    sb.append(columnName);
                    if (i < setFields.getCounter() - 1) {
                        sb.append(COMMA).append(SPACE);
                    }
                } else {
                    if (columnName != null) {
                        sb.append(columnName);

                        if (value == null) {
                            values.append(NULL);
                        } else {
                            values.append(QUESTION_MARK);
                            addSpecialParameter(rv, typeConverter == null ? value : typeConverter.convertWritingParameter(value));
                        }
                    }

                    if (i < setFields.getCounter() - 1) {
                        sb.append(COMMA);
                        values.append(COMMA);
                    }
                }
            }
            sb.append(") ");

            if (!select) {
                sb.append(LINE_SEPARATOR)
                        .append("values (")
                        .append(LINE_SEPARATOR)
                        .append(values)
                        .append(") ");
            }
        }

        if (select) {
            BoundSql selectQuery = toBoundSqlQuery((DataBaseQueryBase<?, ?>) base.getSelectQuery());
            sb.append(selectQuery.sql());

            //parameters collected during the inner select generation become PreparedStatement parameters
            for (Object boundParameter : selectQuery.parameters()) {
                addSpecialParameter(rv, boundParameter);
            }
        }


        SetFields onDuplicateKeyUpdate = base.getOnDuplicateKeyUpdate();
        if (onDuplicateKeyUpdate != null) {

            sb.append(LINE_SEPARATOR).append("on duplicate key update ");
            for (int i = 1; i < onDuplicateKeyUpdate.getCounter(); i++) {
                Object field = onDuplicateKeyUpdate.getFieldForPointer(i);

                Object value = onDuplicateKeyUpdate.getValueForPointer(i);

                if (field instanceof Column) {

                    Column<?, ?, ?> column = (Column) field;
                    String columnName = column.getColumnName();
                    DatabaseTypeConverter typeConverter = getConverterManager().getConverter(column).orElse(null);

                    if (columnName != null) {
                        sb.append(columnName);
                        sb.append(" = ");

                        if (value == null) {
                            sb.append(NULL);
                        } else if (value instanceof ColumnFunction db) {
                            sb.append(columnFunctionToExpression(db, new IdentifierStorage(), false));
                        } else {
                            sb.append(QUESTION_MARK);
                            addSpecialParameter(rv, typeConverter == null ? value : typeConverter.convertWritingParameter(value));
                        }
                    }

                    if (i < onDuplicateKeyUpdate.getCounter() - 1) {
                        sb.append(COMMA);
                    }
                }
            }
        }

        rv.setQuery(sb);
        return rv;
    }

    /**
     * Renders a procedure argument as a SQL literal.
     *
     * @deprecated no longer used: {@link #toBoundCallProcedureSqlQuery} binds the arguments as parameters, and a
     * string literal rendered here is not safe on MySQL (only apostrophes are escaped)
     */
    @Deprecated(since = "1.8.3")
    default StringBuilder toProcedureSQL(Object val, StringBuilder values, QueryTarget target) {
        if (val == null) {
            values.append(NULL);
        } else if (val instanceof Timestamp valts) {
            values.append(target.getDatabaseDateConverter().toDatabaseTimestamp(valts));
        } else if (val instanceof Time valTime) {
            //Time extends java.util.Date, so it has to be checked before the Date case
            values.append(target.getDatabaseDateConverter().toDatabaseTimestamp(valTime));
        } else if (val instanceof Date valDate) {
            values.append(target.getDatabaseDateConverter().toDatabaseDate(valDate));
        } else if (val instanceof byte[]) {
            values.append("?");
        } else if (val instanceof String) {
            //valueStringToSQL already returns a quoted literal
            values.append(StandardTypeConverterString.valueStringToSQL(val));
        } else {
            values.append(val);
        }
        return values;
    }

    default <E extends Entity> String toSqlQuery(DataBaseQueryBase<E, ?> base) {
        return toSqlQuery(base, base.getIdentifierStorage().copyForGeneration());
    }

    /**
     * {@inheritDoc} Generated on a copy of the query's storage, so the query object itself is left untouched.
     *
     * @throws DaobabException when the query has {@link DaoParam}s, which only a frozen query can be given values for
     */
    default <E extends Entity> BoundSql toBoundSqlQuery(DataBaseQueryBase<E, ?> base) {
        IdentifierStorage storage = base.getIdentifierStorage().copyForGeneration();
        String sql = toSqlQuery(base, storage);
        if (storage.getBoundParameters().stream().anyMatch(ParameterInjectionPoint.class::isInstance)) {
            throw new DaobabException("The query has parameters (DaoParam): freeze it and run it withParameters(...)");
        }
        return new BoundSql(sql, storage.getBoundParameters());
    }

    @SuppressWarnings({"rawtypes", "unchecked", "java:S3776"})
    default <E extends Entity> String toSqlQuery(DataBaseQueryBase<E, ?> base, IdentifierStorage storage) {
        StringBuilder sb = new StringBuilder();

        String databaseEngine = getDataBaseProductName();
        boolean oracle = DictDatabaseType.ORACLE.equals(databaseEngine);
        boolean oracleLimit = oracle && base.getLimit() != null;

        if (base.getWhereWrapper() != null) {
            storage.registerIdentifiers(base.getEntityName());
            storage.registerIdentifiers(base.getWhereWrapper().getAllDaoInWhereClause(this));
        }

        if (base.isJoin()) {
            List<String> from = new ArrayList<>();
            from.add(base.getEntityName());
            base.setJoins(JoinTracker.calculateJoins(this, getTables(), from, (base.getWhereWrapper() == null ? new HashSet<>() : base.getWhereWrapper().getAllDaoInWhereClause(this)), base.getJoins()));
        }


        sb.append(LINE_SEPARATOR);
        sb.append("select ");

        if (base.getLimit() != null && base.getLimit().getOffset() == 0 && databaseEngine.startsWith(DictDatabaseType.MicrosoftSQL)) {
            sb.append("top(").append(base.getLimit().getLimit()).append(") ");
        }

        if (base.getFields().isEmpty()) {
            sb.append(storage.getIdentifierFor(base.getEntityName()));
        } else {
            for (Iterator<TableColumn> it = base.getFields().iterator(); it.hasNext(); ) {

                Column<E, ?, ?> column = it.next().getColumn();
                boolean fakeColumn = column.getColumnName() == null;

                if (column instanceof ColumnFunction db) {
                    sb.append(columnFunctionToExpression(db, storage, false));
                } else {
                    if (!fakeColumn) {
                        sb.append(storage.getIdentifierForColumn(this, column));
                    }
                }

                if (it.hasNext() && !fakeColumn) sb.append(COMMA);
            }
        }


        for (JoinWrapper<?> joinWrapper : base.getJoins()) {
            storage.getIdentifierForColumn(this, joinWrapper.getByColumn());
            storage.registerIdentifierForJoinClause(getEntityName(joinWrapper.getTable().entityClass()));
        }

        sb.append(LINE_SEPARATOR);
        sb.append(" from ");
        boolean valueAlready = false;
        for (String d : storage.getQueryEntities()) {
            if (!storage.isEntityInJoinClause(d)) {
                if (valueAlready) sb.append(COMMA_SPACE);
                valueAlready = true;
                sb.append(d)
                        .append(SPACE)
                        .append(storage.getIdentifierFor(d));
            }
        }
        sb.append(SPACE);

        for (JoinWrapper<?> joinWrapper : base.getJoins()) {
            sb.append(LINE_SEPARATOR)
                    .append(joinToExpression(joinWrapper, storage));
        }

        boolean limitAndWhereProvided = base.getWhereWrapper() != null && oracleLimit;

        if ((base.getWhereWrapper() != null && !base.getWhereWrapper().isEmpty()) || oracleLimit) {
            sb.append(LINE_SEPARATOR);
            sb.append(" where ");

            //Whole where clause should be separated from rownum pseudocolomn in case of OR/AND operator conflicts
            if (limitAndWhereProvided) sb.append(OPEN_BRACKET);

            if (base.getWhereWrapper() != null) {
                sb.append(whereToExpression(base.getWhereWrapper(), storage));
            }

            if (limitAndWhereProvided) sb.append(CLOSED_BRACKET);

            if (oracleLimit) {
                if (base.getWhereWrapper() != null) sb.append(" and ");
                sb.append(limitToExpression(base.getLimit(), storage));
            }
        }

        if (base.getSetOperatorList() != null && !base.getSetOperatorList().isEmpty()) {
            sb.append(setOperatorsToExpression(base.getSetOperatorList(), storage));
        }

        if (!base.getGroupBy().isEmpty() || base.getGroupByAlias() != null) {
            sb.append(LINE_SEPARATOR);
            sb.append(" group by ");
            if (base.getGroupByAlias() != null) {
                sb.append(base.getGroupByAlias()).append(SPACE);
            } else {
                for (Iterator<Column<?, ?, ?>> it = base.getGroupBy().iterator(); it.hasNext(); ) {
                    sb.append(storage.getIdentifierForColumn(this, it.next()));
                    if (it.hasNext()) sb.append(COMMA_SPACE);
                }
            }
        }

        if (base.getHavingWrapper() != null) {
            sb.append(LINE_SEPARATOR)
                    .append(" having ")
                    .append(whereToExpression(base.getHavingWrapper(), storage));
        }

        if (base.getOrderBy() != null) {
            sb.append(LINE_SEPARATOR)
                    .append(" order by ")
                    .append(orderToExpression(base.getOrderBy(), storage));
        }

        if (base.getLimit() != null && !oracle) {
            sb.append(LINE_SEPARATOR)
                    .append(limitToExpression(base.getLimit(), storage));
        }

        String query = sb.toString();
        logQuery(query, base.isLogQueryEnabled());
        return query;
    }

    default StringBuilder setOperatorsToExpression(List<SetOperator> setOperators, IdentifierStorage storage) {
        StringBuilder sb = new StringBuilder();
        if (setOperators == null) return sb;
        setOperators.forEach(setOperator -> {
            sb.append(LINE_SEPARATOR);
            switch (setOperator.getType()) {
                case SetOperator.UNION:
                    sb.append(" union ");
                    break;
                case SetOperator.UNION_ALL:
                    sb.append(" union all ");
                    break;
                case SetOperator.EXCEPT:
                    sb.append(" except ");
                    break;
                case SetOperator.EXCEPT_ALL:
                    sb.append(" except all ");
                    break;
                case SetOperator.INTERSECT:
                    sb.append(" intersect ");
                    break;
                case SetOperator.MINUS:
                    sb.append(" minus ");
                    break;
                default:
                    break;
            }
            IdentifierStorage subQueryStorage = new IdentifierStorage();
            storage.shareParametersWith(subQueryStorage);
            sb.append(OPEN_BRACKET)
                    .append(toSqlQuery((DataBaseQueryBase<?, ?>) setOperator.getQuery(), subQueryStorage))
                    .append(CLOSED_BRACKET);
        });

        return sb;
    }

    default <E extends Entity> QuerySpecialParameters toUpdateSqlQuery(DataBaseQueryUpdate<E> base) {
        QuerySpecialParameters rv = new QuerySpecialParameters();

        StringBuilder sb = new StringBuilder();

        IdentifierStorage storage = base.getIdentifierStorage().copyForGeneration();

        sb.append("update ")
                .append(base.getEntityName())
                .append(SPACE)
                .append(storage.getIdentifierFor(base.getEntityName()))
                .append(" set ");

        if (base.getSetFields() != null) {
            rv = toQuerySpecialParametersExpression(base.getSetFields(), storage);
            sb.append(rv.getQuery());
        }

        if (base.getWhereWrapper() != null) {
            sb.append(" where ");
            sb.append(whereToExpression(base.getWhereWrapper(), storage));
        }

        //values collected during the set and where clauses generation become PreparedStatement parameters
        for (Object boundParameter : storage.getBoundParameters()) {
            addSpecialParameter(rv, boundParameter);
        }

        logQuery(sb.toString(), base.isLogQueryEnabled());

        rv.setQuery(sb);
        return rv;
    }

    default QuerySpecialParameters toQuerySpecialParametersExpression(SetFields setFields, IdentifierStorage storage) {
        StringBuilder sb = new StringBuilder();

        QuerySpecialParameters rv = new QuerySpecialParameters();

        for (int i = 1; i < setFields.getCounter(); i++) {
            Column<?, ?, ?> field = setFields.getFieldForPointer(i);
            Object value = setFields.getValueForPointer(i);

            DatabaseTypeConverter typeConverter = getConverterManager().getConverter(field).orElse(null);

            sb.append(storage.getIdentifierFor(getEntityName(field.entityClass())))
                    .append(DOT)
                    .append(field.getColumnName())
                    .append(" = ");

            if (value == null) {
                sb.append(NULL).append(" ");
            } else {
                appendValueExpression(sb, value, typeConverter, storage);
            }

            if (i < setFields.getCounter() - 1) {
                sb.append(COMMA_SPACE);
            }
        }

        rv.setQuery(sb);
        return rv;
    }

    default StringBuilder limitToExpression(Limit limit, IdentifierStorage storage) {
        String databaseEngine = getDataBaseProductName();
        StringBuilder sb = new StringBuilder();

        if (DictDatabaseType.ORACLE.equals(databaseEngine)) {
            //a number, not a quoted literal: a limit given as a DaoParam becomes a placeholder, and '?' is no placeholder
            sb.append(" ROWNUM <= ");
            appendLimitValue(limit, sb, storage);
            sb.append(SPACE);
            sb.append(limit.getOffset() > 0 ? "and ROWNUM >" + limit.getOffset() : "");
        } else if (DictDatabaseType.MYSQL.equals(databaseEngine)) {
            //the limit keyword used to be left out for a limit given as a DaoParam
            sb.append(LIMIT).append(limit.getOffset() > 0 ? limit.getOffset() + COMMA : "");
            appendLimitValue(limit, sb, storage);
        } else if (DictDatabaseType.PostgreSQL.equals(databaseEngine) || DictDatabaseType.H2.equals(databaseEngine)) {
            sb.append(LIMIT);
            appendLimitValue(limit, sb, storage);
            sb.append(SPACE).append(limit.getOffset() > 0 ? "offset " + limit.getOffset() : "");
        } else if (limit.getOffset() > 0 && databaseEngine.startsWith(DictDatabaseType.MicrosoftSQL)) {
            sb.append("offset ").append(limit.getOffset()).append(" rows ").append("fetch next ");
            appendLimitValue(limit, sb, storage);
            sb.append(" rows only ");
        }

        return sb;
    }

    /**
     * Appends the limit value: either a frozen query parameter marker or the plain number.
     */
    default void appendLimitValue(Limit limit, StringBuilder sb, IdentifierStorage storage) {
        if (limit.isDaoParamInUse()) {
            toSql(limit.getLimitDaoParam(), new StandardTypeConverterInteger(), sb, storage);
        } else {
            sb.append(limit.getLimit());
        }
    }

    default StringBuilder joinToExpression(JoinWrapper<?> joinWrapper, IdentifierStorage storage) {
        return new StringBuilder()
                .append(joinWrapper.getType().toString())
                .append(SPACE)
                .append(getEntityName(joinWrapper.getTable().entityClass()))
                .append(SPACE)
                .append(storage.getIdentifierFor(getEntityName(joinWrapper.getTable().entityClass())))
                .append(" on ")
                .append(whereToExpression(joinWrapper.getWhere(), storage));
    }

    default StringBuilder orderToExpression(Order order, IdentifierStorage storage) {
        StringBuilder sb = new StringBuilder();

        for (int i = 1; i < order.getCounter(); i++) {
            Object orderedField = order.getObjectForPointer(i);

            if (orderedField instanceof String) {
                sb.append(orderedField)
                        .append(SPACE)
                        .append(order.getOrderKindForPointer(i));
            } else {
                Column<?, ?, ?> field = (Column<?, ?, ?>) orderedField;
                sb.append(storage.getIdentifierForColumn(this, field));
                sb.append(SPACE);
                sb.append(order.getOrderKindForPointer(i));
            }

            if (i < order.getCounter() - 1) {
                sb.append(COMMA_SPACE);
            }
        }
        return sb;
    }

    @SuppressWarnings({"rawtypes", "java:S3776"})
    default StringBuilder whereToExpression(Where where, IdentifierStorage storage) {
        return whereToExpression(where, storage, true);
    }

    /**
     * The WHERE (or HAVING, or ON) expression of the clause: its expressions joined by its relation. A NOT clause is
     * {@code NOT a AND NOT b} - each expression negated - as the buffers evaluate it; its expressions used to be joined
     * by the bare {@code NOT} ({@code a = ? not b = ?}, which no database accepts), and a single one was not negated
     * at all.
     */
    @SuppressWarnings("rawtypes")
    default StringBuilder whereToExpression(Where where, IdentifierStorage storage, boolean useAliases) {
        StringBuilder sb = new StringBuilder();
        String relationToNext = where.getRelationBetweenExpressions();
        boolean negated = WhereBase.NOT.equals(relationToNext);
        String joiner = negated ? WhereBase.AND : relationToNext;

        for (int i = 1; i < where.getCounter(); i++) {
            if (i > 1 && joiner != null) {
                sb.append(joiner);
            }
            if (negated) {
                StringBuilder expression = new StringBuilder();
                appendWhereExpression(expression, where, i, storage, useAliases);
                sb.append(" not (").append(expression.toString().trim()).append(CLOSED_BRACKET);
            } else {
                appendWhereExpression(sb, where, i, storage, useAliases);
            }
        }
        return sb;
    }

    /**
     * Appends the clause's {@code i}-th expression - a condition or a nested clause in brackets - without the relation
     * joining it to the others. (An inner database select used to leave out the relation after it, gluing it to the
     * next condition.)
     */
    @SuppressWarnings({"rawtypes", "unchecked", "java:S3776"})
    default void appendWhereExpression(StringBuilder sb, Where where, int i, IdentifierStorage storage, boolean useAliases) {
        Object value = where.getValueForPointer(i);

        Operator relation = null;
        if (!(value instanceof Where)) {
            relation = where.getRelationForPointer(i);
        }

        @SuppressWarnings("unchecked")
        Column<Entity, Object, RelatedTo> keyFromWrapper = (Column<Entity, Object, RelatedTo>) where.getKeyForPointer(i);

        if (keyFromWrapper != null && value != null) {

            boolean isDBQuery;
            if (value instanceof InnerQueryFields inner) {
                isDBQuery = inner.isDatabaseQuery();
            } else {
                isDBQuery = (value instanceof QueryExpressionProvider);
            }

            if (isDBQuery) {
                appendKey(sb, storage, keyFromWrapper, relation, useAliases);
                QueryExpressionProvider<?> queryExpressionProvider = (QueryExpressionProvider<?>) value;
                DataBaseQueryBase<? extends Entity, ?> innerQueryBase = queryExpressionProvider.getInnerQuery();
                //a copy of the inner query's storage, collecting into this query's parameters: the inner query
                //object stays untouched, so it may be run on its own, even at the same time, with its own values
                IdentifierStorage innerStorage = innerQueryBase.getIdentifierStorage().copyForGeneration();
                storage.shareParametersWith(innerStorage);
                sb.append(OPEN_BRACKET).append(toSqlQuery(innerQueryBase, innerStorage)).append(CLOSED_BRACKET);
                return;
            }
            if (value instanceof FieldsProvider fieldsProvider) {
                value = fieldsProvider.findMany();
            } else if (value instanceof EntitiesProvider<?> wr) {
                value = wr.findMany().stream().map(e -> keyFromWrapper.getValueOf((RelatedTo) e)).collect(Collectors.toList());
            }
        }

        if (value == null && (Operator.IS_NULL.equals(relation) || Operator.NOT_NULL.equals(relation))) {
            appendKey(sb, storage, keyFromWrapper, relation, useAliases);
        } else if (value instanceof DaoParam daoParam) {
            appendKey(sb, storage, keyFromWrapper, relation, useAliases);
            DatabaseTypeConverter typeConverter = getConverterManager().getConverter(keyFromWrapper).orElse(null);
            toSql(daoParam, typeConverter, sb, storage);

        } else if (value instanceof ColumnFunction<?, ?, ?, ?>) {
            appendKey(sb, storage, keyFromWrapper, relation, useAliases);
            sb.append(columnFunctionToExpression((ColumnFunction<?, ?, ?, ?>) value, storage, false));
        } else if (value instanceof Column<?, ?, ?>) {
            appendKey(sb, storage, keyFromWrapper, relation, useAliases);
            sb.append(storage.getIdentifierForColumn(this, (Column<?, ?, ?>) value, useAliases));
        } else if (value instanceof Where wr) {
            sb.append(SPACE_OPEN_BRACKET).append(whereToExpression(wr, storage, useAliases)).append(CLOSED_BRACKET);
        } else if (value instanceof InnerQueryFields wr) {
            appendKey(sb, storage, keyFromWrapper, relation, useAliases);
            sb.append(toInnerQueryExpression(storage, wr));
        } else if (value instanceof Collection || (relation != null && relation.isRelationCollectionBased())) {

            DatabaseTypeConverter typeConverter = getConverterManager().getConverter(keyFromWrapper).orElse(null);

            if (value instanceof Collection<?> valueCollection) {
                appendKey(sb, storage, keyFromWrapper, relation, useAliases);
                sb.append(convertCollection(valueCollection, typeConverter, storage));
            } else {
                //w kolekcji moze sie znajdowac tylko jeden element wowczas typ obiektu nie bedzie collection
                appendKey(sb, storage, keyFromWrapper, relation, useAliases);
                sb.append(OPEN_BRACKET);
                appendValueExpression(sb, value, typeConverter, storage);
                sb.append(CLOSED_BRACKET);
            }
        } else {
            Column<Entity, Object, RelatedTo> keyFromWrapper2;

            if (keyFromWrapper instanceof ColumnHaving columnHaving && columnHaving.isIdentifiedAs()) {
                Column<Entity, Object, RelatedTo> relevantColumnTakenFromStorage = storage.getColumnByIdentifier(columnHaving.getColumnName());
                keyFromWrapper2 = relevantColumnTakenFromStorage == null ? keyFromWrapper : relevantColumnTakenFromStorage;
            } else {
                keyFromWrapper2 = keyFromWrapper;
            }
            DatabaseTypeConverter typeConverter = getConverterManager().getConverter(keyFromWrapper2).orElse(null);
            sb.append(SPACE);
            appendKey(sb, storage, keyFromWrapper, relation, useAliases);
            appendValueExpression(sb, value, typeConverter, storage);
        }
    }

    /**
     * Renders a single value into the query: a '?' placeholder is appended and the value is collected in the
     * storage, to be bound later on the PreparedStatement.
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    default void appendValueExpression(StringBuilder sb, Object value, DatabaseTypeConverter typeConverter, IdentifierStorage storage) {
        sb.append(QUESTION_MARK);
        storage.addBoundParameter(typeConverter == null ? value : typeConverter.convertWritingParameter(value));
    }

    /**
     * Renders a {@link DaoParam} as a marker, which a frozen query turns into placeholders once the parameter's
     * value is given (see {@link #toBoundFrozenSqlQuery}). Its injection point takes the place of the value among
     * the bound parameters, so values and parameters keep the order of the SQL, sub queries included.
     */
    default void toSql(DaoParam daoParam, TypeConverter<?, ?> typeConverter, StringBuilder sb, IdentifierStorage storage) {
        sb.append(parameterMarker(daoParam));
        storage.registerParameter(daoParam, typeConverter);
        storage.addBoundParameter(new ParameterInjectionPoint(daoParam, typeConverter));
    }

    private static String parameterMarker(DaoParam daoParam) {
        return "~~~" + daoParam.getKey() + "~~~";
    }

    /**
     * Puts a key into the query
     */
    @SuppressWarnings("rawtypes")
    default void appendKey(final StringBuilder sb, IdentifierStorage storage, Column<Entity, Object, RelatedTo> keyFromWrapper, Operator relation, boolean useAliases) {
        if (keyFromWrapper instanceof ColumnFunction<?, ?, ?, ?> function) {
            sb.append(columnFunctionToExpression(function, storage, true));
        } else {
            sb.append(storage.getIdentifierForColumn(this, keyFromWrapper, useAliases));
        }
        sb.append(relation);
    }

    @SuppressWarnings("rawtypes")
    default StringBuilder convertCollection(Collection<?> list, DatabaseTypeConverter databaseTypeConverter, IdentifierStorage storage) {
        return convertCollection(list, databaseTypeConverter, storage.getBoundParameters());
    }

    /**
     * The most values of an IN list bound as parameters. A longer list of whole numbers or decimals is written
     * into the SQL instead: a database caps the parameters of one statement (Microsoft SQL Server at 2100,
     * PostgreSQL at 32767 or 65535 depending on the driver), and a number literal cannot carry an injection.
     */
    default int maxBoundInListSize() {
        return 100;
    }

    /**
     * Renders an IN list, collecting its parameters into {@code parameters}. A {@code null} element is left out,
     * since {@code x in (null)} never matches anyway.
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    default StringBuilder convertCollection(Collection<?> list, TypeConverter typeConverter, List<Object> parameters) {
        List<Object> values = new ArrayList<>();
        if (list != null) {
            for (Object value : list) {
                if (value != null) {
                    values.add(typeConverter == null ? value : typeConverter.convertWritingParameter(value));
                }
            }
        }
        StringBuilder sb = new StringBuilder();
        if (values.isEmpty()) {
            sb.append("('')");
            return sb;
        }
        boolean literals = values.size() > maxBoundInListSize() && values.stream().allMatch(SqlProducer::isNumberLiteral);
        sb.append(OPEN_BRACKET);
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                sb.append(COMMA);
            }
            Object value = values.get(i);
            if (literals) {
                sb.append(value instanceof BigDecimal decimal ? decimal.toPlainString() : value.toString());
            } else {
                sb.append(QUESTION_MARK);
                parameters.add(value);
            }
        }
        sb.append(CLOSED_BRACKET);
        return sb;
    }

    private static boolean isNumberLiteral(Object value) {
        return value instanceof Integer || value instanceof Long || value instanceof Short || value instanceof Byte
                || value instanceof BigInteger || value instanceof BigDecimal;
    }

    default <E extends Entity, F> StringBuilder toInnerQueryExpression(IdentifierStorage storage, InnerQueryFields<E, F> innerQuery) {
        if (innerQuery.getInnerQuery() != null && getClass().getName().equals(innerQuery.getInnerQuery().getTarget().getClass().getName())) {
            StringBuilder sb = new StringBuilder();
            sb.append(OPEN_BRACKET)
                    .append(toSqlQuery(innerQuery.getInnerQuery(), storage))
                    .append(CLOSED_BRACKET);
            return sb;
        } else {
            return convertCollection(innerQuery.findMany(), getConverterManager().getConverter(innerQuery.getInnerQuery().getSelectedColumn().getColumn()).orElse(null), storage);
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked", "java:S1872", "java:S3740", "java:S3776"})
    default StringBuilder columnFunctionToExpression(ColumnFunction columnFunction, IdentifierStorage storage, boolean internalFunction) {

        if (columnFunction.getClass().getName().equals(CastColumnRelation.class.getName())) {
            CastColumnRelation function = (CastColumnRelation) columnFunction;
            return toCastColumnRelationQueryExpression(this, function, storage, function.getMode(), function.type);
        }

        if (columnFunction.getClass().getName().equals(ManyArgumentsFunction.class.getName())) {
            ManyArgumentsFunction function = (ManyArgumentsFunction) columnFunction;
            StringBuilder sb = toManyArgumentsFunctionQueryExpression(this, function, storage, columnFunction.getMode());
            appendFunctionIdentifier(sb, columnFunction, storage, internalFunction);
            return sb;
        }
        StringBuilder sb = new StringBuilder();
        boolean table = columnFunction.columns != null;
        if (table) {
            sb.append(columnFunction.getMode()).append(OPEN_BRACKET);
            int counter = 1;

            for (Column<?, ?, ?> col : columnFunction.columns) {
                if (col instanceof ColumnFunction<?, ?, ?, ?> formerColumn) {
                    sb.append(columnFunctionToExpression(formerColumn, storage, true));
                } else {
                    sb.append(storage.getIdentifierForColumn(this, col));
                }
                if (counter < columnFunction.columns.length) {
                    sb.append(SPACE).append(columnFunction.mediator).append(SPACE);
                }
                counter++;
            }

            sb.append(CLOSED_BRACKET);
        } else if (columnFunction instanceof DummyColumnRelation dummy) {
            IdentifierStorage subQueryStorage = new IdentifierStorage();
            storage.shareParametersWith(subQueryStorage);
            sb.append(OPEN_BRACKET)
                    .append(toSqlQuery((DataBaseQueryBase<?, ?>) dummy.getQuery(), subQueryStorage))
                    .append(CLOSED_BRACKET);
        } else if (columnFunction.column == null) {
            sb.append(columnFunction.getMode())
                    .append(OPEN_BRACKET);
            if (columnFunction.query != null) {
                IdentifierStorage subQueryStorage = new IdentifierStorage();
                storage.shareParametersWith(subQueryStorage);
                sb.append(toSqlQuery((DataBaseQueryBase<?, ?>) columnFunction.query, subQueryStorage));
            } else {
                sb.append(columnFunction.isNoParameter() ? "" : "*");
            }

            sb.append(CLOSED_BRACKET);
            storage.getIdentifierFor(this.getEntityName(columnFunction.entityClass()));
        } else {
            sb.append(toColumnFunctionQueryExpression(columnFunction.column, columnFunction.identifier, storage, columnFunction.getMode(), columnFunction.getFunctionMap()));
        }

        appendFunctionIdentifier(sb, columnFunction, storage, internalFunction);
        return sb;
    }

    /**
     * Appends the 'as identifier' suffix and registers the identifier, unless the function is nested.
     */
    @SuppressWarnings("rawtypes")
    default void appendFunctionIdentifier(StringBuilder sb, ColumnFunction columnFunction, IdentifierStorage storage, boolean internalFunction) {
        if (!internalFunction && columnFunction.identifier != null && !columnFunction.identifier.trim().isEmpty()) {
            sb.append(" as ").append(columnFunction.identifier).append(SPACE);
            storage.addColumnIdentifiedAsKey(columnFunction.identifier, columnFunction.getFinalColumn());
        }
    }

    @SuppressWarnings({"rawtypes"})
    default <E extends Entity, F, R extends RelatedTo> StringBuilder toColumnFunctionQueryExpression(Column<E, F, R> column, String stringIdentifier, IdentifierStorage storage, String mode, Map<String, Object> params) {
        StringBuilder sb = new StringBuilder();
        sb.append(mode).append(OPEN_BRACKET);

        if (column == null && stringIdentifier != null) {
            sb.append(stringIdentifier);
        }

        appendFunctionArgumentsBefore(sb, params, storage);

        if (column instanceof ColumnFunction formerColumn) {
            sb.append(columnFunctionToExpression(formerColumn, storage, true));
        } else {
            sb.append(storage.getIdentifierForColumn(this, column));
        }

        appendFunctionArgumentsAfter(sb, params, storage);

        sb.append(CLOSED_BRACKET);
        return sb;
    }

    /**
     * Appends the function arguments placed before the column, each followed by a comma.
     */
    default void appendFunctionArgumentsBefore(StringBuilder sb, Map<String, Object> params, IdentifierStorage storage) {
        for (String key : new String[]{ColumnFunction.BEFORE_COL3, ColumnFunction.BEFORE_COL2, ColumnFunction.BEFORE_COL}) {
            Object obj = params.get(key);
            if (obj != null) {
                sb.append(objectToSomeInFunctions(obj, storage))
                        .append(COMMA);
            }
        }
    }

    /**
     * Appends the function arguments placed after the column, each preceded by a comma.
     */
    default void appendFunctionArgumentsAfter(StringBuilder sb, Map<String, Object> params, IdentifierStorage storage) {
        for (String key : new String[]{ColumnFunction.AFTER_COL, ColumnFunction.AFTER_COL2, ColumnFunction.AFTER_COL3, ColumnFunction.AFTER_COL4}) {
            Object obj = params.get(key);
            if (obj != null) {
                sb.append(SPACE_COMMA)
                        .append(objectToSomeInFunctions(obj, storage));
            }
        }
    }

    /**
     * Renders a value as a quoted SQL string literal for this database. Apostrophes are doubled everywhere, and on
     * MySQL and MariaDB backslashes are doubled too: there a backslash escapes the next character, so
     * {@code \' OR 1=1 -- } would otherwise end the literal. Values are bound as parameters wherever the SQL allows
     * it; this is only for the few places where it does not, such as function arguments.
     */
    default String toSqlStringLiteral(Object value) {
        if (value == null) {
            return NULL;
        }
        String text = value.toString();
        String databaseEngine = getDataBaseProductName();
        if (DictDatabaseType.MYSQL.equals(databaseEngine) || "MariaDB".equalsIgnoreCase(databaseEngine)) {
            text = text.replace("\\", "\\\\");
        }
        return APOSTROPHE + text.replace(APOSTROPHE, "''") + APOSTROPHE;
    }

    @SuppressWarnings("rawtypes")
    default StringBuilder objectToSomeInFunctions(Object secondColumn, IdentifierStorage storage) {
        StringBuilder sb = new StringBuilder();
        if (secondColumn != null) {
            sb.append(SPACE);
            if (secondColumn instanceof ColumnFunction secondColumn2) {
                sb.append(columnFunctionToExpression(secondColumn2, storage, true));
            } else if (secondColumn instanceof Column col) {
                sb.append(storage.getIdentifierForColumn(this, col));
            } else if (secondColumn instanceof String) {
                sb.append(toSqlStringLiteral(secondColumn));
            } else if (secondColumn instanceof FunctionKey sc) {
                sb.append((sc).getKey());
            } else {
                sb.append(secondColumn);
            }
            sb.append(SPACE);
        }
        return sb;
    }

    @SuppressWarnings("rawtypes")
    default <E extends Entity, F, R extends RelatedTo> StringBuilder toCastColumnRelationQueryExpression(QueryTarget dataBaseTarget, Column<E, F, R> column, IdentifierStorage storage, String mode, CastType type) {
        StringBuilder sb = new StringBuilder();
        sb.append(mode).append(OPEN_BRACKET);
        if (column instanceof ColumnFunction<?, ?, ?, ?> formerColumn) {
            sb.append(columnFunctionToExpression(formerColumn, storage, true));
        } else {
            sb.append(storage.getIdentifierForColumn(dataBaseTarget, column)).append(" as ").append(type.toString());
        }
        sb.append(CLOSED_BRACKET);
        return sb;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    default <E extends Entity, F, R extends RelatedTo> StringBuilder toManyArgumentsFunctionQueryExpression(QueryTarget dataBaseTarget, Column<E, F, R> column, IdentifierStorage storage, String mode) {
        StringBuilder sb = new StringBuilder();
        sb.append(mode).append(OPEN_BRACKET);

        ManyArgumentsFunction sdb = (ManyArgumentsFunction) column;
        String separator = (String) sdb.getKeyValue(ColumnFunction.KEY_ARGUMENT);
        List<Object> objects = (List<Object>) sdb.getKeyValue(ColumnFunction.KEY_VALUES);

        int objSize = objects.size();

        String mediator = sdb.getMediator();
        String joiner = mediator == null ? separator : mediator;
        for (int i = 0; i < objSize; i++) {
            Object obj = objects.get(i);

            if (obj instanceof ColumnFunction cf) {
                sb.append(columnFunctionToExpression(cf, storage, true));
            } else if (obj instanceof Column col) {
                sb.append(storage.getIdentifierForColumn(dataBaseTarget, col));
            } else {
                sb.append(objectToSomeInFunctions(obj, storage));
            }
            if (i < objSize - 1) {
                sb.append(joiner);
            }
        }

        sb.append(CLOSED_BRACKET).append(SPACE);
        return sb;
    }

    @Override
    default String toCallProcedureSqlQuery(String procedureName, ProcedureParameters input, QueryTarget target) {
        return toBoundCallProcedureSqlQuery(procedureName, input, target).sql();
    }

    /**
     * {@inheritDoc} A {@code java.util.Date} which is neither a timestamp, a time nor a SQL date is bound as a SQL
     * date, as its literal used to be written.
     */
    @Override
    default BoundSql toBoundCallProcedureSqlQuery(String procedureName, ProcedureParameters input, QueryTarget target) {
        List<Object> parameters = new ArrayList<>();
        StringJoiner arguments = new StringJoiner(COMMA);
        for (Object value : input.getValues()) {
            if (value == null) {
                arguments.add(NULL);
            } else {
                arguments.add(QUESTION_MARK);
                parameters.add(value.getClass() == Date.class ? new java.sql.Date(((Date) value).getTime()) : value);
            }
        }
        return new BoundSql("call " + procedureName + SPACE + OPEN_BRACKET + arguments + CLOSED_BRACKET, parameters);
    }

    /**
     * The frozen query with the given values of its parameters, see {@link #toBoundFrozenSqlQuery}.
     *
     * @return the SQL, with a {@code ?} placeholder per value
     */
    default String withParameters(FrozenQueryProvider frozenQueryProvider, List<Object> parameters) {
        return toBoundFrozenSqlQuery(frozenQueryProvider, parameters).sql();
    }

    /**
     * {@inheritDoc}
     * <p>
     * The values used to be written into the SQL as literals, escaped by doubling apostrophes only: on MySQL a
     * value such as {@code \' OR 1=1 -- } ended the literal and was run as SQL. Each value given is matched by
     * position with the query's parameters; a collection parameter takes a placeholder per element.
     */
    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    default BoundSql toBoundFrozenSqlQuery(FrozenQueryProvider frozenQueryProvider, List<Object> parameters) {

        List<ParameterInjectionPoint> injectionPoints = frozenQueryProvider.getQueryParametersInjectionPoints();

        if (injectionPoints.size() != parameters.size()) {
            throw new DaobabException("The number of parameters (%s) doesn't match the query's parameter count (%s)", injectionPoints.size(), parameters.size());
        }

        String frozenSql = frozenQueryProvider.getFrozenQuery();
        StringBuilder sql = new StringBuilder(frozenSql.length());
        List<Object> values = new ArrayList<>();
        int position = 0;
        int nextParameter = 0;

        //the frozen parameters follow the SQL: a value for each placeholder, an injection point for each marker
        for (Object frozenParameter : frozenQueryProvider.getFrozenParameters()) {
            if (!(frozenParameter instanceof ParameterInjectionPoint point)) {
                values.add(frozenParameter);
                continue;
            }
            String marker = parameterMarker(point.getParam());
            int markerAt = frozenSql.indexOf(marker, position);
            if (markerAt < 0) {
                throw new DaobabException("The frozen query has no marker of the parameter %s", point.getParam().getKey());
            }
            sql.append(frozenSql, position, markerAt);
            position = markerAt + marker.length();

            Object value = parameters.get(nextParameter++);
            TypeConverter typeConverter = point.getTypeConverter();
            if (point.getParam().isCollection()) {
                sql.append(convertCollection((Collection<?>) value, typeConverter, values));
            } else {
                sql.append(QUESTION_MARK);
                values.add(typeConverter == null || value == null ? value : typeConverter.convertWritingParameter(value));
            }
        }
        sql.append(frozenSql, position, frozenSql.length());

        BoundSql rv = new BoundSql(sql.toString(), values);
        DataBaseQueryBase<?, ?> query = frozenQueryProvider.unfreeze();
        QueryTarget target = query.getTarget();
        if (target.getShowSql() || query.isLogQueryEnabled()) {
            target.getLog().info(rv.sql());
        } else {
            target.getLog().debug(rv.sql());
        }
        return rv;
    }

}
