package io.daobab.result.predicate;

import io.daobab.statement.condition.Operator;

import java.util.Collection;
import java.util.Date;
import java.util.function.Predicate;

/**
 * The test of one condition on one value - the value of the condition's column in a row: {@code x = 5},
 * {@code x LIKE 'a%'}, {@code x IN (...)}... Every in-memory target answers a condition through it - the heap entities,
 * the plates and the off-heap rows, whose indexes run it on the values they hold too - so they all match the same rows.
 * <ul>
 *     <li>{@code >}, {@code >=}, {@code <}, {@code <=} compare as ORDER BY does
 *     ({@link io.daobab.statement.condition.base.OrderComparator#compareAscending}): texts case-insensitively, numbers
 *     by value across their types, dates and the {@code java.time} types by their own order;</li>
 *     <li>{@code =} is case-sensitive for texts, and compares numbers by value and dates by their time;</li>
 *     <li>{@code IN} compares numbers by value ({@link InValues});</li>
 *     <li>as in SQL, a null value matches only {@code IS NULL}.</li>
 * </ul>
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public final class ValuePredicates {

    private ValuePredicates() {
    }

    /**
     * The test of the condition {@code <value of the column> <operator> <value>}.
     *
     * @param relation the condition's operator
     * @param value    the condition's value: a single value, or a collection for {@code IN}/{@code NOT IN}
     */
    public static Predicate<Object> of(Operator relation, Object value) {
        if (relation == null) {
            return new AlwaysFalse();
        }
        if (value instanceof Collection<?> values) {
            return switch (relation) {
                case IN -> new MatchIN(values);
                case NOT_IN -> new MatchNotIN(values);
                default -> new AlwaysFalse();
            };
        }
        return switch (relation) {
            case EQ -> value == null ? new AlwaysFalse() : equalTo(value);
            case NOT_EQ -> value == null ? new AlwaysFalse() : notEqualTo(value);
            //a single value of an IN list
            case IN -> value == null ? new AlwaysFalse() : new MatchIN(value);
            case NOT_IN -> value == null ? new AlwaysFalse() : new MatchNotIN(value);
            case GT, GTEQ, LT, LTEQ -> new MatchOrdered(relation, value);
            case LIKE -> new MatchLike(value);
            case NOT_LIKE -> new MatchNotLike(value);
            case IS_NULL -> new MatchIsNull();
            case NOT_NULL -> new MatchNotNull();
        };
    }

    private static Predicate<Object> equalTo(Object value) {
        if (value instanceof Number) {
            return new NumberMatchEQ(value);
        }
        if (value instanceof Date) {
            return new DateMatchEQ(value);
        }
        return new MatchEQ(value);
    }

    private static Predicate<Object> notEqualTo(Object value) {
        if (value instanceof Number) {
            return new NumberMatchNotEQ(value);
        }
        if (value instanceof Date) {
            return new DateMatchNotEQ(value);
        }
        return new MatchNotEQ(value);
    }
}
