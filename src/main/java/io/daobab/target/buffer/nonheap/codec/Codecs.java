package io.daobab.target.buffer.nonheap.codec;

import io.daobab.target.buffer.nonheap.memory.Memory;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.*;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;

/**
 * The built-in codecs and the factories of new ones.
 * <p>
 * Each value keeps all it holds: a text all its characters (in UTF-8, of any length - the column's size is not a
 * limit), a decimal its scale ({@code 1.50} stays {@code 1.50}), a timestamp its nanoseconds, a date-time its
 * nanoseconds too.
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public final class Codecs {

    public static final FixedWidthCodec<Boolean> BOOLEAN = fixed(Boolean.class, 1,
            (m, a, v) -> m.putByte(a, (byte) (v ? 1 : 0)), (m, a) -> m.getByte(a) != 0);
    public static final FixedWidthCodec<Byte> BYTE = fixed(Byte.class, 1, Memory::putByte, Memory::getByte);
    public static final FixedWidthCodec<Short> SHORT = fixed(Short.class, 2, Memory::putShort, Memory::getShort);
    public static final FixedWidthCodec<Character> CHARACTER = fixed(Character.class, 2, Memory::putChar, Memory::getChar);
    public static final FixedWidthCodec<Integer> INTEGER = fixed(Integer.class, 4, Memory::putInt, Memory::getInt);
    public static final FixedWidthCodec<Long> LONG = fixed(Long.class, 8, Memory::putLong, Memory::getLong);
    public static final FixedWidthCodec<Float> FLOAT = fixed(Float.class, 4, Memory::putFloat, Memory::getFloat);
    public static final FixedWidthCodec<Double> DOUBLE = fixed(Double.class, 8, Memory::putDouble, Memory::getDouble);

    public static final FixedWidthCodec<Date> DATE = fixed(Date.class, 8,
            (m, a, v) -> m.putLong(a, v.getTime()), (m, a) -> new Date(m.getLong(a)));
    public static final FixedWidthCodec<java.sql.Date> SQL_DATE = fixed(java.sql.Date.class, 8,
            (m, a, v) -> m.putLong(a, v.getTime()), (m, a) -> new java.sql.Date(m.getLong(a)));
    public static final FixedWidthCodec<Time> SQL_TIME = fixed(Time.class, 8,
            (m, a, v) -> m.putLong(a, v.getTime()), (m, a) -> new Time(m.getLong(a)));
    public static final FixedWidthCodec<Timestamp> TIMESTAMP = fixed(Timestamp.class, 12,
            (m, a, v) -> {
                m.putLong(a, v.getTime());
                m.putInt(a + 8, v.getNanos());
            },
            (m, a) -> {
                Timestamp timestamp = new Timestamp(m.getLong(a));
                timestamp.setNanos(m.getInt(a + 8));
                return timestamp;
            });

    public static final FixedWidthCodec<LocalDate> LOCAL_DATE = fixed(LocalDate.class, 8,
            (m, a, v) -> m.putLong(a, v.toEpochDay()), (m, a) -> LocalDate.ofEpochDay(m.getLong(a)));
    public static final FixedWidthCodec<LocalTime> LOCAL_TIME = fixed(LocalTime.class, 8,
            (m, a, v) -> m.putLong(a, v.toNanoOfDay()), (m, a) -> LocalTime.ofNanoOfDay(m.getLong(a)));
    public static final FixedWidthCodec<LocalDateTime> LOCAL_DATE_TIME = fixed(LocalDateTime.class, 12,
            (m, a, v) -> {
                m.putLong(a, v.toEpochSecond(ZoneOffset.UTC));
                m.putInt(a + 8, v.getNano());
            },
            (m, a) -> LocalDateTime.ofEpochSecond(m.getLong(a), m.getInt(a + 8), ZoneOffset.UTC));
    public static final FixedWidthCodec<Instant> INSTANT = fixed(Instant.class, 12,
            (m, a, v) -> {
                m.putLong(a, v.getEpochSecond());
                m.putInt(a + 8, v.getNano());
            },
            (m, a) -> Instant.ofEpochSecond(m.getLong(a), m.getInt(a + 8)));
    public static final FixedWidthCodec<OffsetDateTime> OFFSET_DATE_TIME = fixed(OffsetDateTime.class, 16,
            (m, a, v) -> {
                m.putLong(a, v.toEpochSecond());
                m.putInt(a + 8, v.getNano());
                m.putInt(a + 12, v.getOffset().getTotalSeconds());
            },
            (m, a) -> OffsetDateTime.ofInstant(Instant.ofEpochSecond(m.getLong(a), m.getInt(a + 8)),
                    ZoneOffset.ofTotalSeconds(m.getInt(a + 12))));
    public static final FixedWidthCodec<UUID> UUID_CODEC = fixed(UUID.class, 16,
            (m, a, v) -> {
                m.putLong(a, v.getMostSignificantBits());
                m.putLong(a + 8, v.getLeastSignificantBits());
            },
            (m, a) -> new UUID(m.getLong(a), m.getLong(a + 8)));

    public static final VariableWidthCodec<String> STRING = variable(String.class,
            v -> v.getBytes(StandardCharsets.UTF_8), b -> new String(b, StandardCharsets.UTF_8));
    public static final VariableWidthCodec<byte[]> BYTES = variable(byte[].class, v -> v, b -> b);
    public static final VariableWidthCodec<BigInteger> BIG_INTEGER = variable(BigInteger.class,
            BigInteger::toByteArray, BigInteger::new);
    public static final VariableWidthCodec<BigDecimal> BIG_DECIMAL = variable(BigDecimal.class,
            Codecs::decimalBytes, Codecs::decimalOf);

    /**
     * Every built-in codec.
     */
    public static final List<ColumnCodec<?>> BUILT_IN = List.of(BOOLEAN, BYTE, SHORT, CHARACTER, INTEGER, LONG, FLOAT,
            DOUBLE, DATE, SQL_DATE, SQL_TIME, TIMESTAMP, LOCAL_DATE, LOCAL_TIME, LOCAL_DATE_TIME, INSTANT,
            OFFSET_DATE_TIME, UUID_CODEC, STRING, BYTES, BIG_INTEGER, BIG_DECIMAL);

    private Codecs() {
    }

    /**
     * A codec keeping a value in {@code width} bytes of the row.
     */
    public static <T> FixedWidthCodec<T> fixed(Class<T> type, int width, FixedWidthCodec.Writer<? super T> writer,
                                               FixedWidthCodec.Reader<? extends T> reader) {
        if (width <= 0) {
            throw new IllegalArgumentException("A fixed-width codec needs at least one byte: " + width);
        }
        return new Fixed<>(type, width, writer, reader);
    }

    /**
     * A codec keeping a value as bytes outside the row.
     */
    public static <T> VariableWidthCodec<T> variable(Class<T> type, Function<? super T, byte[]> encoder,
                                                     Function<byte[], ? extends T> decoder) {
        return new Variable<>(type, encoder, decoder);
    }

    /**
     * An enum by its ordinal, in four bytes. The buffer lives in this process only, so the ordinal cannot outlive a
     * change of the enum.
     */
    public static <E extends Enum<E>> FixedWidthCodec<E> enumByOrdinal(Class<E> type) {
        E[] constants = type.getEnumConstants();
        return fixed(type, 4, (m, a, v) -> m.putInt(a, v.ordinal()), (m, a) -> constants[m.getInt(a)]);
    }

    private static byte[] decimalBytes(BigDecimal value) {
        byte[] unscaled = value.unscaledValue().toByteArray();
        return ByteBuffer.allocate(4 + unscaled.length).putInt(value.scale()).put(unscaled).array();
    }

    private static BigDecimal decimalOf(byte[] bytes) {
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        int scale = buffer.getInt();
        return new BigDecimal(new BigInteger(bytes, 4, bytes.length - 4), scale);
    }

    private record Fixed<T>(Class<T> type, int width, FixedWidthCodec.Writer<? super T> writer,
                            FixedWidthCodec.Reader<? extends T> reader) implements FixedWidthCodec<T> {

        @Override
        public void write(Memory memory, long address, T value) {
            writer.write(memory, address, value);
        }

        @Override
        public T read(Memory memory, long address) {
            return reader.read(memory, address);
        }
    }

    private record Variable<T>(Class<T> type, Function<? super T, byte[]> encoder,
                               Function<byte[], ? extends T> decoder) implements VariableWidthCodec<T> {

        @Override
        public byte[] encode(T value) {
            return encoder.apply(value);
        }

        @Override
        public T decode(byte[] bytes) {
            return decoder.apply(bytes);
        }
    }
}
