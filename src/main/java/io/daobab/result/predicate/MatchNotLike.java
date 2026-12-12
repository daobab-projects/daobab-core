package io.daobab.result.predicate;

/**
 * {@code NOT LIKE} on the heap and plate buffers: the value does not match the pattern. As in SQL, a null value - or a
 * null pattern - matches neither {@code LIKE} nor {@code NOT LIKE}.
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public class MatchNotLike implements WherePredicate<Object> {

    private final MatchLike like;
    private final boolean patternGiven;

    public MatchNotLike(Object valueToCompare) {
        this.like = new MatchLike(valueToCompare);
        this.patternGiven = valueToCompare != null;
    }

    @Override
    public boolean test(Object valueFromEntityField) {
        return patternGiven && valueFromEntityField != null && !like.test(valueFromEntityField);
    }
}
