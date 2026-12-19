package io.daobab.target.buffer.nonheap.memory;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/**
 * {@link Memory} in direct {@link ByteBuffer} pages: an address is the page number in its high 32 bits and the offset
 * in the page in the low ones. A value never spans two pages. Every access is absolute - no buffer position is moved -
 * so the pages can be read by many threads at once; adding a page needs the caller's exclusive access.
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
abstract sealed class DirectPages implements Memory permits RowPages, ValuePages {

    private ByteBuffer[] pages = new ByteBuffer[8];
    private int pageCount;
    private long reservedBytes;

    static long address(int page, int offset) {
        return ((long) page << 32) | offset;
    }

    static int pageOf(long address) {
        return (int) (address >>> 32);
    }

    /**
     * Adds a zeroed page.
     *
     * @return its number
     */
    final int addPage(int bytes) {
        if (pageCount == pages.length) {
            pages = Arrays.copyOf(pages, pageCount * 2);
        }
        pages[pageCount] = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder());
        reservedBytes += bytes;
        return pageCount++;
    }

    final int pageCount() {
        return pageCount;
    }

    private ByteBuffer page(long address) {
        return pages[(int) (address >>> 32)];
    }

    private static int offset(long address) {
        return (int) address;
    }

    @Override
    public final long reservedBytes() {
        return reservedBytes;
    }

    @Override
    public final byte getByte(long address) {
        return page(address).get(offset(address));
    }

    @Override
    public final void putByte(long address, byte value) {
        page(address).put(offset(address), value);
    }

    @Override
    public final short getShort(long address) {
        return page(address).getShort(offset(address));
    }

    @Override
    public final void putShort(long address, short value) {
        page(address).putShort(offset(address), value);
    }

    @Override
    public final char getChar(long address) {
        return page(address).getChar(offset(address));
    }

    @Override
    public final void putChar(long address, char value) {
        page(address).putChar(offset(address), value);
    }

    @Override
    public final int getInt(long address) {
        return page(address).getInt(offset(address));
    }

    @Override
    public final void putInt(long address, int value) {
        page(address).putInt(offset(address), value);
    }

    @Override
    public final long getLong(long address) {
        return page(address).getLong(offset(address));
    }

    @Override
    public final void putLong(long address, long value) {
        page(address).putLong(offset(address), value);
    }

    @Override
    public final float getFloat(long address) {
        return page(address).getFloat(offset(address));
    }

    @Override
    public final void putFloat(long address, float value) {
        page(address).putFloat(offset(address), value);
    }

    @Override
    public final double getDouble(long address) {
        return page(address).getDouble(offset(address));
    }

    @Override
    public final void putDouble(long address, double value) {
        page(address).putDouble(offset(address), value);
    }

    @Override
    public final void getBytes(long address, byte[] target) {
        page(address).get(offset(address), target);
    }

    @Override
    public final void putBytes(long address, byte[] source) {
        page(address).put(offset(address), source);
    }
}
