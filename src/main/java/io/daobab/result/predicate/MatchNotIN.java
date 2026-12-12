package io.daobab.result.predicate;

/**
 * A {@code NOT IN} condition. A {@code null} row value does not match, as in SQL.
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public class MatchNotIN extends MatchIN {

    public MatchNotIN(Object valueToCompare) {
        super(valueToCompare);
    }

    @Override
    public boolean test(Object valueFromEntityField) {
        return valueFromEntityField != null && !super.test(valueFromEntityField);
    }
}
