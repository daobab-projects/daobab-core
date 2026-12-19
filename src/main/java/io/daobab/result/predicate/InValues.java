package io.daobab.result.predicate;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

/**
 * The values of an {@code IN} list prepared for a hash lookup, shared by the in-memory {@code IN} and
 * {@code NOT IN} predicates.
 * <p>
 * The predicates used to compare a row's value with every value of the list, so a long list cost a full pass per
 * row - and the in-memory join filters the joined table with an {@code IN} of all the joining values, which made
 * the join quadratic. Numbers are compared by their value, as in SQL: an {@code Integer} column matches a list of
 * {@code Long}s, and {@code 1.50} matches {@code 1.5} (before, {@code equals} required the same class and scale).
 * A {@code null} - on the list or as the row value - never matches.
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public final class InValues {

    private final Set<Object> values = new HashSet<>();
    private final Set<Object> numberKeys = new HashSet<>();
    /** The single class of the list's numbers, or {@code null} when there is none or several. */
    private Class<?> onlyNumberClass;
    private boolean severalNumberClasses;

    /**
     * @param values the list's values (a single non-collection value is a one-element list)
     */
    public InValues(Object values) {
        if (values instanceof Collection<?> collection) {
            collection.forEach(this::add);
        } else {
            add(values);
        }
    }

    private void add(Object value) {
        if (value == null) {
            return;
        }
        values.add(value);
        if (value instanceof Number) {
            numberKeys.add(numberKey(value));
            if (onlyNumberClass == null && !severalNumberClasses) {
                onlyNumberClass = value.getClass();
            } else if (onlyNumberClass != value.getClass()) {
                onlyNumberClass = null;
                severalNumberClasses = true;
            }
        }
    }

    /**
     * Whether the value is on the list ({@code false} for {@code null}).
     */
    public boolean contains(Object value) {
        if (value == null) {
            return false;
        }
        if (values.contains(value)) {
            return true;
        }
        if (!(value instanceof Number) || numberKeys.isEmpty()) {
            return false;
        }
        //a list of the row's own integral class was fully answered by the lookup above, so the common case (an
        //Integer column, a list of Integers) costs one lookup and no conversion
        if (value.getClass() == onlyNumberClass && isIntegral(value)) {
            return false;
        }
        return numberKeys.contains(numberKey(value));
    }

    private static boolean isIntegral(Object value) {
        return value instanceof Integer || value instanceof Long || value instanceof Short || value instanceof Byte;
    }

    /**
     * A key equal for equal numbers of any class: a {@code Long} for a whole number fitting in a long, a
     * {@code BigInteger} for a bigger one, otherwise the value as a {@code BigDecimal} without trailing zeros.
     */
    static Object numberKey(Object value) {
        if (isIntegral(value)) {
            return ((Number) value).longValue();
        }
        if (value instanceof BigInteger bigInteger) {
            return bigInteger.bitLength() < 64 ? (Object) bigInteger.longValue() : bigInteger;
        }
        BigDecimal decimal;
        if (value instanceof BigDecimal bigDecimal) {
            decimal = bigDecimal;
        } else {
            try {
                decimal = new BigDecimal(value.toString());
            } catch (NumberFormatException e) {
                //NaN, an infinity or a Number of an unknown text form: only an equal object matches it
                return value;
            }
        }
        BigDecimal stripped = decimal.stripTrailingZeros();
        if (stripped.scale() <= 0) {
            return numberKey(stripped.toBigIntegerExact());
        }
        return stripped;
    }
}
