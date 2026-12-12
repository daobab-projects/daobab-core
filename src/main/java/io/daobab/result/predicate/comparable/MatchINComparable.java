package io.daobab.result.predicate.comparable;

import io.daobab.result.predicate.InValues;
import io.daobab.result.predicate.WherePredicate;

/**
 * An {@code IN} condition of an off-heap column, answered by a hash lookup ({@link InValues}).
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public class MatchINComparable<V extends Comparable<V>> implements WherePredicate<V> {

    protected final InValues valueToCompare;

    public MatchINComparable(Object value) {
        this.valueToCompare = new InValues(value);
    }

    public boolean test(V valueFromEntityField) {
        return valueToCompare.contains(valueFromEntityField);
    }
}
