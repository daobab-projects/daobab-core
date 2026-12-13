package io.daobab.statement.condition;

import io.daobab.error.MandatoryColumn;
import io.daobab.model.Column;
import io.daobab.model.Entity;
import io.daobab.model.TableColumn;
import io.daobab.query.marschal.Marshaller;
import io.daobab.statement.condition.base.OrderDirection;
import io.daobab.statement.condition.base.OrderField;
import io.daobab.target.Target;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The {@code ORDER BY} clause: an ordered list of columns (or identifiers), each ascending or descending.
 * The ordering is stored positionally in a map, keyed by direction and pointer, up to {@link #getCounter()}.
 * Built fluently: {@code new Order().asc(colA).desc(colB)}.
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public class Order {

    private Map<String, Object> orderMap = new HashMap<>();
    private int counter = 1;

    /**
     * An ordering ascending by the column.
     */
    public static Order ASC(Column<?, ?, ?> col) {
        Order o = new Order();
        return o.asc(col);
    }

    /** An ordering descending by the column. */
    public static Order DESC(Column<?, ?, ?> col) {
        Order o = new Order();
        return o.desc(col);
    }

    /** Appends an ascending ordering by the column. */
    @SuppressWarnings("java:S1845")
    public Order asc(Column<?, ?, ?> col) {
        getOrderMap().put(OrderDirection.ORDERASC + getCounter(), col);
        setCounter(getCounter() + 1);
        return this;
    }

    /** Appends a descending ordering by the column. */
    @SuppressWarnings("java:S1845")
    public Order desc(Column<?, ?, ?> col) {
        getOrderMap().put(OrderDirection.ORDERDESC + getCounter(), col);
        setCounter(getCounter() + 1);
        return this;
    }

    /** Appends an ascending ordering by the named column/identifier. */
    @SuppressWarnings("java:S1845")
    public Order asc(String identifier) {
        getOrderMap().put(OrderDirection.ORDERASC + getCounter(), identifier);
        setCounter(getCounter() + 1);
        return this;
    }

    /** Appends a descending ordering by the named column/identifier. */
    @SuppressWarnings("java:S1845")
    public Order desc(String identifier) {
        getOrderMap().put(OrderDirection.ORDERDESC + getCounter(), identifier);
        setCounter(getCounter() + 1);
        return this;
    }

    /** The next free pointer; the orderings occupy the pointers {@code 1 .. counter - 1}. */
    /**
     * A new ordering: by the columns of this one, then by the columns of {@code next}. Neither is changed.
     */
    public Order then(Order next) {
        Order combined = new Order();
        for (Order order : List.of(this, next)) {
            for (int i = 1; i < order.getCounter(); i++) {
                String kind = order.getOrderKindForPointer(i);
                Object field = order.getObjectForPointer(i);
                if (kind != null && field != null) {
                    combined.getOrderMap().put(kind + combined.getCounter(), field);
                    combined.setCounter(combined.getCounter() + 1);
                }
            }
        }
        return combined;
    }

    public int getCounter() {
        return counter;
    }

    private void setCounter(int counter) {
        this.counter = counter;
    }

    /** The direction ({@code ORDERASC}/{@code ORDERDESC}) at the given pointer, or {@code null}. */
    public String getOrderKindForPointer(int pointer) {
        Object asc = getOrderMap().get(OrderDirection.ORDERASC + pointer);
        Object desc = getOrderMap().get(OrderDirection.ORDERDESC + pointer);
        if (asc == null && desc != null) return OrderDirection.ORDERDESC;
        if (asc != null && desc == null) return OrderDirection.ORDERASC;
        return null;
    }

    /** The ordered column (or identifier) at the given pointer, or {@code null}. */
    public Object getObjectForPointer(int pointer) {
        Object asc = getOrderMap().get(OrderDirection.ORDERASC + pointer);
        Object desc = getOrderMap().get(OrderDirection.ORDERDESC + pointer);
        if (asc == null && desc != null) return desc;
        if (asc != null && desc == null) return asc;
        return null;
    }

    /**
     * The ordering as a list of {@link OrderField}s. Only the {@link Column}-based entries are included;
     * identifier-based ones are skipped, so an in-memory buffer ordering may drop string-based arguments.
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    //Warning. If query is related to in-memory buffers, this order may skip string based arguments.
    public List<OrderField> toOrderFieldList() {
        List<OrderField> rv = new ArrayList<>();
        for (int i = 1; i < getCounter(); i++) {
            Object field = getObjectForPointer(i);
            if (!(field instanceof Column)) {
                continue;
            }
            String orderkind = getOrderKindForPointer(i);
            rv.add(new OrderField<>(((Column) field), orderkind));
        }
        return rv;
    }

    /** The raw ordering map. */
    public Map<String, Object> getOrderMap() {
        return orderMap;
    }

    /** Replaces the raw ordering map. */
    public void setOrderMap(Map<String, Object> orderMap) {
        this.orderMap = orderMap;
    }

    /** Serializes the ordering to a remote-friendly map (entities and columns marshalled). */
    public Map<String, Object> toMap() {
        Map<String, Object> rv = new HashMap<>();
        for (Map.Entry<String, Object> entry : orderMap.entrySet()) {
            Object val = entry.getValue();
            if (val instanceof Entity valEntity) {
                rv.put(entry.getKey(), Marshaller.marshalEntity(valEntity));
            } else if (val instanceof Column<?, ?, ?> column) {
                //the column itself references its entity, which references the column: a JSON mapper sending
                //the remote query met a cycle
                rv.put(entry.getKey(), Marshaller.marshallColumnToString(column));
            } else if (val instanceof TableColumn tableColumn) {
                rv.put(entry.getKey(), Marshaller.marshallColumnToString(tableColumn));
            } else {
                rv.put(entry.getKey(), val);
            }
        }
        return rv;
    }


    /** Rebuilds the ordering from its remote representation (not implemented yet). */
    /**
     * Rebuilds the order sent in a remote query ({@link #toMap()}): a marshalled column, or an identifier.
     *
     * @param target the target the columns are resolved against
     * @param map    the remote representation
     * @return the order, or {@code null} when the map holds none
     */
    @SuppressWarnings("unchecked")
    public static Order fromRemote(Target target, Map<String, Object> map) {
        if (map == null || map.isEmpty()) return null;
        Order rv = new Order();
        for (int pointer = 1; ; pointer++) {
            Object asc = map.get(OrderDirection.ORDERASC + pointer);
            Object desc = map.get(OrderDirection.ORDERDESC + pointer);
            Object field = asc != null ? asc : desc;
            if (field == null) {
                return rv;
            }
            boolean ascending = asc != null;
            if (field instanceof Map) {
                Column<?, ?, ?> column = Marshaller.fromRemote(target, (Map<String, Object>) field);
                if (column == null) throw new MandatoryColumn();
                if (ascending) rv.asc(column);
                else rv.desc(column);
            } else {
                if (ascending) rv.asc(String.valueOf(field));
                else rv.desc(String.valueOf(field));
            }
        }
    }
}
