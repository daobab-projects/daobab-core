package io.daobab.result.predicate;

/**
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public class TimestampMatchNotEQ extends TimestampMatchEQ {

    public TimestampMatchNotEQ(Object valueToCompare) {
        super(valueToCompare);
    }

    @Override
    public boolean test(Object valueFromEntityField) {
        //a null never matches, as in SQL (and as the off-heap buffers and NOT IN have it)
        return valueFromEntityField != null && !super.test(valueFromEntityField);
    }
}
