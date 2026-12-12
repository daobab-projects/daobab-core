package io.daobab.target.database.connection;

import io.daobab.model.Entity;
import io.daobab.model.ProcedureParameters;
import io.daobab.query.base.QuerySpecialParameters;
import io.daobab.target.database.QueryTarget;
import io.daobab.target.database.query.DataBaseQueryBase;
import io.daobab.target.database.query.DataBaseQueryDelete;
import io.daobab.target.database.query.DataBaseQueryInsert;
import io.daobab.target.database.query.DataBaseQueryUpdate;
import io.daobab.target.database.query.frozen.FrozenQueryProvider;

import java.util.List;

/**
 * A technical interface to link some methods between SQLProducer and a target
 */
public interface QueryResolverTransmitter {

    <E extends Entity> String toDeleteSqlQuery(DataBaseQueryDelete<E> base);

    /** The delete statement together with the values of its placeholders. */
    <E extends Entity> BoundSql toBoundDeleteSqlQuery(DataBaseQueryDelete<E> base);

    /** The select statement together with the values of its placeholders. */
    <E extends Entity> BoundSql toBoundSqlQuery(DataBaseQueryBase<E, ?> base);

    String withParameters(FrozenQueryProvider frozenQueryProvider, List<Object> injectionPointList);

    /**
     * The frozen query with the given values of its {@link io.daobab.target.database.query.frozen.DaoParam}s,
     * every value bound to a placeholder rather than written into the SQL.
     */
    BoundSql toBoundFrozenSqlQuery(FrozenQueryProvider frozenQueryProvider, List<Object> parameters);

    <E extends Entity> QuerySpecialParameters toInsertSqlQuery(DataBaseQueryInsert<E> base);

    <E extends Entity> QuerySpecialParameters toUpdateSqlQuery(DataBaseQueryUpdate<E> base);

    String toCallProcedureSqlQuery(String procedureName, ProcedureParameters input, QueryTarget queryTarget);

    /** The procedure call with every argument but {@code null} bound to a placeholder. */
    BoundSql toBoundCallProcedureSqlQuery(String procedureName, ProcedureParameters input, QueryTarget queryTarget);
}
