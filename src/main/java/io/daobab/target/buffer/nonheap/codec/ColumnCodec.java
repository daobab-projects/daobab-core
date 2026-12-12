package io.daobab.target.buffer.nonheap.codec;

/**
 * How an off-heap buffer keeps the values of a column type: in a fixed number of bytes in the row
 * ({@link FixedWidthCodec}), or as bytes of any length kept outside the row ({@link VariableWidthCodec}). A null
 * never reaches a codec - the row marks it in its own bitmap.
 *
 * @param <T> the column's value type
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 * @see CodecRegistry
 * @see Codecs
 */
public sealed interface ColumnCodec<T> permits FixedWidthCodec, VariableWidthCodec {

    /**
     * The value type.
     */
    Class<T> type();
}
