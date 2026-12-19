package io.daobab.result;

import io.daobab.model.*;
import io.daobab.query.base.Query;
import io.daobab.result.predicate.AlwaysTrue;
import io.daobab.result.predicate.GeneralWhereAnd;
import io.daobab.result.predicate.GeneralWhereOr;
import io.daobab.result.remove.Index;
import io.daobab.result.remove.IndexDate;
import io.daobab.result.remove.IndexNumber;
import io.daobab.result.remove.IndexString;
import io.daobab.statement.condition.Operator;
import io.daobab.statement.where.base.Where;
import io.daobab.statement.where.base.WhereBase;
import io.daobab.target.buffer.single.EntityList;

import java.util.*;
import java.util.function.Predicate;

import static io.daobab.statement.where.base.WhereBase.*;

/**
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public abstract class EntitiesBufferIndexed<E extends Entity> extends ListProxy<E> {

    private final TreeMap<Number, FakePkEntity<Number, E>> valueMap = new TreeMap<>();
    private final Map<String, Index<E, ?>> indexRepository = new HashMap<>();
    private boolean primaryKey = false;
    /**
     * Whether {@link #calculateIndexes()} was asked for, and whether the elements changed since the indexes were
     * built: an index is a snapshot of the elements, so after an add or a remove it pointed at rows which were not
     * there anymore, or missed the new ones. Stale indexes are rebuilt before the next filtering.
     */
    private boolean indexed = false;
    private boolean indexesStale = false;

    protected EntitiesBufferIndexed() {
        this(new ArrayList<>());
    }

    protected EntitiesBufferIndexed(List<E> entities) {
        super(entities);

        if (!entities.isEmpty()) {
            E entity = entities.getFirst();
            setPrimaryKey(entity instanceof PrimaryKey);
        }
    }

    private Optional<Index<E, ?>> getIndexFor(Column<E, ?, ?> column) {
        //indexRepository is keyed by column name, so a direct lookup replaces the former stream scan
        return Optional.ofNullable(indexRepository.get(column.getColumnName()));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private List<E> finalFilter(List<E> entities, Query<E, ?, ?> query, List<Integer> skipSteps, int maxRows, boolean limited) {
        int counter = 0;

        List<E> rv = new ArrayList<>();
        Where wrapper = query.getWhereWrapper();
        boolean unordered = query.getOrderBy() == null;
        boolean useLimit = limited && unordered && (query.getLimit() != null || maxRows > 0);
        boolean useWhere = wrapper != null;

        int offset = !useLimit || query.getLimit() == null ? 0 : query.getLimit().getOffset();
        long limit = !useLimit || query.getLimit() == null || query.getLimit().getLimit() <= 0
                ? Long.MAX_VALUE : (long) offset + query.getLimit().getLimit();
        if (useLimit && maxRows > 0) {
            //the caller needs no more rows (a findOne): stop at them instead of scanning the whole buffer
            limit = Math.min(limit, (long) offset + maxRows);
        }

        Predicate<Object> generalPredicate;
        if (useWhere) {
            if (WhereBase.OR.equals(wrapper.getRelationBetweenExpressions())) {
                GeneralWhereOr genPred = new GeneralWhereOr<>(wrapper, skipSteps);
                generalPredicate = genPred.isEmpty() ? new AlwaysTrue() : genPred;
            } else {
                GeneralWhereAnd genPred = new GeneralWhereAnd<>(wrapper, skipSteps);
                generalPredicate = genPred.isEmpty() ? new AlwaysTrue() : genPred;
            }
        } else {
            generalPredicate = new AlwaysTrue();
        }

        if (useLimit) {
            for (E entity : entities) {
                if (generalPredicate.test(entity)) {
                    //zero based: rows [offset, limit) are taken, limit being the end index (offset + row count)
                    int index = counter++;
                    if (index < offset) {
                        continue;
                    }
                    rv.add(entity);
                    //stop at the last row wanted, not at the next match after it (which scanned on to the end
                    //when no other row matched)
                    if (index + 1L >= limit) {
                        break;
                    }
                }
            }
        } else {
            //a plain loop avoids the stream/spliterator/lambda overhead on this per-row hot path
            for (E entity : entities) {
                if (generalPredicate.test(entity)) {
                    rv.add(entity);
                }
            }
        }
        return rv;
    }

    @Override
    protected void onModification() {
        indexesStale = true;
    }

    /**
     * Rebuilds the indexes when the elements changed since they were built - through this list's methods, or through
     * an iterator or a sub list view changing the number of the elements.
     */
    private void refreshIndexes() {
        if (!indexed || (!indexesStale && valueMap.size() == entities.size())) {
            return;
        }
        if (entities.isEmpty()) {
            indexRepository.clear();
            valueMap.clear();
            indexesStale = false;
        } else {
            calculateIndexes();
        }
    }

    public List<E> filter(Query<E, ?, ?> query) {
        return filter(query, 0);
    }

    /**
     * The elements matching the query's WHERE, cut by its LIMIT when it has no ORDER BY.
     *
     * @param maxRows at most this many rows, taken from the query's offset on (applied only to a query without an
     *                ORDER BY, which needs every matching row to be sorted first), {@code 0} or less for no cap
     */
    public List<E> filter(Query<E, ?, ?> query, int maxRows) {
        return filter(query, maxRows, true);
    }

    /**
     * Every element matching the query's WHERE: its LIMIT is not applied - the rows an aggregate (a count, a sum...)
     * is computed of, the LIMIT applying to the result of the aggregate.
     */
    public List<E> filterWhere(Query<E, ?, ?> query) {
        return filter(query, 0, false);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private List<E> filter(Query<E, ?, ?> query, int maxRows, boolean limited) {
        refreshIndexes();
        Where wrapper = query.getWhereWrapper();

        //if indexRepository is empty (or there is no condition to use one for), don't even use the index logic.
        //A NOT clause is left to the predicates too: the index's negative filter has no NOT EQ, NOT IN or LIKE (it
        //returned null) and counts the nulls in, which a NOT does not match
        if (indexRepository.isEmpty() || wrapper == null || NOT.equals(wrapper.getRelationBetweenExpressions())) {
            return finalFilter(entities, query, Collections.emptyList(), maxRows, limited);
        }

        if (OR.equals(wrapper.getRelationBetweenExpressions())) {
            boolean allOr = true;
            for (int counter = 1; counter < wrapper.getCounter(); counter++) {
                Column column = wrapper.getKeyForPointer(counter);
                if (!wrapper.mayBeIndexedForPointer(counter) || !getIndexFor(column).isPresent()) {
                    allOr = false;
                    break;
                }
            }

            if (!allOr) {
                return finalFilter(entities, query, Collections.emptyList(), maxRows, limited);
            }
        }

        //seems like there is a reason to use indexes....
        ResultEntitiesWithSkipStepsWrapper<E> resultWrapper = filter(wrapper);
        if (resultWrapper.getSkipSteps().isEmpty()) {
            //no condition was answered from an index (only the numeric ones may be): the empty result means "not
            //filtered yet", not "nothing matches". It used to be taken for the latter, so on an indexed buffer a query
            //without a numeric condition found nothing
            return finalFilter(entities, query, Collections.emptyList(), maxRows, limited);
        }

        //if there is some result as a set of PK, we have to convert it to whole entities with eventual limit
        return finalFilter(resultWrapper.getEntities(), query, resultWrapper.getSkipSteps(), maxRows, limited);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private ResultEntitiesWithSkipStepsWrapper<E> filter(Where wrapper) {
        String relations = wrapper.getRelationBetweenExpressions();
        //ArrayList over LinkedList: better cache locality and random access on these result collections
        List<E> result = new ArrayList<>();
        List<Number> resultPk = new ArrayList<>();
        List<Integer> skipSteps = new ArrayList<>();

        for (int counter = 1; (counter < wrapper.getCounter()) && result.isEmpty(); counter++) {
            if (!wrapper.mayBeIndexedForPointer(counter)) {
                continue;
            }

            Column column = wrapper.getKeyForPointer(counter);

            if (column == null) {
                continue;
            }

            Optional<Index<E, Number>> indexOpt = getIndexFor(column);
            if (!indexOpt.isPresent()) {
                continue;
            }
            skipSteps.add(counter);

            Index<E, ?> index = indexOpt.get();

            //if Where has a second Where inside
            Where innerWhere = wrapper.getInnerWhere(counter);
            if (innerWhere != null) {
                ResultEntitiesWithSkipStepsWrapper<E> pks = filter(innerWhere);
                if (OR.equals(relations)) {
                    result.addAll(pks.getEntities());
                } else if (AND.equals(relations)) {
                    if (pks.getEntities().isEmpty()) {
                        //one AND condition matching nothing means the whole AND matches nothing
                        return new ResultEntitiesWithSkipStepsWrapper<>(new ArrayList<>(), skipSteps);
                    }
                    if (result.isEmpty()) {
                        result.addAll(pks.getEntities());
                    } else {
                        result.removeIf(pkres -> !pks.getEntities().contains(pkres));
                    }
                } else if (NOT.equals(relations)) {
                    if (result.isEmpty()) {
                        result.addAll(pks.getEntities());
                    } else {
                        result.removeIf(pkres -> pks.getEntities().contains(pkres));
                    }
                }
                continue;
            }

            Operator operator = wrapper.getRelationForPointer(counter);
            Object val = wrapper.getValueForPointer(counter);

            switch (relations) {
                case AND: {
                    result = index.filter(operator, val);
                    if (result.isEmpty()) {
                        //one AND condition matching nothing means the whole AND matches nothing. Going on would let
                        //the next indexed condition replace the result, and as both are in skipSteps the first
                        //one would never be checked again
                        return new ResultEntitiesWithSkipStepsWrapper<>(result, skipSteps);
                    }
                    break;
                }
                case OR: {
//                    List<Number> orlist=index.filterPk(operator, val);
                    resultPk.addAll(index.filterPk(operator, val));
                    break;
                }
                case NOT: {
                    result = index.filterNegative(operator, val);
                    break;
                }
            }
//            result = NOT.equalsIgnoreCase(relations) ? index.filterNegative(operator, val) : index.filter(operator, val);
        }

        if (OR.equals(relations)) {
            SortedSet<Number> pkListFromOrClause = new TreeSet<>(resultPk);
            for (Number pk : pkListFromOrClause) {
                result.add(valueMap.get(pk).getEntity());
            }
        }

        //END_OF_WHERE_COUNT

        return new ResultEntitiesWithSkipStepsWrapper<>(result, skipSteps);
    }

    public Set<Number> getKeys() {
        return valueMap.keySet();
    }

    public Collection<FakePkEntity<Number, E>> getValues() {
        return valueMap.values();
    }

    //TODO: move up
    public EntityList<E> calculateIndexes() {
        //Populate the pk->entity map the indexes are built from. It was previously left empty, so every index
        //was built over nothing (getValues() returned nothing) and filtering over an index returned no rows.
        valueMap.clear();
        indexRepository.clear();
        indexed = true;
        indexesStale = false;
        long counter = 0;
        for (E e : entities) {
            Number pk = counter++;
            valueMap.put(pk, new FakePkEntity<>(pk, e));
        }

        E entity = entities.getFirst();
        List<TableColumn> columns = entity.columns();
        for (TableColumn tableColumn : columns) {

            Column<E, ?, RelatedTo> column = (Column<E, ?, RelatedTo>) tableColumn.getColumn();
            Index index;
            if (Number.class.isAssignableFrom(column.getFieldClass())) {
                index = new IndexNumber<>(column, this);
                if (!index.isWorthless()) indexRepository.put(column.getColumnName(), index);
            } else if (String.class.isAssignableFrom(column.getFieldClass()) || column.getFieldClass().isEnum()) {
                index = new IndexString<>(column, this);
                if (!index.isWorthless()) indexRepository.put(column.getColumnName(), index);
            } else if (Date.class.isAssignableFrom(column.getFieldClass())) {
                index = new IndexDate<>(column, this);
                if (!index.isWorthless()) indexRepository.put(column.getColumnName(), index);
            }
        }
        return (EntityList<E>) this;
    }

    public boolean isPrimaryKey() {
        return primaryKey;
    }

    public void setPrimaryKey(boolean primaryKey) {
        this.primaryKey = primaryKey;
    }

}
