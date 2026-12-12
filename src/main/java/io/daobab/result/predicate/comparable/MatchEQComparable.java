package io.daobab.result.predicate.comparable;

import io.daobab.result.predicate.WherePredicate;

/**
 * An {@code =} condition. A {@code null} - the row value or the compared one - never matches, as in SQL (it used to throw a
 * {@code NullPointerException}).
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public class MatchEQComparable<V extends Comparable<V>> implements WherePredicate<V> {

    protected final V valueToCompare;

    public MatchEQComparable(V valueToCompare) {
        this.valueToCompare = valueToCompare;
    }

    public boolean test(V valueFromEntityField) {
        return valueFromEntityField != null && valueToCompare != null
                && valueToCompare.compareTo(valueFromEntityField) == 0;
    }
}
