package io.daobab.result.predicate.time;

import java.time.temporal.Temporal;

/**
 * A {@code NOT IN} condition: the row value is not {@code null} and is none of the list's values. It used to
 * match a row differing from <em>any</em> of the values, so a list of two different values matched every row.
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public class MatchNotINTemporal<V extends Temporal & Comparable<? super V>> extends MatchINTemporal<V> {

    public MatchNotINTemporal(Object value) {
        super(value);
    }

    @Override
    public boolean test(V valueFromEntityField) {
        return valueFromEntityField != null && !super.test(valueFromEntityField);
    }
}
