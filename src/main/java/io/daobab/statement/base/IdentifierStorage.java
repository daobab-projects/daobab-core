package io.daobab.statement.base;

import io.daobab.converter.TypeConverter;
import io.daobab.error.DaobabException;
import io.daobab.error.MandatoryEntity;
import io.daobab.model.Column;
import io.daobab.model.ColumnHaving;
import io.daobab.target.database.QueryTarget;
import io.daobab.target.database.query.frozen.DaoParam;
import io.daobab.target.database.query.frozen.ParameterInjectionPoint;

import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Identifier storage for sql queries
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public final class IdentifierStorage {

    static final String IDENTIFIER = "ihs";
    private final AtomicInteger count = new AtomicInteger();
    private final Map<String, String> queryIdentifiers = new HashMap<>();
    private final Map<String, String> joinIdentifiers = new HashMap<>();
    private final List<String> queryEntities = new ArrayList<>();
    private final List<ParameterInjectionPoint> queryParameters = new ArrayList<>();

    private final Map<String, Column> identifiedColumnByAsKey = new HashMap<>();

    private List<Object> boundParameters = new ArrayList<>();

    private boolean columnsWithoutAlias;

    /**
     * A copy to generate one SQL statement with: the identifiers registered so far are copied, and the bound
     * parameters start empty. A query's own storage is never written to by its generation, so the query may be
     * generated from several threads at once, or as a sub query of another query, without one generation's
     * parameters leaking into another's.
     */
    public IdentifierStorage copyForGeneration() {
        IdentifierStorage copy = new IdentifierStorage();
        copy.count.set(count.get());
        copy.queryIdentifiers.putAll(queryIdentifiers);
        copy.joinIdentifiers.putAll(joinIdentifiers);
        copy.queryEntities.addAll(queryEntities);
        copy.queryParameters.addAll(queryParameters);
        copy.identifiedColumnByAsKey.putAll(identifiedColumnByAsKey);
        return copy;
    }

    public void registerIdentifiers(String... entities) {
        if (entities == null) throw new MandatoryEntity();

        for (String entityName : entities) {
            getIdentifierFor(entityName);
        }
    }

    public void registerIdentifiers(Collection<String> entityNames) {
        if (entityNames == null) return;
        entityNames.forEach(this::getIdentifierFor);
    }

    public void registerParameter(DaoParam param, TypeConverter typeConverter) {
        if (param == null) return;
        queryParameters.add(new ParameterInjectionPoint(param,typeConverter));
    }

    /**
     * Renders every column of this storage without its table alias: for a statement naming a single table, in a
     * dialect refusing an alias there (a MySQL single table delete). Meant for a {@link #copyForGeneration() copy}.
     */
    public void renderColumnsWithoutAlias() {
        columnsWithoutAlias = true;
    }

    public StringBuilder getIdentifierForColumn(QueryTarget target, Column<?, ?, ?> field) {
        StringBuilder sb = new StringBuilder();
        if (field == null) return sb;
        if (field instanceof ColumnHaving || columnsWithoutAlias) {
            sb.append(field.getColumnName());
        } else {
            sb.append(getIdentifierFor(target.getEntityName(field.entityClass())))
                    .append(".")
                    .append(field.getColumnName());
        }
        return sb;
    }

    public StringBuilder getIdentifierForColumn(QueryTarget target, Column<?, ?, ?> field, boolean useAliases) {
        if (useAliases) {
            return getIdentifierForColumn(target, field);
        }
        StringBuilder sb = new StringBuilder();
        if (field == null) return sb;
        sb.append(field.getColumnName());
        return sb;
    }


    public String getIdentifierFor(String entityName) {
        if (entityName == null) throw new DaobabException("Entity name must be provided");

        String entityIdentifier = queryIdentifiers.get(entityName);
        if (entityIdentifier == null) {
            entityIdentifier = IDENTIFIER + count.incrementAndGet();
            queryIdentifiers.put(entityName, entityIdentifier);
            getQueryEntities().add(entityName);
        }

        return entityIdentifier;
    }

    public boolean isEntityInJoinClause(String entityName) {
        return joinIdentifiers.containsKey(entityName);
    }

    public void registerIdentifierForJoinClause(String entityName) {
        if (entityName == null) throw new DaobabException("Entity name must be provided.");

        String entityIdentifier = queryIdentifiers.get(entityName);
        if (entityIdentifier == null) {
            entityIdentifier = IDENTIFIER + count.incrementAndGet();
            queryIdentifiers.put(entityName, entityIdentifier);
            queryEntities.add(entityName);
        }

        joinIdentifiers.put(entityName, entityIdentifier);
    }

    public List<String> getQueryEntities() {
        return queryEntities;
    }


    public List<ParameterInjectionPoint> getQueryParameters() {
        return queryParameters;
    }

    public void addBoundParameter(Object value) {
        boundParameters.add(value);
    }

    /**
     * The values collected for the {@code ?} placeholders so far, in placeholder order. The live list: values
     * added to it are bound as well.
     */
    public List<Object> getBoundParameters() {
        return boundParameters;
    }

    /**
     * Makes the given sub query storage collect bound parameters into this storage list,
     * keeping the parameter order consistent with the placeholders order in the final SQL.
     * Meant for a storage created for that one generation (see {@link #copyForGeneration()}).
     */
    public void shareParametersWith(IdentifierStorage subQueryStorage) {
        subQueryStorage.boundParameters = this.boundParameters;
    }

    public void addColumnIdentifiedAsKey(String identifier, Column column) {
        identifiedColumnByAsKey.put(identifier, column);
    }

    public Column getColumnByIdentifier(String identifier) {
        return identifiedColumnByAsKey.get(identifier);
    }

}
