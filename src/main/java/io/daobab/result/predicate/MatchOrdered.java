package io.daobab.result.predicate;

import io.daobab.statement.condition.Operator;
import io.daobab.statement.condition.base.OrderComparator;

/**
 * A {@code >}, {@code >=}, {@code <} or {@code <=} condition on a value of any type, comparing with the rule of the
 * in-memory ORDER BY ({@link OrderComparator#compareAscending}): so a {@code WHERE title > ?} lines up with an
 * {@code ORDER BY title}, which keyset pagination relies on. Texts compare case-insensitively.
 * <p>
 * Only numbers and {@code java.util.Date}s used to be compared: such a condition on a text, a {@code LocalDate}, a
 * {@code LocalDateTime}, an {@code Instant}, ... matched no row at all. A {@code null} row value never matches,
 * as in SQL.
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public class MatchOrdered implements WherePredicate<Object> {

    private final Object valueToCompare;
    private final Operator operator;

    public MatchOrdered(Operator operator, Object valueToCompare) {
        this.operator = operator;
        this.valueToCompare = valueToCompare;
    }

    /**
     * Whether the operator is one this predicate handles.
     */
    public static boolean handles(Operator operator) {
        return operator == Operator.GT || operator == Operator.GTEQ || operator == Operator.LT || operator == Operator.LTEQ;
    }

    @Override
    public boolean test(Object valueFromEntityField) {
        if (valueFromEntityField == null || valueToCompare == null) {
            return false;
        }
        int result = OrderComparator.compareAscending(valueFromEntityField, valueToCompare);
        switch (operator) {
            case GT:
                return result > 0;
            case GTEQ:
                return result >= 0;
            case LT:
                return result < 0;
            case LTEQ:
                return result <= 0;
            default:
                return false;
        }
    }
}
