package io.daobab.target.buffer.function.command;

import io.daobab.model.Column;
import io.daobab.target.buffer.single.Plates;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.List;
import java.util.Objects;

/**
 * The {@code AVG} aggregate: the {@link Sum} of the numeric column divided by the number of its values, per Java
 * numeric type. As in SQL, a {@code null} is neither summed nor counted, and a buffer without any value gives
 * {@code null}. Integer types divide with truncation (summed as a {@code long}, so the sum does not overflow the
 * type); {@code BigDecimal} rounds half-up, at the scale of the sum.
 * <p>
 * It used to divide by the number of rows, nulls included (and by zero for an empty buffer), and, inheriting
 * {@link Sum}'s functions over a list of fields, returned the sum when applied to one.
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
@SuppressWarnings("unused")
public class Avg extends Sum {

    public Avg() {
        map.put(Double.class, this::avgDouble);
        map.put(Float.class, this::avgFloat);
        map.put(Long.class, this::avgLong);
        map.put(Integer.class, this::avgInt);
        map.put(BigDecimal.class, this::avgBigDecimal);
        map.put(BigInteger.class, this::avgBigInteger);
        map.put(Short.class, this::avgShort);
        map.put(Byte.class, this::avgByte);

        mapField.put(Double.class, this::avgDoubleField);
        mapField.put(Float.class, this::avgFloatField);
        mapField.put(Long.class, this::avgLongField);
        mapField.put(Integer.class, this::avgIntField);
        mapField.put(BigDecimal.class, this::avgBigDecimalField);
        mapField.put(BigInteger.class, this::avgBigIntegerField);
        mapField.put(Short.class, this::avgShortField);
        mapField.put(Byte.class, this::avgByteField);
    }

    private Double avgDouble(Plates plates, Column<?, ?, ?> finalColumn) {
        return avgDoubleField(values(plates, finalColumn));
    }

    private Float avgFloat(Plates plates, Column<?, ?, ?> finalColumn) {
        return avgFloatField(values(plates, finalColumn));
    }

    private Long avgLong(Plates plates, Column<?, ?, ?> finalColumn) {
        return avgLongField(values(plates, finalColumn));
    }

    private Integer avgInt(Plates plates, Column<?, ?, ?> finalColumn) {
        return avgIntField(values(plates, finalColumn));
    }

    private BigDecimal avgBigDecimal(Plates plates, Column<?, ?, ?> finalColumn) {
        return avgBigDecimalField(values(plates, finalColumn));
    }

    private BigInteger avgBigInteger(Plates plates, Column<?, ?, ?> finalColumn) {
        return avgBigIntegerField(values(plates, finalColumn));
    }

    private Short avgShort(Plates plates, Column<?, ?, ?> finalColumn) {
        return avgShortField(values(plates, finalColumn));
    }

    private Byte avgByte(Plates plates, Column<?, ?, ?> finalColumn) {
        return avgByteField(values(plates, finalColumn));
    }

    protected Double avgDoubleField(List<Double> plates) {
        long count = count(plates);
        return count == 0 ? null : sumDoubleField(plates) / count;
    }

    protected Float avgFloatField(List<Float> plates) {
        long count = count(plates);
        return count == 0 ? null : sumFloatField(plates) / count;
    }

    protected Long avgLongField(List<Long> plates) {
        long count = count(plates);
        return count == 0 ? null : longSum(plates) / count;
    }

    protected Integer avgIntField(List<Integer> plates) {
        long count = count(plates);
        return count == 0 ? null : (int) (longSum(plates) / count);
    }

    protected BigDecimal avgBigDecimalField(List<BigDecimal> plates) {
        long count = count(plates);
        return count == 0 ? null : sumBigDecimalField(plates).divide(BigDecimal.valueOf(count), RoundingMode.HALF_UP);
    }

    protected BigInteger avgBigIntegerField(List<BigInteger> plates) {
        long count = count(plates);
        return count == 0 ? null : sumBigIntegerField(plates).divide(BigInteger.valueOf(count));
    }

    protected Short avgShortField(List<Short> plates) {
        long count = count(plates);
        return count == 0 ? null : (short) (longSum(plates) / count);
    }

    protected Byte avgByteField(List<Byte> plates) {
        long count = count(plates);
        return count == 0 ? null : (byte) (longSum(plates) / count);
    }

    private static long count(List<?> values) {
        return values.stream().filter(Objects::nonNull).count();
    }

    private static long longSum(List<? extends Number> values) {
        return values.stream().filter(Objects::nonNull).mapToLong(Number::longValue).sum();
    }
}
