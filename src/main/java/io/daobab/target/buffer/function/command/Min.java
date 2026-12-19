package io.daobab.target.buffer.function.command;

import io.daobab.model.Column;
import io.daobab.target.buffer.single.Plates;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.List;

/**
 * The {@code MIN} aggregate: the least value of the numeric column across the buffer, per Java numeric type.
 * As in SQL, a {@code null} is skipped, and a buffer without any value gives {@code null}.
 * <p>
 * It used to start from the type's maximum, so an empty buffer gave {@code Integer.MAX_VALUE} (or alike). It also
 * inherited {@link Sum}'s functions over a list of fields, so applied to one it returned the sum.
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
@SuppressWarnings("unused")
public class Min extends Sum {

    public Min() {
        map.put(Double.class, this::minDouble);
        map.put(Float.class, this::minFloat);
        map.put(Long.class, this::minLong);
        map.put(Integer.class, this::minInt);
        map.put(BigDecimal.class, this::minBigDecimal);
        map.put(BigInteger.class, this::minBigInteger);
        map.put(Short.class, this::minShort);
        map.put(Byte.class, this::minByte);

        mapField.put(Double.class, this::minDoubleField);
        mapField.put(Float.class, this::minFloatField);
        mapField.put(Long.class, this::minLongField);
        mapField.put(Integer.class, this::minIntField);
        mapField.put(BigDecimal.class, this::minBigDecimalField);
        mapField.put(BigInteger.class, this::minBigIntegerField);
        mapField.put(Short.class, this::minShortField);
        mapField.put(Byte.class, this::minByteField);
    }

    private Double minDouble(Plates plates, Column<?, ?, ?> finalColumn) {
        return minDoubleField(values(plates, finalColumn));
    }

    private Float minFloat(Plates plates, Column<?, ?, ?> finalColumn) {
        return minFloatField(values(plates, finalColumn));
    }

    private Long minLong(Plates plates, Column<?, ?, ?> finalColumn) {
        return minLongField(values(plates, finalColumn));
    }

    private Integer minInt(Plates plates, Column<?, ?, ?> finalColumn) {
        return minIntField(values(plates, finalColumn));
    }

    private BigDecimal minBigDecimal(Plates plates, Column<?, ?, ?> finalColumn) {
        return minBigDecimalField(values(plates, finalColumn));
    }

    private BigInteger minBigInteger(Plates plates, Column<?, ?, ?> finalColumn) {
        return minBigIntegerField(values(plates, finalColumn));
    }

    private Short minShort(Plates plates, Column<?, ?, ?> finalColumn) {
        return minShortField(values(plates, finalColumn));
    }

    private Byte minByte(Plates plates, Column<?, ?, ?> finalColumn) {
        return minByteField(values(plates, finalColumn));
    }

    protected Double minDoubleField(List<Double> plates) {
        return least(plates);
    }

    protected Float minFloatField(List<Float> plates) {
        return least(plates);
    }

    protected Long minLongField(List<Long> plates) {
        return least(plates);
    }

    protected Integer minIntField(List<Integer> plates) {
        return least(plates);
    }

    protected BigDecimal minBigDecimalField(List<BigDecimal> plates) {
        return least(plates);
    }

    protected BigInteger minBigIntegerField(List<BigInteger> plates) {
        return least(plates);
    }

    protected Short minShortField(List<Short> plates) {
        return least(plates);
    }

    protected Byte minByteField(List<Byte> plates) {
        return least(plates);
    }

    /** The least of the non-null values, or {@code null} when there is none. */
    private static <T extends Comparable<T>> T least(List<T> values) {
        T rv = null;
        for (T value : values) {
            if (value != null && (rv == null || value.compareTo(rv) < 0)) {
                rv = value;
            }
        }
        return rv;
    }
}
