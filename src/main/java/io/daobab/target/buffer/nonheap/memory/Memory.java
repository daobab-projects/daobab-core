package io.daobab.target.buffer.nonheap.memory;

/**
 * Off-heap bytes read and written at absolute addresses - the only access the column codecs have to the memory they
 * keep their values in. Nothing in it moves a position, so any number of threads may read at once.
 * <p>
 * The buffers keep their rows in direct {@link java.nio.ByteBuffer} pages (an address is a page number in the high
 * 32 bits and an offset in the low ones); an implementation over a {@code java.lang.foreign.MemorySegment} - one
 * address space, freed when its arena closes - would implement this interface in their place.
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public interface Memory {

    byte getByte(long address);

    void putByte(long address, byte value);

    short getShort(long address);

    void putShort(long address, short value);

    char getChar(long address);

    void putChar(long address, char value);

    int getInt(long address);

    void putInt(long address, int value);

    long getLong(long address);

    void putLong(long address, long value);

    float getFloat(long address);

    void putFloat(long address, float value);

    double getDouble(long address);

    void putDouble(long address, double value);

    /**
     * Fills {@code target} with the bytes from the address on.
     */
    void getBytes(long address, byte[] target);

    /**
     * Writes all the bytes of {@code source} from the address on.
     */
    void putBytes(long address, byte[] source);

    /**
     * The bytes of off-heap memory held.
     */
    long reservedBytes();
}
