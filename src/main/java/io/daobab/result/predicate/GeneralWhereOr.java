package io.daobab.result.predicate;

import io.daobab.statement.where.base.Where;

import java.util.List;
import java.util.function.Predicate;

/**
 * The in-memory test of an {@code OR} clause: a row matches when any of its conditions does. See
 * {@link GeneralWhereAnd}.
 *
 * @param <R> the row type
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
@SuppressWarnings("rawtypes")
public class GeneralWhereOr<R> extends GeneralWhereAnd<R> {

    public GeneralWhereOr(Where wrapperWhere) {
        super(wrapperWhere);
    }

    public GeneralWhereOr(Where wrapperWhere, List<Integer> skipSteps) {
        super(wrapperWhere, skipSteps);
    }

    public GeneralWhereOr(Where wrapperWhere, List<Integer> skipSteps, RowValues<R> values) {
        super(wrapperWhere, skipSteps, values);
    }

    @Override
    public boolean test(R row) {
        for (Predicate<R> condition : conditions) {
            if (condition.test(row)) {
                return true;
            }
        }
        return false;
    }
}
