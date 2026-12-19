package io.daobab.target.buffer.query;

import io.daobab.error.MandatoryColumn;
import io.daobab.model.Column;
import io.daobab.model.Dual;
import io.daobab.model.Entity;
import io.daobab.model.RelatedTo;
import io.daobab.model.dummy.DummyColumnTemplate;
import io.daobab.query.base.QueryType;
import io.daobab.query.marker.ColumnOrQuery;
import io.daobab.result.FieldsProvider;
import io.daobab.statement.function.type.ColumnFunction;
import io.daobab.statement.function.type.DummyColumnRelation;
import io.daobab.statement.inner.InnerQueryFields;
import io.daobab.statement.inner.InnerQueryFieldsProvider;
import io.daobab.target.buffer.BufferQueryTarget;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A select of a single column from an in-memory target; {@code findMany()} returns its values.
 *
 * @param <E> the entity owning the column
 * @param <F> the column's value type
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public final class BufferQueryField<E extends Entity, F> extends BufferQueryBase<E, BufferQueryField<E, F>> implements InnerQueryFieldsProvider<E, F>, FieldsProvider<F>, ColumnOrQuery<E, F, RelatedTo> {

    @SuppressWarnings("unused")
    private BufferQueryField() {
    }

    private final Map<Integer, ColumnFunction<?, ?, ?, ?>> functionMap = new HashMap<>();

    public BufferQueryField(BufferQueryTarget target, Column<E, F, ?> column) {
        if (column == null) throw new MandatoryColumn();
        init(target, column.getInstance());

        if (column instanceof ColumnFunction) {
            ColumnFunction<?, ?, ?, ?> function = (ColumnFunction<?, ?, ?, ?>) column;

            fields.add(getInfoColumn(function));
            functionMap.put(0, function);
        } else {
            fields.add(getInfoColumn(column));
        }
    }

    public BufferQueryField(BufferQueryTarget target, Map<String, Object> remote) {
        fromRemote(target, remote);
    }

    @SuppressWarnings("rawtypes")
    public DummyColumnRelation<Dual, String, RelatedTo> as(String asName) {
        return new DummyColumnRelation<>(this, DummyColumnTemplate.dummyColumn(asName));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public <F1> DummyColumnRelation<Dual, F1, RelatedTo> as(String asName, Class<F1> clazz) {
        return new DummyColumnRelation<>(this, DummyColumnTemplate.createDummyColumn(new Dual(), clazz, asName));
    }

    @Override
    public InnerQueryFields<E, F> innerResult() {
        return new InnerQueryFields<>(findMany());
    }

    @Override
    public List<F> findMany() {
        return getTarget().readFieldList(modifyQuery(this));
    }

    @Override
    public Optional<F> findFirst() {
        return Optional.ofNullable(getTarget().readField(modifyQuery(this)));
    }

    @Override
    public QueryType getQueryType() {
        return QueryType.FIELD;
    }

    public Map<Integer, ColumnFunction<?, ?, ?, ?>> getFunctionMap() {
        return functionMap;
    }
}
