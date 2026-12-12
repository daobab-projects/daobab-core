package io.daobab.statement.condition.base;

import io.daobab.model.Entity;
import io.daobab.model.RelatedTo;
import io.daobab.parser.ParserNumber;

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
     * Compares two column values in their natural ascending order - numbers by value, dates by time, strings and
     * anything else case-insensitively by their text; a {@code null} sorts before any value. The direction of an
     * {@link OrderField} is applied on top of it.
     * <p>
     * Numbers and dates used to be compared one way and strings the other, and the ascending direction then
     * reversed both, so an ascending order by a numeric or date column came out descending (and a null threw).
     */
    public static int compareAscending(Object v1, Object v2) {
        if (v1 == null || v2 == null) {
            if (v1 == v2) return 0;
            return v1 == null ? -1 : 1;
        }
        if (v1 instanceof Number n1 && v2 instanceof Number n2) {
            return ParserNumber.toBigDecimal(n1).compareTo(ParserNumber.toBigDecimal(n2));
        }
        if (v1 instanceof Date d1 && v2 instanceof Date d2) {
            return Long.compare(d1.getTime(), d2.getTime());
        }
        return v1.toString().toUpperCase().compareTo(v2.toString().toUpperCase());
    }

    public List<OrderField<E, ?, ?>> getOrderList() {
        return orderList;
    }

    public void setOrderList(List<OrderField<E, ?, ?>> orderList) {
        this.orderList = orderList;
    }

}
