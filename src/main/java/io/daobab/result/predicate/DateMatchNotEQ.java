package io.daobab.result.predicate;

/**
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public class DateMatchNotEQ extends DateMatchEQ {

    public DateMatchNotEQ(Object valueToCompare) {
        super(valueToCompare);
    }

    @Override
    public boolean test(Object valueFromEntityField) {
        //a null never matches, as in SQL (and as the off-heap buffers and NOT IN have it)
        return valueFromEntityField != null && !super.test(valueFromEntityField);
    }
}
