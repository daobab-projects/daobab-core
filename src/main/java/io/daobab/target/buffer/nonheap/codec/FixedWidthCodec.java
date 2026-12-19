package io.daobab.target.buffer.nonheap.codec;

import io.daobab.target.buffer.nonheap.memory.Memory;

/**
 * A value kept in the row in {@link #width()} bytes: a number, a date, a UUID... Build one with
 * {@link Codecs#fixed}.
 *
 * @param <T> the column's value type
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public non-sealed interface FixedWidthCodec<T> extends ColumnCodec<T> {

    /**
     * The bytes a value takes.
     */
    int width();

    /**
     * Writes a (non-null) value at the address.
     */
    void write(Memory memory, long address, T value);

    /**
     * Reads the value at the address.
     */
    T read(Memory memory, long address);

    /**
     * The writing half of a codec.
     */
    @FunctionalInterface
    interface Writer<T> {
        void write(Memory memory, long address, T value);
    }

    /**
     * The reading half of a codec.
     */
    @FunctionalInterface
    interface Reader<T> {
        T read(Memory memory, long address);
    }
}
