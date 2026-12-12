package io.daobab.result.predicate.time;

import io.daobab.result.predicate.WherePredicate;

import java.time.temporal.Temporal;

/**
 * An {@code =} condition. A {@code null} - the row value or the compared one - never matches, as in SQL (it used to throw a
 * {@code NullPointerException}).
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public class MatchEQTemporal<V extends Temporal & Comparable<? super V>> implements WherePredicate<V> {

    protected final V valueToCompare;

    public MatchEQTemporal(V valueToCompare) {
        this.valueToCompare = valueToCompare;
    }

    public boolean test(V valueFromEntityField) {
        return valueFromEntityField != null && valueToCompare != null
                && valueToCompare.compareTo(valueFromEntityField) == 0;
    }
}
