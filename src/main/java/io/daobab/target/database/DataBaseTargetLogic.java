package io.daobab.target.database;

import io.daobab.creation.EntityBuilder;
import io.daobab.creation.EntityCreator;
import io.daobab.error.DaobabEntityCreationException;
import io.daobab.error.DaobabException;
import io.daobab.error.DaobabSQLException;
import io.daobab.error.MandatoryWhere;
import io.daobab.model.*;
import io.daobab.parser.ParserNumber;
import io.daobab.query.base.QuerySpecialParameters;
import io.daobab.target.buffer.single.Entities;
import io.daobab.target.buffer.single.EntityList;
import io.daobab.target.buffer.single.PlateBuffer;
import io.daobab.target.database.connection.BoundSql;
import io.daobab.target.database.connection.ConnectionGateway;
import io.daobab.target.database.connection.QueryResolverTransmitter;
import io.daobab.target.database.connection.ResultSetReader;
import io.daobab.target.database.converter.*;
import io.daobab.target.database.converter.type.DatabaseTypeConverter;
import io.daobab.target.database.converter.type.TypeConverterPKBased;
import io.daobab.target.database.converter.type.TypeConverterPKBasedList;
import io.daobab.target.database.meta.MetaData;
import io.daobab.target.database.query.*;
import io.daobab.target.database.query.frozen.FrozenDataBaseQueryEntity;
import io.daobab.target.database.query.frozen.FrozenDataBaseQueryField;
import io.daobab.target.database.query.frozen.FrozenDataBaseQueryPlate;
import io.daobab.target.database.transaction.OpenTransactionDataBaseTargetImpl;
import io.daobab.target.protection.AccessProtector;
import io.daobab.target.protection.OperationType;
import io.daobab.target.statistic.StatisticCollectorProvider;
import io.daobab.transaction.Propagation;

import javax.sql.DataSource;
import java.lang.reflect.InvocationTargetException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;

import static java.lang.String.format;

