package io.daobab.result.predicate.time;

import io.daobab.result.predicate.InValues;
import io.daobab.result.predicate.WherePredicate;

import java.time.temporal.Temporal;

/**
 * An {@code IN} condition of an off-heap date/time column, answered by a hash lookup ({@link InValues}).
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public class MatchINTemporal<V extends Temporal & Comparable<? super V>> implements WherePredicate<V> {

    protected final InValues valueToCompare;

    public MatchINTemporal(Object value) {
        this.valueToCompare = new InValues(value);
    }

    public boolean test(V valueFromEntityField) {
        return valueToCompare.contains(valueFromEntityField);
    }
}
