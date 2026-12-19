package io.daobab.result.predicate;

import io.daobab.statement.condition.base.OrderComparator;

/**
 * A number equal to the given one by value, whatever their types ({@code 2.50} equals {@code 2.5} and {@code 2}
 * equals {@code 2L}). It compared the {@code double} values, which a {@code long} beyond 2<sup>53</sup> or a precise
 * {@code BigDecimal} does not keep.
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public class NumberMatchEQ implements WherePredicate<Object> {

    protected final Number valueToCompare;

    public NumberMatchEQ(Object valueToCompare) {
        this.valueToCompare = (Number) valueToCompare;
    }

    @Override
    public boolean test(Object valueFromEntityField) {
        return valueFromEntityField instanceof Number number && OrderComparator.compareAscending(number, valueToCompare) == 0;
    }
}
