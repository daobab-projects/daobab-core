package io.daobab.target.buffer.function.command;

import io.daobab.model.Column;
import io.daobab.target.buffer.single.Plates;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;

/**
 * The {@code MAX} aggregate: the greatest value of the numeric column across the buffer, per Java numeric type.
 * As in SQL, a {@code null} is skipped, and a buffer without any value gives {@code null}.
 * <p>
 * It used to start from 0, so a column of negative values gave 0 and an empty buffer 0 as well. It also inherited
 * {@link Sum}'s functions over a list of fields, so applied to one it returned the sum.
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
@SuppressWarnings("unused")
public class Max extends Sum {

    public Max() {
        map.put(Double.class, this::maxDouble);
        map.put(Float.class, this::maxFloat);
        map.put(Long.class, this::maxLong);
        map.put(Integer.class, this::maxInt);
        map.put(BigDecimal.class, this::maxBigDecimal);
        map.put(BigInteger.class, this::maxBigInteger);
        map.put(Short.class, this::maxShort);
        map.put(Byte.class, this::maxByte);

        mapField.put(Double.class, this::maxDoubleField);
        mapField.put(Float.class, this::maxFloatField);
        mapField.put(Long.class, this::maxLongField);
        mapField.put(Integer.class, this::maxIntField);
        mapField.put(BigDecimal.class, this::maxBigDecimalField);
        mapField.put(BigInteger.class, this::maxBigIntegerField);
        mapField.put(Short.class, this::maxShortField);
        mapField.put(Byte.class, this::maxByteField);
    }

    private Double maxDouble(Plates plates, Column<?, ?, ?> finalColumn) {
        return maxDoubleField(values(plates, finalColumn));
    }

    private Float maxFloat(Plates plates, Column<?, ?, ?> finalColumn) {
        return maxFloatField(values(plates, finalColumn));
    }

    private Long maxLong(Plates plates, Column<?, ?, ?> finalColumn) {
        return maxLongField(values(plates, finalColumn));
    }

    private Integer maxInt(Plates plates, Column<?, ?, ?> finalColumn) {
        return maxIntField(values(plates, finalColumn));
    }

    private BigDecimal maxBigDecimal(Plates plates, Column<?, ?, ?> finalColumn) {
        return maxBigDecimalField(values(plates, finalColumn));
    }

    private BigInteger maxBigInteger(Plates plates, Column<?, ?, ?> finalColumn) {
        return maxBigIntegerField(values(plates, finalColumn));
    }

    private Short maxShort(Plates plates, Column<?, ?, ?> finalColumn) {
        return maxShortField(values(plates, finalColumn));
    }

    private Byte maxByte(Plates plates, Column<?, ?, ?> finalColumn) {
        return maxByteField(values(plates, finalColumn));
    }

    protected Double maxDoubleField(List<Double> plates) {
        return greatest(plates);
    }

    protected Float maxFloatField(List<Float> plates) {
        return greatest(plates);
    }

    protected Long maxLongField(List<Long> plates) {
        return greatest(plates);
    }

    protected Integer maxIntField(List<Integer> plates) {
        return greatest(plates);
    }

    protected BigDecimal maxBigDecimalField(List<BigDecimal> plates) {
        return greatest(plates);
    }

    protected BigInteger maxBigIntegerField(List<BigInteger> plates) {
        return greatest(plates);
    }

    protected Short maxShortField(List<Short> plates) {
        return greatest(plates);
    }

    protected Byte maxByteField(List<Byte> plates) {
        return greatest(plates);
    }

    /** The greatest of the non-null values, or {@code null} when there is none. */
    private static <T extends Comparable<T>> T greatest(List<T> values) {
        T rv = null;
        for (T value : values) {
            if (value != null && (rv == null || value.compareTo(rv) > 0)) {
                rv = value;
            }
        }
        return rv;
    }
}
