package io.daobab.target.buffer.nonheap.codec;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The codec of each column type an off-heap buffer can hold: the {@link Codecs#BUILT_IN built-in} ones, any enum (by
 * its ordinal) and whatever is {@link #register registered}. A type is matched exactly - a codec of a superclass would
 * read back a value of the wrong class.
 *
 * <pre>
 * CodecRegistry codecs = new CodecRegistry()
 *         .register(Money.class, Codecs.variable(Money.class, Money::toBytes, Money::of));
 * NonHeapEntities&lt;Payment&gt; payments = new NonHeapEntities&lt;&gt;(list, codecs);
 * </pre>
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public final class CodecRegistry {

    private final Map<Class<?>, ColumnCodec<?>> codecs = new ConcurrentHashMap<>();

    /**
     * A registry of the built-in codecs.
     */
    public CodecRegistry() {
        Codecs.BUILT_IN.forEach(codec -> codecs.put(codec.type(), codec));
        codecs.put(boolean.class, Codecs.BOOLEAN);
        codecs.put(byte.class, Codecs.BYTE);
        codecs.put(short.class, Codecs.SHORT);
        codecs.put(char.class, Codecs.CHARACTER);
        codecs.put(int.class, Codecs.INTEGER);
        codecs.put(long.class, Codecs.LONG);
        codecs.put(float.class, Codecs.FLOAT);
        codecs.put(double.class, Codecs.DOUBLE);
    }

    /**
     * Registers (or replaces) the codec of a type.
     *
     * @return this registry
     */
    public <T> CodecRegistry register(Class<T> type, ColumnCodec<T> codec) {
        codecs.put(type, codec);
        return this;
    }

    /**
     * The codec of a type, if there is one.
     */
    @SuppressWarnings({"unchecked", "rawtypes"})
    public <T> Optional<ColumnCodec<T>> codecFor(Class<T> type) {
        ColumnCodec<?> codec = codecs.get(type);
        if (codec == null && type.isEnum()) {
            codec = codecs.computeIfAbsent(type, enumType -> Codecs.enumByOrdinal((Class) enumType));
        }
        return Optional.ofNullable((ColumnCodec<T>) codec);
    }
}
