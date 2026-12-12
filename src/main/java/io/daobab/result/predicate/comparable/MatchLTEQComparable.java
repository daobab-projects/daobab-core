package io.daobab.result.predicate.comparable;

import io.daobab.result.predicate.WherePredicate;
import io.daobab.statement.condition.base.OrderComparator;

/**
 * A {@code <=} condition, compared with the rule of the in-memory ORDER BY ({@link OrderComparator#compareAscending}), as on the heap, so texts compare case-insensitively. A {@code null} - the row value or the compared one - never matches, as in SQL (it used to throw a
 * {@code NullPointerException}).
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public class MatchLTEQComparable<V extends Comparable<V>> implements WherePredicate<V> {

    protected final V valueToCompare;

    public MatchLTEQComparable(V valueToCompare) {
        this.valueToCompare = valueToCompare;
    }

    public boolean test(V valueFromEntityField) {
        return valueFromEntityField != null && valueToCompare != null
                && OrderComparator.compareAscending(valueFromEntityField, valueToCompare) <= 0;
    }
}
