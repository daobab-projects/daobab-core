package io.daobab.statement.condition.base;

import io.daobab.model.Entity;
import io.daobab.model.RelatedTo;
import io.daobab.parser.ParserNumber;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Period;
import java.time.temporal.TemporalAccessor;
import java.util.Comparator;
import java.util.Date;
import java.util.List;

/**
 * OrderBy comparator for cached entities
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public class OrderComparator<E extends Entity> implements Comparator<E> {

    private List<OrderField<E, ?, ?>> orderList;

    public OrderComparator(List<OrderField<E, ?, ?>> order) {
        setOrderList(order);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    @Override
    public int compare(E o1, E o2) {

        if (o1 == null && o2 == null) return 0;
        if (o1 != null && o2 == null) return 1;
        if (o1 == null) return -1;

        for (OrderField<E, ?, ?> fo : getOrderList()) {

            Object v1 = ((OrderField<E, ?, RelatedTo>) fo).getField().getValue((RelatedTo) o1);
            Object v2 = ((OrderField<E, ?, RelatedTo>) fo).getField().getValue((RelatedTo) o2);

            int result = OrderComparator.compareAscending(v1, v2);
            if (result != 0) {
                return OrderDirection.ORDERASC.equals(fo.getDirection()) ? result : -result;
            }
        }
        return 0;
    }

    /**
     * Compares two column values in their natural ascending order - numbers by value, dates by time, the
     * {@code java.time} types and booleans by their own order, strings and anything else case-insensitively by their
     * text; a {@code null} sorts before any value. The direction of an {@link OrderField} is applied on top of it.
     * The in-memory {@code >}/{@code <} conditions compare with the same rule.
     * <p>
     * Numbers and dates used to be compared one way and strings the other, and the ascending direction then
     * reversed both, so an ascending order by a numeric or date column came out descending (and a null threw).
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    public static int compareAscending(Object v1, Object v2) {
        if (v1 == null || v2 == null) {
            if (v1 == v2) return 0;
            return v1 == null ? -1 : 1;
        }
        if (v1 instanceof String s1 && v2 instanceof String s2) {
            return compareTextIgnoreCase(s1, s2);
        }
        if (v1 instanceof Number n1 && v2 instanceof Number n2) {
            return compareNumbers(n1, n2);
        }
        if (v1 instanceof Timestamp t1 && v2 instanceof Timestamp t2) {
            //Timestamp's own order also compares the nanoseconds beyond the milliseconds
            return t1.compareTo(t2);
        }
        if (v1 instanceof Date d1 && v2 instanceof Date d2) {
            return Long.compare(d1.getTime(), d2.getTime());
        }
        if (v1.getClass() == v2.getClass() && isNaturallyOrdered(v1)) {
            return ((Comparable) v1).compareTo(v2);
        }
        return compareTextIgnoreCase(v1.toString(), v2.toString());
    }

    /**
     * Numbers by value. The same kinds compare directly; only a mix of kinds (an {@code Integer} with a
     * {@code BigDecimal}, ...) goes through {@code BigDecimal}. Every comparison used to build two {@code BigDecimal}s
     * from the numbers' texts, which made sorting by a numeric column several times slower than it has to be.
     */
    private static int compareNumbers(Number n1, Number n2) {
        if (isIntegral(n1) && isIntegral(n2)) {
            return Long.compare(n1.longValue(), n2.longValue());
        }
        if (isFloating(n1) && isFloating(n2)) {
            return Double.compare(n1.doubleValue(), n2.doubleValue());
        }
        if (n1 instanceof BigDecimal b1 && n2 instanceof BigDecimal b2) {
            return b1.compareTo(b2);
        }
        if (n1 instanceof BigInteger b1 && n2 instanceof BigInteger b2) {
            return b1.compareTo(b2);
        }
        return ParserNumber.toBigDecimal(n1).compareTo(ParserNumber.toBigDecimal(n2));
    }

    private static boolean isIntegral(Number number) {
        return number instanceof Integer || number instanceof Long || number instanceof Short || number instanceof Byte;
    }

    private static boolean isFloating(Number number) {
        return number instanceof Double || number instanceof Float;
    }

    /**
     * The types ordered by their own {@code compareTo}: the date/time types (whose texts order wrongly across time
     * zones or offsets, for years beyond 9999, for durations, ...) and booleans. Enums and UUIDs keep the text order
     * - a database orders an enum stored by its name, and a UUID by its hexadecimal form, which the signed
     * {@code UUID.compareTo} does not follow.
     */
    private static boolean isNaturallyOrdered(Object value) {
        return value instanceof Comparable && (value instanceof TemporalAccessor || value instanceof Duration
                || value instanceof Period || value instanceof Boolean);
    }

    /**
     * Texts compared character by character after upper-casing each one: the order of
     * {@code s1.toUpperCase().compareTo(s2.toUpperCase())}, without building two new strings on every comparison.
     * (It differs from it only for the few characters whose upper case is longer, like {@code ß}, and it does not
     * depend on the default locale.)
     */
    public static int compareTextIgnoreCase(String s1, String s2) {
        int length1 = s1.length();
        int length2 = s2.length();
        int length = Math.min(length1, length2);
        for (int i = 0; i < length; i++) {
            char c1 = s1.charAt(i);
            char c2 = s2.charAt(i);
            if (c1 != c2) {
                c1 = Character.toUpperCase(c1);
                c2 = Character.toUpperCase(c2);
                if (c1 != c2) {
                    return c1 - c2;
                }
            }
        }
        return length1 - length2;
    }

    public List<OrderField<E, ?, ?>> getOrderList() {
        return orderList;
    }

    public void setOrderList(List<OrderField<E, ?, ?>> orderList) {
        this.orderList = orderList;
    }

}