/**
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public interface DataBaseTargetLogic extends QueryResolverTransmitter, QueryTarget, TransactionalTarget, StatisticCollectorProvider {

    default OpenTransactionDataBaseTargetImpl beginTransaction() {
        return TransactionalTarget.super.beginTransaction();
    }

    String getDataBaseProductName();

    ResultSetReader getResultSetReader();

    void setShowSql(boolean enable);

    DataSource getDataSource();

    MetaData getMetaData();

    @Override
    AccessProtector getAccessProtector();

    /**
     * Whether a connection handed out by {@link #getConnection()} belongs to the operation that asked for it, so
     * that operation has to commit and close it itself.
     * <p>
     * A target running an open transaction
     * ({@link io.daobab.target.database.transaction.OpenedTransactionDataBaseTarget}) keeps a single connection
     * for the whole transaction and closes it on {@code commit()}/{@code rollback()}, so every query running
     * inside it has to leave that connection alone - otherwise the first statement would commit and close the
     * transaction out from under the next one.
     *
     * @return {@code true} when the caller owns the connection, {@code false} when it is borrowed from an open
     * transaction
     */
    default boolean ownsConnection() {
        return !isTransactionActive();
    }

    /**
     * Closes the connection, but only when this target {@link #ownsConnection() owns} it. A connection borrowed
     * from an open transaction is left untouched - the transaction closes it itself.
     */
    default void closeConnection(Connection connection) {
        if (ownsConnection()) {
            closeConnectionPsychically(connection);
        }
    }

    default Connection getConnection() {
        return openConnection();
    }

    default void closeConnectionPsychically(Connection connection) {
        try {
            if (getLog().isDebugEnabled()) {
                getLog().debug(format("Start closeConnectionIfOpen (connection = %s)", connection));
            }
            if (connection == null) {
                if (getLog().isDebugEnabled()) {
                    getLog().debug("Cannot close null connection");
                }
            } else {
                if (connection.isClosed()) {
                    if (getLog().isDebugEnabled()) {
                        getLog().debug("Cannot close already closed connection");
                    }
                } else {
                    connection.close();
                }
            }
        } catch (SQLException e) {
            throw new DaobabSQLException(e);
        } finally {
            if (getLog().isDebugEnabled()) {
                getLog().debug("Finish closeConnectionIfOpen");
            }
        }
    }

    default Connection openConnection() {
        try {
            getLog().debug("Start getConnection");
            Connection connection = getDataSource().getConnection();
            getLog().debug(format("Connection retrieved: %s", connection));
            return connection;
        } catch (SQLException e) {
            throw new DaobabSQLException("Error while retrieving connection from datasource", e);
        } finally {
            getLog().debug("Finish getConnection");
        }
    }


    default <E extends Entity> int delete(DataBaseQueryDelete<E> query, boolean transaction) {
        getAccessProtector().validateEntityAllowedFor(query.getEntityName(), OperationType.DELETE);
        if (query.getWhereWrapper() == null) {
            throw new MandatoryWhere();
        }
        Connection conn = null;
        boolean commit = false;
        boolean autoCommitTurnedOff = false;
        if (isStatisticCollectingEnabled()) getStatisticCollector().send(query);
        try {
            conn = getConnection();
            if (transaction && ownsConnection()) {
                autoCommitTurnedOff = ConnectionGateway.turnAutoCommitOff(conn);
            }
            if (query.getEntity() != null) query.getEntity().beforeDelete(this);
            BoundSql boundSql = toBoundDeleteSqlQuery(query);
            query.setSentQuery(boundSql.sql());
            int rv = getResultSetReader().execute(boundSql.sql(), boundSql.parameters(), conn, this);
            if (query.getEntity() != null) query.getEntity().afterDelete(this);
            if (isStatisticCollectingEnabled()) getStatisticCollector().received(query, 1);
            commit = true;
            return rv;
        } catch (SQLException e) {
            if (isStatisticCollectingEnabled()) getStatisticCollector().error(query, e);
            throw new DaobabSQLException(e);
        } finally {
            finalConnectionClose(conn, transaction, commit, autoCommitTurnedOff);
        }
    }

    default <E extends Entity> int update(DataBaseQueryUpdate<E> query, boolean transaction) {
        getAccessProtector().validateEntityAllowedFor(query.getEntityName(), OperationType.UPDATE);
        if (query.getWhereWrapper() == null) {
            throw new MandatoryWhere();
        }
        Connection conn = null;
        boolean commit = false;
        boolean autoCommitTurnedOff = false;
        if (isStatisticCollectingEnabled()) getStatisticCollector().send(query);
        try {
            conn = getConnection();
            if (transaction && ownsConnection()) {
                autoCommitTurnedOff = ConnectionGateway.turnAutoCommitOff(conn);
            }
            if (query.getEntity() != null) query.getEntity().beforeUpdate(this);
            QuerySpecialParameters q = toUpdateSqlQuery(query);
            query.setSentQuery(q.getQuery().toString());
            int rv = getResultSetReader().executeUpdate(q, conn);
            if (query.getEntity() != null) query.getEntity().afterUpdate(this);
            if (isStatisticCollectingEnabled()) getStatisticCollector().received(query, 1);
            commit = true;
            return rv;
        } catch (SQLException e) {
            if (isStatisticCollectingEnabled()) getStatisticCollector().error(query, e);
            throw new DaobabSQLException(e);
        } finally {
            finalConnectionClose(conn, transaction, commit, autoCommitTurnedOff);
        }
    }

    @SuppressWarnings({"java:S3740", "unchecked", "rawtypes"})
    default <E extends Entity> E insert(DataBaseQueryInsert<E> query, boolean transaction) {
        getAccessProtector().validateEntityAllowedFor(query.getEntityName(), OperationType.INSERT);
        Connection conn = null;
        PrimaryKey pk = null;
        boolean commit = false;
        boolean autoCommitTurnedOff = false;
        if (isStatisticCollectingEnabled()) getStatisticCollector().send(query);
        try {
            conn = getConnection();
            if (transaction && ownsConnection()) {
                autoCommitTurnedOff = ConnectionGateway.turnAutoCommitOff(conn);
            }
            if (query.isPkResolved()) {
                pk = (PrimaryKey) query.getEntity();
                if (pk.getIdGeneratorType().equals(IdGeneratorType.SEQUENCE)) {
                    query.setPkNo(getResultSetReader().getSequenceNextId(conn, query.getSequenceName(), pk.colID().getFieldClass()));
                }
            }

            QuerySpecialParameters insertQueryParameters = toInsertSqlQuery(query);

            query.setSentQuery(insertQueryParameters.getQuery().toString());

            if (pk != null && pk.getIdGeneratorType().equals(IdGeneratorType.SEQUENCE)) {
                getResultSetReader().executeUpdate(insertQueryParameters, conn);
            } else {
                Object pkAfterInsert = getResultSetReader().executeInsert(insertQueryParameters, conn, this, query.isPkResolved() ? ((PrimaryKey) query.getEntity()).colID() : null);
                if (pkAfterInsert != null) {
                    query.setPkNo(pkAfterInsert);
                }

            }

            if (query.isPkResolved() && pk != null && query.getPkNo() != null) {
                pk = (PrimaryKey) pk.setId(query.getPkNo());
            }

            query.getEntity().afterInsert(this);
            if (isStatisticCollectingEnabled()) getStatisticCollector().received(query, 1);
            commit = true;
            return (E) pk;
        } catch (SQLException e) {
            if (isStatisticCollectingEnabled()) getStatisticCollector().error(query, e);
            throw new DaobabSQLException(e);
        } finally {
            finalConnectionClose(conn, transaction, commit, autoCommitTurnedOff);
        }
    }

    default void finalConnectionClose(Connection conn, boolean transaction) {
        finalConnectionClose(conn, transaction, true);
    }

    /**
     * Runs the delete under the requested {@link Propagation}. Defaulted here so a plain target and an
     * {@link io.daobab.target.database.transaction.OpenedTransactionDataBaseTarget} resolve the propagation
     * against themselves - an open transaction reports {@link #isTransactionActive()}, so the work stays on its
     * connection instead of being handed to a fresh one.
     */
    @Override
    default <E extends Entity> int delete(DataBaseQueryDelete<E> query, Propagation propagation) {
        //checked before the propagation is resolved: inside a transaction started for the statement the
        //refusal would reach the caller wrapped into "Transaction related exception", not as itself
        getAccessProtector().validateEntityAllowedFor(query.getEntityName(), OperationType.DELETE);
        if (query.getWhereWrapper() == null) {
            throw new MandatoryWhere();
        }
        return handleTransactionalTarget(this, propagation, (target, transaction) -> ((QueryDataBaseHandler) target).delete(query, transaction));
    }

    /** Runs the update under the requested {@link Propagation}. See {@link #delete(DataBaseQueryDelete, Propagation)}. */
    @Override
    default <E extends Entity> int update(DataBaseQueryUpdate<E> query, Propagation propagation) {
        getAccessProtector().validateEntityAllowedFor(query.getEntityName(), OperationType.UPDATE);
        if (query.getWhereWrapper() == null) {
            throw new MandatoryWhere();
        }
        return handleTransactionalTarget(this, propagation, (target, transaction) -> ((QueryDataBaseHandler) target).update(query, transaction));
    }

    /** Runs the insert under the requested {@link Propagation}. See {@link #delete(DataBaseQueryDelete, Propagation)}. */
    @Override
    default <E extends Entity> E insert(DataBaseQueryInsert<E> query, Propagation propagation) {
        getAccessProtector().validateEntityAllowedFor(query.getEntityName(), OperationType.INSERT);
        return handleTransactionalTarget(this, propagation, (target, transaction) -> ((QueryDataBaseHandler) target).insert(query, transaction));
    }

    /**
     * Ends the work done on the connection without touching its autoCommit, see
     * {@link #finalConnectionClose(Connection, boolean, boolean, boolean)}.
     */
    default void finalConnectionClose(Connection conn, boolean transaction, boolean commit) {
        finalConnectionClose(conn, transaction, commit, false);
    }

    /**
     * Ends the work done on the connection: a transactional call is committed when {@code commit} is set and
     * rolled back otherwise, and the connection is closed either way. A statement that threw must never be
     * committed, so the callers pass {@code false} whenever the operation did not run to its end.
     *
     * @param conn                the connection to finish with, may be {@code null}
     * @param transaction         whether the operation ran inside a transaction of its own
     * @param commit              {@code true} to commit that transaction, {@code false} to roll it back
     * @param autoCommitTurnedOff what {@link ConnectionGateway#turnAutoCommitOff} returned when the transaction
     *                            started: autoCommit is turned back on before the connection goes back to the pool
     */
    default void finalConnectionClose(Connection conn, boolean transaction, boolean commit, boolean autoCommitTurnedOff) {
        if (!ownsConnection()) {
            //the connection is borrowed from an open transaction: that transaction decides when to commit and
            //when to close. A failed statement simply propagates, leaving the decision to the transaction owner.
            return;
        }
        if (conn != null) {
            //closed whatever ending the transaction throws: a failed rollback used to skip the close and leak it
            try (conn) {
                if (transaction) {
                    ConnectionGateway.endTransaction(conn, commit, autoCommitTurnedOff);
                }
            } catch (SQLException e) {
                throw new DaobabSQLException(e);
            }
        }
    }

    @SuppressWarnings({"java:S3776"})
    @Override
    default <E extends Entity, F> F readField(DataBaseQueryField<E, F> query) {
        getAccessProtector().removeViolatedInfoColumns3(query.getFields(), OperationType.READ);
        return doSthOnConnection(query, (s, conn) -> {
            if (s.getFields() == null || s.getFields().isEmpty()) {
                throw new DaobabException("Query points at no column to return");
            }

            ResultSetReader rsReader = getResultSetReader();
            PreparedStatement stmt = null;
            if (isStatisticCollectingEnabled()) getStatisticCollector().send(query);
            try {
                BoundSql boundSql = toBoundSqlQuery(s);
                query.setSentQuery(boundSql.sql());
                stmt = conn.prepareStatement(boundSql.sql());
                rsReader.bindParameters(stmt, boundSql.parameters());
                ResultSet rs = stmt.executeQuery();

                Column column = s.getFields().getFirst().getColumn();
                DatabaseTypeConverter<?, ?> typeConverter = query.getTarget().getConverterManager().getConverter(column).orElse(null);

                if (rs.next()) {
                    if (isStatisticCollectingEnabled()) getStatisticCollector().received(query, 1);
                    return rsReader.readCell(typeConverter, rs, 1, column);
                }
                if (isStatisticCollectingEnabled()) getStatisticCollector().received(query, 0);
                return null;
            } catch (SQLException e) {
                if (isStatisticCollectingEnabled()) getStatisticCollector().error(query, e);
                throw new DaobabSQLException(e);
            } finally {
                rsReader.closeStatement(stmt, this);
            }
        });
    }


    @Override
    default <E extends Entity, F> F readField(FrozenDataBaseQueryField<E, F> frozenQuery, List<Object> parameters, Column<?, ?, ?> column, DatabaseTypeConverter<?, ?> typeConverter) {
        return doSthOnConnection(frozenQuery, (s, conn) -> {

            if (isStatisticCollectingEnabled()) getStatisticCollector().send(frozenQuery);

            ResultSetReader rsReader = getResultSetReader();
            PreparedStatement stmt = null;
            try {
                BoundSql boundSql = toBoundFrozenSqlQuery(frozenQuery, parameters);
                frozenQuery.setSentQuery(boundSql.sql());
                stmt = conn.prepareStatement(boundSql.sql());
                getResultSetReader().bindParameters(stmt, boundSql.parameters());
                ResultSet rs = stmt.executeQuery();

                if (rs.next()) {
                    if (isStatisticCollectingEnabled()) getStatisticCollector().received(frozenQuery, 1);
                    return rsReader.readCell(typeConverter, rs, 1, column);
                }
                if (isStatisticCollectingEnabled()) getStatisticCollector().received(frozenQuery,0);
                return null;
            } catch (SQLException e) {
                if (isStatisticCollectingEnabled()) getStatisticCollector().error(frozenQuery, e);
                throw new DaobabSQLException(e);
            } finally {
                rsReader.closeStatement(stmt, this);
            }
        });
    }

    @Override
    default <E extends Entity, F> List<F> readFieldList(DataBaseQueryField<E, F> query) {
        getAccessProtector().removeViolatedInfoColumns3(query.getFields(), OperationType.READ);
        return doSthOnConnection(query, (s, conn) -> {

            if (isStatisticCollectingEnabled()) getStatisticCollector().send(query);
            if (s.getFields() == null || s.getFields().isEmpty()) {
                throw new DaobabException("Query points at no column to return");
            }

            ResultSetReader rsReader = getResultSetReader();
            PreparedStatement stmt = null;
            List<F> rv = new ArrayList<>();
            try {
                BoundSql boundSql = toBoundSqlQuery(s);
                query.setSentQuery(boundSql.sql());
                stmt = conn.prepareStatement(boundSql.sql());
                rsReader.bindParameters(stmt, boundSql.parameters());
                ResultSet rs = stmt.executeQuery();
                Column<?, ?, ?> column = s.getFields().getFirst().getColumn();

                DatabaseTypeConverter<?, ?> optype = query.getTarget().getConverterManager().getConverter(column).orElse(null);

                while (rs.next()) {
                    rv.add(rsReader.readCell(optype, rs, 1, column));
                }
                if (isStatisticCollectingEnabled()) getStatisticCollector().received(query, rv.size());
                return rv;
            } catch (SQLException e) {
                if (isStatisticCollectingEnabled()) getStatisticCollector().error(query, e);
                throw new DaobabSQLException(e);
            } finally {
                rsReader.closeStatement(stmt, this);
            }
        });
    }

    @Override
    default <E extends Entity, F> List<F> readFieldList(FrozenDataBaseQueryField<E, F> frozenQuery, List<Object> parameters, Column<?, ?, ?> column, DatabaseTypeConverter<?, ?> typeConverter) {
        return doSthOnConnection(frozenQuery, (s, conn) -> {

            if (isStatisticCollectingEnabled()) getStatisticCollector().send(frozenQuery);

            ResultSetReader rsReader = getResultSetReader();
            PreparedStatement stmt = null;
            List<F> rv = new ArrayList<>();
            try {
                BoundSql boundSql = toBoundFrozenSqlQuery(frozenQuery, parameters);
                frozenQuery.setSentQuery(boundSql.sql());
                stmt = conn.prepareStatement(boundSql.sql());
                getResultSetReader().bindParameters(stmt, boundSql.parameters());
                ResultSet rs = stmt.executeQuery();

                while (rs.next()) {
                    rv.add(rsReader.readCell(typeConverter, rs, 1, column));
                }
                if (isStatisticCollectingEnabled()) getStatisticCollector().received(frozenQuery, rv.size());
                return rv;
            } catch (SQLException e) {
                if (isStatisticCollectingEnabled()) getStatisticCollector().error(frozenQuery, e);
                throw new DaobabSQLException(e);
            } finally {
                rsReader.closeStatement(stmt, this);
            }
        });
    }

    @SuppressWarnings("java:S3776")
    @Override
    default <E extends Entity> Entities<E> readEntityList(DataBaseQueryEntity<E> query) {
        getAccessProtector().validateEntityAllowedFor(query.getEntityName(), OperationType.READ);
        getAccessProtector().removeViolatedInfoColumns3(query.getFields(), OperationType.READ);
        return doSthOnConnection(query, (entityQuery, conn) -> {

            if (isStatisticCollectingEnabled()) getStatisticCollector().send(entityQuery);
            Class<E> clazz = entityQuery.getEntityClass();

            PreparedStatement stmt = null;
            List<E> rv = new ArrayList<>();
            ResultSetReader rsReader = getResultSetReader();
            try {
                BoundSql boundSql = toBoundSqlQuery(entityQuery);
                entityQuery.setSentQuery(boundSql.sql());
                stmt = conn.prepareStatement(boundSql.sql());
                rsReader.bindParameters(stmt, boundSql.parameters());
                ResultSet rs = stmt.executeQuery();

                E entityInstance = EntityCreator.createEntity(clazz);

                List<TableColumn> columns = entityQuery.getFields();
                Column[] columnsArray = new Column[columns.size()];

                for (int i = 0; i < columns.size(); i++) {
                    columnsArray[i] = columns.get(i).getColumn();
                }
                DatabaseTypeConverter<?, ?>[] typeConvertersArr = new DatabaseTypeConverter<?, ?>[columns.size()];

                for (int i = 0; i < columns.size(); i++) {
                    DatabaseTypeConverter<?, ?> typeConverter = query.getTarget().getConverterManager().getConverter(columnsArray[i]).orElse(null);

                    if (typeConverter instanceof TypeConverterPKBased) {
                        typeConvertersArr[i] = new TypeConverterPrimaryKeyToOneCache((TypeConverterPKBased) typeConverter);
                    } else if (typeConverter instanceof TypeConverterPKBasedList) {
                        typeConvertersArr[i] = new TypeConverterPrimaryKeyToManyCache(this, (TypeConverterPKBasedList) typeConverter, entityInstance, (Entity) columnsArray[i].getInnerTypeClass().getDeclaredConstructor().newInstance());
                    } else {
                        typeConvertersArr[i] = typeConverter;
                    }
                }

                EntityBuilder<E> builder = EntityCreator.builder(clazz, columns.size());

                while (rs.next()) {

                    for (int i = 0; i < columns.size(); i++) {
                        Column col = columnsArray[i];
                        if (typeConvertersArr[i].isEntityConverter()) {
                            rsReader.readCell((KeyableCache) typeConvertersArr[i], rs, i + 1, columnsArray[i], e -> builder.add(col, e));
                        } else {
                            builder.add(col, rsReader.readCell(typeConvertersArr[i], rs, i + 1, columnsArray[i]));
                        }
                    }

                    E entity = builder.build();
                    entity.afterSelect(this);
                    rv.add(entity);
                }

                for (int i = 0; i < columns.size(); i++) {
                    if (typeConvertersArr[i].isEntityConverter()) {
                        EntityConverter entityConverter = (EntityConverter) typeConvertersArr[i];
                        entityConverter.readEntities();
                        entityConverter.applyEntities();
                    } else if (typeConvertersArr[i].isEntityListConverter()) {
                        EntityListConverter entityConverter = (EntityListConverter) typeConvertersArr[i];
                        entityConverter.readEntities(rv);
                        entityConverter.applyEntities();
                    }


                }

                if (isStatisticCollectingEnabled()) getStatisticCollector().received(entityQuery, rv.size());
                return new EntityList<>(rv, clazz);
            } catch (SQLException e) {
                if (isStatisticCollectingEnabled()) getStatisticCollector().error(query, e);
                throw new DaobabSQLException(e);
            } catch (IllegalAccessException | InstantiationException | NoSuchMethodException |
                     InvocationTargetException e1) {
                if (isStatisticCollectingEnabled()) getStatisticCollector().error(query, e1);
                throw new DaobabEntityCreationException(clazz, e1);
            } finally {
                rsReader.closeStatement(stmt, this);
            }
        });
    }

    @Override
    default <E extends Entity> Entities<E> readEntityList(FrozenDataBaseQueryEntity<E> frozenQuery, List<Object> parameters, DatabaseTypeConverter<?, ?>[] typeConvertersArr) {
        return doSthOnConnection(frozenQuery, (frozen, conn) -> {
            if (isStatisticCollectingEnabled()) getStatisticCollector().send(frozen);
            Class<E> clazz = frozen.getEntityClass();

            PreparedStatement stmt = null;
            List<E> rv = new ArrayList<>();
            ResultSetReader rsReader = getResultSetReader();
            try {
                BoundSql boundSql = toBoundFrozenSqlQuery(frozenQuery, parameters);
                frozen.setSentQuery(boundSql.sql());
                stmt = conn.prepareStatement(boundSql.sql());
                getResultSetReader().bindParameters(stmt, boundSql.parameters());
                ResultSet rs = stmt.executeQuery();

                List<TableColumn> columns = frozen.unfreeze().getFields();
                Column[] columnsArray = new Column[columns.size()];

                for (int i = 0; i < columns.size(); i++) {
                    columnsArray[i] = columns.get(i).getColumn();
                }

                while (rs.next()) {


                    EntityBuilder<E> builder = EntityCreator.builder(clazz);

                    for (int i = 0; i < columns.size(); i++) {
                        Column col = columnsArray[i];
                        if (typeConvertersArr[i].isEntityConverter()) {
                            rsReader.readCell((KeyableCache) typeConvertersArr[i], rs, i + 1, col, e -> builder.add(col, e));
                        } else {
                            builder.add(col, rsReader.readCell(typeConvertersArr[i], rs, i + 1, col));
                        }
                    }

                    E entity = builder.build();

                    entity.afterSelect(this);
                    rv.add(entity);
                }

                for (int i = 0; i < columns.size(); i++) {
                    if (typeConvertersArr[i].isEntityConverter()) {
                        EntityConverter entityConverter = (EntityConverter) typeConvertersArr[i];
                        entityConverter.readEntities();
                        entityConverter.applyEntities();
                    } else if (typeConvertersArr[i].isEntityListConverter()) {
                        EntityListConverter entityConverter = (EntityListConverter) typeConvertersArr[i];
                        entityConverter.readEntities(rv);
                        entityConverter.applyEntities();
                    }
                }

                if (isStatisticCollectingEnabled()) getStatisticCollector().received(frozen, rv.size());
                return new EntityList<>(rv, clazz);
            } catch (SQLException e) {
                if (isStatisticCollectingEnabled()) getStatisticCollector().error(frozenQuery, e);
                throw new DaobabSQLException(e);
//            } catch (IllegalAccessException | InstantiationException | NoSuchMethodException |
//                     InvocationTargetException e1) {
//                if (isStatisticCollectingEnabled()) getStatisticCollector().error(frozenQuery, e1);
//                throw new DaobabEntityCreationException(clazz, e1);
            } finally {
                rsReader.closeStatement(stmt, this);
            }
        });
    }

    @Override
    default <E extends Entity> E readEntity(FrozenDataBaseQueryEntity<E> frozenQuery, List<Object> parameters, DatabaseTypeConverter<?, ?>[] typeConvertersArr) {

        return doSthOnConnection(frozenQuery, (frozen, conn) -> {

            if (isStatisticCollectingEnabled()) getStatisticCollector().send(frozen);
            ResultSetReader rsReader = getResultSetReader();
            Class<E> clazz = frozen.getEntityClass();
            PreparedStatement stmt = null;
            try {
                BoundSql boundSql = toBoundFrozenSqlQuery(frozenQuery, parameters);
                frozen.setSentQuery(boundSql.sql());
                stmt = conn.prepareStatement(boundSql.sql());
                getResultSetReader().bindParameters(stmt, boundSql.parameters());
                ResultSet rs = stmt.executeQuery();

                if (rs.next()) {

                    E entity = rsReader.readEntity(this, rs, clazz, frozen.unfreeze().getFields());
                    entity.afterSelect(this);
                    if (isStatisticCollectingEnabled()) getStatisticCollector().received(frozen, 1);
                    return entity;
                }
                if (isStatisticCollectingEnabled()) getStatisticCollector().received(frozen, 0);
                return null;
            } catch (SQLException e) {
                if (isStatisticCollectingEnabled()) getStatisticCollector().error(frozen, e);
                throw new DaobabSQLException(e);
            } finally {
                rsReader.closeStatement(stmt, this);
            }
        });
    }


    @Override
    default <E extends Entity> E readEntity(DataBaseQueryEntity<E> query) {

        getAccessProtector().validateEntityAllowedFor(query.getEntityName(), OperationType.READ);
        getAccessProtector().removeViolatedInfoColumns3(query.getFields(), OperationType.READ);

        return doSthOnConnection(query, (queryEntity, conn) -> {

            if (isStatisticCollectingEnabled()) getStatisticCollector().send(queryEntity);
            ResultSetReader rsReader = getResultSetReader();
            Class<E> clazz = queryEntity.getEntityClass();
            PreparedStatement stmt = null;
            try {
                BoundSql boundSql = toBoundSqlQuery(queryEntity);
                queryEntity.setSentQuery(boundSql.sql());
                stmt = conn.prepareStatement(boundSql.sql());
                rsReader.bindParameters(stmt, boundSql.parameters());
                ResultSet rs = stmt.executeQuery();

                if (rs.next()) {
                    E entity = rsReader.readEntity(query.getTarget(), rs, clazz, queryEntity.getFields());
                    entity.afterSelect(this);
                    if (isStatisticCollectingEnabled()) getStatisticCollector().received(queryEntity, 1);
                    return entity;
                }
                if (isStatisticCollectingEnabled()) getStatisticCollector().received(queryEntity, 0);
                return null;
            } catch (SQLException e) {
                if (isStatisticCollectingEnabled()) getStatisticCollector().error(queryEntity, e);
                throw new DaobabSQLException(e);
            } finally {
                rsReader.closeStatement(stmt, this);
            }
        });
    }

    /**
     * Reads a single row of the entity query and maps it onto the given record type, positionally: the query's
     * selected columns are assigned to the record components in order (the first selected column to the first
     * record component, and so on). The number of selected columns must match the number of record components,
     * otherwise a {@link DaobabException} is thrown. Returns {@code null} when the query matches no row.
     *
     * @param query       the entity query whose (first) row is read
     * @param recordClass the record type to instantiate; its components must line up with the selected columns
     * @param <E>         the entity type
     * @param <R>         the record type
     * @return the record built from the row, or {@code null} when there is no row
     */
    default <E extends Entity, R extends Record> R readRecordPlate(DataBaseQueryEntity<E> query, Class<R> recordClass) {
        List<TableColumn> fields = new ArrayList<>(query.getFields());
        RecordMapper.validateComponentCount(recordClass, fields.size());

        E entity = readEntity(query);
        if (entity == null) {
            return null;
        }
        return RecordMapper.fromEntity(entity, fields, recordClass);
    }

    /**
     * Reads every row of the entity query and maps each onto the given record type - the list counterpart of
     * {@link #readRecordPlate(DataBaseQueryEntity, Class)}. The query's selected columns are assigned to the record
     * components positionally, and the number of selected columns must match the number of record components,
     * otherwise a {@link DaobabException} is thrown.
     *
     * @param query       the entity query whose rows are read
     * @param recordClass the record type to instantiate; its components must line up with the selected columns
     * @param <E>         the entity type
     * @param <R>         the record type
     * @return the records built from the rows, in row order (empty when the query matches nothing)
     */
    default <E extends Entity, R extends Record> List<R> readRecordList(DataBaseQueryEntity<E> query, Class<R> recordClass) {
        List<TableColumn> fields = new ArrayList<>(query.getFields());
        RecordMapper.validateComponentCount(recordClass, fields.size());

        Entities<E> entities = readEntityList(query);
        List<R> rv = new ArrayList<>(entities.size());
        for (E entity : entities) {
            rv.add(RecordMapper.fromEntity(entity, fields, recordClass));
        }
        return rv;
    }

    default <T, I> T doSthOnConnection(I functionInput, BiFunction<? super I, Connection, ? extends T> function) {
        Connection conn = null;
        try {
            conn = getConnection();
            return function.apply(functionInput, conn);
        } finally {
            closeConnection(conn);
        }
    }


    default Plate readPlate(FrozenDataBaseQueryPlate frozenQuery, List<Object> parameters, DatabaseTypeConverter<?, ?>[] typeConverters) {
        return doSthOnConnection(frozenQuery, (frozen, conn) -> {
            PreparedStatement stmt = null;
            ResultSetReader rsReader = getResultSetReader();
            if (isStatisticCollectingEnabled()) getStatisticCollector().send(frozen);

            try {
                BoundSql boundSql = toBoundFrozenSqlQuery(frozenQuery, parameters);
                frozen.setSentQuery(boundSql.sql());
                stmt = conn.prepareStatement(boundSql.sql());
                getResultSetReader().bindParameters(stmt, boundSql.parameters());
                ResultSet rs = stmt.executeQuery();

                if (rs.next()) {
                    Plate plate = rsReader.readPlate(rs, frozen.getFields(), typeConverters);
                    if (isStatisticCollectingEnabled()) getStatisticCollector().received(frozen, 1);
                    return plate;
                }
                if (isStatisticCollectingEnabled()) getStatisticCollector().received(frozen, 0);
                return null;
            } catch (SQLException e) {
                if (isStatisticCollectingEnabled()) getStatisticCollector().error(frozen, e);
                throw new DaobabSQLException(e);
            } finally {
                rsReader.closeStatement(stmt, this);
            }
        });
    }


    default Plate readPlate(DataBaseQueryPlate query) {
        getAccessProtector().removeViolatedInfoColumns(query.getFields(), OperationType.READ);
        return doSthOnConnection(query, (queryPlate, conn) -> {
            PreparedStatement stmt = null;
            ResultSetReader rsReader = getResultSetReader();
            if (isStatisticCollectingEnabled()) getStatisticCollector().send(queryPlate);

            DatabaseTypeConverter<?, ?>[] typeConverters = new DatabaseTypeConverter<?, ?>[queryPlate.getFields().size()];

            for (int i = 0; i < queryPlate.getFields().size(); i++) {
                typeConverters[i] = queryPlate.getTarget().getConverterManager().getConverter(queryPlate.getFields().get(i).getColumn()).orElse(null);
            }

            try {
                BoundSql boundSql = toBoundSqlQuery(queryPlate);
                queryPlate.setSentQuery(boundSql.sql());
                stmt = conn.prepareStatement(boundSql.sql());
                rsReader.bindParameters(stmt, boundSql.parameters());
                ResultSet rs = stmt.executeQuery();

                if (rs.next()) {
                    Plate plate = rsReader.readPlate(rs, queryPlate.getFields(), typeConverters);
                    if (isStatisticCollectingEnabled()) getStatisticCollector().received(queryPlate, 1);
                    return plate;
                }
                if (isStatisticCollectingEnabled()) getStatisticCollector().received(queryPlate, 0);
                return null;
            } catch (SQLException e) {
                if (isStatisticCollectingEnabled()) getStatisticCollector().error(queryPlate, e);
                throw new DaobabSQLException(e);
            } finally {
                rsReader.closeStatement(stmt, this);
            }
        });
    }


    /**
     * Reads a single row of the query and maps it onto the given record type, positionally: the query's
     * selected columns are assigned to the record components in order (the first selected column to the first
     * record component, the second to the second, and so on). The number of selected columns must match the
     * number of record components, otherwise a {@link DaobabException} is thrown. Returns {@code null} when
     * the query matches no row.
     *
     * @param query       the plate query whose (first) row is read
     * @param recordClass the record type to instantiate; its components must line up with the selected columns
     * @param <R>         the record type
     * @return the record built from the row, or {@code null} when there is no row
     */
    default <R extends Record> R readRecordPlate(DataBaseQueryPlate query, Class<R> recordClass) {
        List<TableColumn> fields = new ArrayList<>(query.getFields());
        RecordMapper.validateComponentCount(recordClass, fields.size());

        Plate plate = readPlate(query);
        if (plate == null) {
            return null;
        }
        return RecordMapper.fromPlate(plate, fields, recordClass);
    }

    /**
     * Reads every row of the query and maps each onto the given record type - the list counterpart of
     * {@link #readRecordPlate(DataBaseQueryPlate, Class)}. The query's selected columns are assigned to the record
     * components positionally (the first selected column to the first record component, and so on), and the
     * number of selected columns must match the number of record components, otherwise a {@link DaobabException}
     * is thrown.
     *
     * @param query       the plate query whose rows are read
     * @param recordClass the record type to instantiate; its components must line up with the selected columns
     * @param <R>         the record type
     * @return the records built from the rows, in row order (empty when the query matches nothing)
     */
    default <R extends Record> List<R> readRecordPlateList(DataBaseQueryPlate query, Class<R> recordClass) {
        List<TableColumn> fields = new ArrayList<>(query.getFields());
        RecordMapper.validateComponentCount(recordClass, fields.size());

        PlateBuffer plates = readPlateList(query);
        List<R> rv = new ArrayList<>(plates.size());
        for (Plate plate : plates) {
            rv.add(RecordMapper.fromPlate(plate, fields, recordClass));
        }
        return rv;
    }


    @Override
    default PlateBuffer readPlateList(FrozenDataBaseQueryPlate frozenQuery, List<Object> parameters, DatabaseTypeConverter<?, ?>[] typeConverters) {
        List<TableColumn> fields = frozenQuery.getFields();

        getLog().debug("Start readPlateList");
        Connection conn = null;
        PreparedStatement stmt = null;
        if (isStatisticCollectingEnabled()) getStatisticCollector().send(frozenQuery);
        List<Plate> plateList = new ArrayList<>();
        ResultSetReader rsReader = getResultSetReader();

        try {
            conn = this.getConnection();
            BoundSql boundSql = toBoundFrozenSqlQuery(frozenQuery, parameters);
            frozenQuery.setSentQuery(boundSql.sql());
            stmt = conn.prepareStatement(boundSql.sql());
            getResultSetReader().bindParameters(stmt, boundSql.parameters());
            ResultSet rs = stmt.executeQuery();
            getLog().debug(format("readPlateList executed statement: %s", boundSql.sql()));

            while (rs.next()) {
                plateList.add(rsReader.readPlate(rs, fields, typeConverters));
            }

            if (isStatisticCollectingEnabled()) getStatisticCollector().received(frozenQuery, plateList.size());
            return new PlateBuffer(plateList);
        } catch (SQLException e) {
            if (isStatisticCollectingEnabled()) getStatisticCollector().error(frozenQuery, e);
            throw new DaobabSQLException(e);
        } finally {
            rsReader.closeStatement(stmt, this);
            this.closeConnection(conn);
            getLog().debug("Finish readPlateList");
        }
    }


    @Override
    default PlateBuffer readPlateList(DataBaseQueryPlate query) {
        getAccessProtector().removeViolatedInfoColumns(query.getFields(), OperationType.READ);
        List<TableColumn> fields = query.getFields();

        getLog().debug("Start readPlateList");
        Connection conn = null;
        PreparedStatement stmt = null;
        if (isStatisticCollectingEnabled()) getStatisticCollector().send(query);
        List<Plate> rv = new ArrayList<>();
        ResultSetReader rsReader = getResultSetReader();

        Column[] columnsArray = new Column[fields.size()];
        for (int i = 0; i < fields.size(); i++) {
            columnsArray[i] = fields.get(i).getColumn();
        }
        DatabaseTypeConverter<?, ?>[] typeConvertersArr = new DatabaseTypeConverter<?, ?>[fields.size()];

        for (int i = 0; i < fields.size(); i++) {
            typeConvertersArr[i] = query.getTarget().getConverterManager().getConverter(columnsArray[i]).orElse(null);
        }

        try {
            conn = this.getConnection();
            BoundSql boundSql = toBoundSqlQuery(query);
            query.setSentQuery(boundSql.sql());
            stmt = conn.prepareStatement(boundSql.sql());
            rsReader.bindParameters(stmt, boundSql.parameters());
            ResultSet rs = stmt.executeQuery();
            getLog().debug(format("readPlateList executed statement: %s", boundSql.sql()));

            while (rs.next()) {
                rv.add(rsReader.readPlate(rs, fields, typeConvertersArr));
            }

            if (isStatisticCollectingEnabled()) getStatisticCollector().received(query, rv.size());
            return new PlateBuffer(rv);
        } catch (SQLException e) {
            if (isStatisticCollectingEnabled()) getStatisticCollector().error(query, e);
            throw new DaobabSQLException(e);
        } finally {
            rsReader.closeStatement(stmt, this);
            this.closeConnection(conn);
            getLog().debug("Finish readPlateList");
        }
    }

    default DaobabDataBaseMetaData getDataBaseMetaData() {
        return doSthOnConnection("", (nothing, c) -> {

            DaobabDataBaseMetaData rv = new DaobabDataBaseMetaData();

            try {
                rv.setDatabaseMajorVersion(ParserNumber.toString(c.getMetaData().getDatabaseMajorVersion()));
                rv.setDatabaseProductName(c.getMetaData().getDatabaseProductName());
                rv.setDriverName(c.getMetaData().getDriverName());
                rv.setDriverVersion(c.getMetaData().getDriverVersion());
                rv.setMaxConnections(c.getMetaData().getMaxConnections());

            } catch (SQLException e) {
                throw new DaobabSQLException(e);
            }
            return rv;
        });
    }

    default <O extends ProcedureParameters, I extends ProcedureParameters> O callProcedure(String name, I in, O outEmpty) {
        List<Column> columns = new ArrayList<>(outEmpty.getColumns());
        getAccessProtector().removeViolatedColumns(columns, OperationType.READ);
        BoundSql call = toBoundCallProcedureSqlQuery(name, in, this);
        String query = call.sql();

        return doSthOnConnection(query, (procedureSql, conn) -> {
            PreparedStatement stmt = null;
            String identifier = null;
            if (isStatisticCollectingEnabled()) {
                identifier = getStatisticCollector().sendProcedure(name);
            }
            try {
                stmt = conn.prepareStatement(procedureSql);
                getResultSetReader().bindParameters(stmt, call.parameters());

                ResultSet rs = stmt.executeQuery();

                if (rs.next()) {
                    O plate = getResultSetReader().readProcedure(rs, outEmpty);
                    if (isStatisticCollectingEnabled())
                        getStatisticCollector().receivedProcedure(name, identifier, procedureSql, outEmpty.getColumns().size());
                    return plate;
                }
                if (isStatisticCollectingEnabled())
                    getStatisticCollector().receivedProcedure(name, identifier, query, 0);
                return null;
            } catch (SQLException e) {
                if (isStatisticCollectingEnabled()) getStatisticCollector().errorProcedure(name, identifier, query, e);
                throw new DaobabSQLException(e);
            } finally {
                getResultSetReader().closeStatement(stmt, this);
            }
        });

    }
}
