package io.daobab.statement.condition.base;

import io.daobab.model.Plate;
import io.daobab.model.RelatedTo;

import java.util.Comparator;
import java.util.List;

/**
 * OrderBy comparator for cached entities
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
@SuppressWarnings({"unchecked", "rawtypes"})
public class OrderComparatorPlate implements Comparator<Plate> {

    private List<OrderField> orderList;

    public OrderComparatorPlate(List<OrderField> order) {
        setOrderList(order);
    }


    @Override
    public int compare(Plate o1, Plate o2) {

        if (o1 == null && o2 == null) return 0;
        if (o1 != null && o2 == null) return 1;
        if (o1 == null) return -1;

        for (OrderField<?, ?, ?> fo : getOrderList()) {

            Object v1 = o1.getValue(((OrderField<?, ?, RelatedTo>) fo).getField());
            Object v2 = o2.getValue(((OrderField<?, ?, RelatedTo>) fo).getField());

            int result = OrderComparator.compareAscending(v1, v2);
            if (result != 0) {
                return OrderDirection.ORDERASC.equals(fo.getDirection()) ? result : -result;
            }
        }
        return 0;
    }

    public List<OrderField> getOrderList() {
        return orderList;
    }

    public void setOrderList(List<OrderField> orderList) {
        this.orderList = orderList;
    }

}
