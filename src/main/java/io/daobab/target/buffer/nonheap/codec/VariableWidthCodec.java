package io.daobab.target.buffer.nonheap.codec;

/**
 * A value of any length - a text, a decimal, a byte array... - kept as bytes outside the row, which holds only their
 * address and length. Build one with {@link Codecs#variable}.
 *
 * @param <T> the column's value type
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public non-sealed interface VariableWidthCodec<T> extends ColumnCodec<T> {

    /**
     * The bytes of a (non-null) value.
     */
    byte[] encode(T value);

    /**
     * The value of the bytes {@link #encode} gave.
     */
    T decode(byte[] bytes);
}
