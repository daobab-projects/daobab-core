package io.daobab.result.predicate;

import io.daobab.statement.condition.base.OrderComparator;

import java.util.Date;

/**
 * A date at the same time as the given one (two {@code Timestamp}s at the same nanosecond). The value of the row used
 * to be shifted by the default time zone's offset first, so in any zone but UTC a row did not equal its own value.
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public class DateMatchEQ implements WherePredicate<Object> {

    protected final Date valueToCompare;

    public DateMatchEQ(Object valueToCompare) {
        this.valueToCompare = (Date) valueToCompare;
    }

    @Override
    public boolean test(Object valueFromEntityField) {
        return valueFromEntityField instanceof Date date && OrderComparator.compareAscending(date, valueToCompare) == 0;
    }
}
