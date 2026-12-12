package io.daobab.result.predicate;

/**
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public class MatchStringNotLike extends MatchStringLike {

    public MatchStringNotLike(String valueToCompare) {
        super(valueToCompare);
    }

    public boolean test(String valueFromEntityField) {
        //a null matches neither LIKE nor NOT LIKE, as in SQL
        return valueToCompare != null && valueFromEntityField != null && !super.test(valueFromEntityField);
    }

}
