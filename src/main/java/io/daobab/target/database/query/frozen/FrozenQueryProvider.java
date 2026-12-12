package io.daobab.target.database.query.frozen;

import io.daobab.internallogger.ILoggerBean;
import io.daobab.query.base.StatisticQuery;
import io.daobab.target.database.query.DataBaseQueryBase;

import java.util.List;

public interface FrozenQueryProvider extends StatisticQuery, ILoggerBean {

    String getFrozenQuery();

    List<ParameterInjectionPoint> getQueryParametersInjectionPoints();

    /**
     * What is bound to the frozen query, in SQL order: the value of each {@code ?} placeholder, and an
     * {@link ParameterInjectionPoint} in place of each parameter whose value is given when the query is run.
     */
    List<Object> getFrozenParameters();

    @SuppressWarnings("rawtypes")
    DataBaseQueryBase unfreeze();


}
