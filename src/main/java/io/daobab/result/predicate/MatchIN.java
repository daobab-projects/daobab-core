package io.daobab.result.predicate;

/**
 * An {@code IN} condition, answered by a hash lookup ({@link InValues}) instead of a pass over the whole list for
 * every row. A {@code null} row value does not match (it used to throw a {@code NullPointerException}).
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public class MatchIN implements WherePredicate<Object> {

    private final InValues valueToCompare;

    public MatchIN(Object valueToCompare) {
        this.valueToCompare = new InValues(valueToCompare);
    }

    public boolean test(Object valueFromEntityField) {
        return valueToCompare.contains(valueFromEntityField);
    }
}
