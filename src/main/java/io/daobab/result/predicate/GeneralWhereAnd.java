package io.daobab.result.predicate;

import io.daobab.model.Column;
import io.daobab.statement.condition.Operator;
import io.daobab.statement.where.base.Where;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.Predicate;

import static io.daobab.statement.where.base.WhereBase.NOT;
import static io.daobab.statement.where.base.WhereBase.OR;

/**
 * The in-memory test of a WHERE clause on a row - an entity, a plate or an off-heap row number, read through
 * {@link RowValues}. The heap entities, the plates and the off-heap buffers all use it, so they all match the same
 * rows. An {@code AND} clause (this class) needs every condition; {@link GeneralWhereOr} any of them. A {@code NOT}
 * clause is {@code NOT a AND NOT b}: each condition by its complementary operator ({@link Operator#negated()}, so
 * that, as in SQL, a null matches neither) and each inner clause negated as a whole.
 *
 * @param <R> the row type
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
@SuppressWarnings({"rawtypes", "unchecked"})
public class GeneralWhereAnd<R> implements WherePredicate<R> {

    protected final List<Predicate<R>> conditions = new ArrayList<>();

    /**
     * The test of the clause on entities.
     */
    public GeneralWhereAnd(Where wrapperWhere) {
        this(wrapperWhere, null);
    }

    /**
     * The test of the clause on entities, leaving out the conditions already answered (by an index).
     *
     * @param skipSteps the numbers of the conditions to leave out (from 1), or {@code null}
     */
    public GeneralWhereAnd(Where wrapperWhere, List<Integer> skipSteps) {
        this(wrapperWhere, skipSteps, RowValues.entities());
    }

    /**
     * The test of the clause on rows read through {@code values}, leaving out the conditions already answered.
     *
     * @param skipSteps the numbers of the conditions to leave out (from 1), or {@code null}
     */
    public GeneralWhereAnd(Where wrapperWhere, List<Integer> skipSteps, RowValues<R> values) {
        for (int i = 1; i < wrapperWhere.getCounter(); i++) {
            if (skipSteps == null || !skipSteps.contains(i)) {
                conditions.add(condition(wrapperWhere, i, values));
            }
        }
    }

    /**
     * Whether no condition is left to test (each row matches).
     */
    public boolean isEmpty() {
        return conditions.isEmpty();
    }

    @Override
    public boolean test(R row) {
        for (Predicate<R> condition : conditions) {
            if (!condition.test(row)) {
                return false;
            }
        }
        return true;
    }

    /**
     * The test of the clause's {@code i}-th expression on a row.
     */
    private static <R> Predicate<R> condition(Where where, int i, RowValues<R> values) {
        Object value = where.getValueForPointer(i);
        boolean negated = NOT.equals(where.getRelationBetweenExpressions());

        if (where.getInnerWhere(i) != null) {
            Where inner = (Where) value;
            //an AND, an OR or a NOT clause (which negates its own expressions); under a NOT it is negated as a whole
            Predicate<R> clause = OR.equals(inner.getRelationBetweenExpressions())
                    ? new GeneralWhereOr<>(inner, null, values)
                    : new GeneralWhereAnd<>(inner, null, values);
            return negated ? clause.negate() : clause;
        }

        Operator relation = where.getRelationForPointer(i);
        if (negated && relation != null) {
            //by the complementary operator (NOT x = 1 is x <> 1), so that, as in SQL, a null matches neither
            relation = relation.negated();
        }
        Predicate<Object> test = ValuePredicates.of(relation, value);
        Function<R, Object> reader = values.reader((Column<?, ?, ?>) where.getKeyForPointer(i));
        return row -> test.test(reader.apply(row));
    }
}
