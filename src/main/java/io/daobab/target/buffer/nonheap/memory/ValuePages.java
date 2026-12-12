package io.daobab.target.buffer.nonheap.memory;

/**
 * The values of the variable-width columns (texts, decimals, byte arrays...), appended one after another into pages
 * which double from {@value #FIRST_PAGE_BYTES} to {@value #MAX_PAGE_BYTES} bytes; a value larger than that gets a page
 * of its own. A row keeps the address and the length of its value. Nothing is freed in place: the space of a removed
 * row's values is reclaimed when the row store compacts them into new pages.
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public final class ValuePages extends DirectPages {

    public static final int FIRST_PAGE_BYTES = 1 << 12;
    static final int MAX_PAGE_BYTES = 1 << 23;

    private int nextPageBytes;
    private int current = -1;
    private int used;
    private int capacity;

    public ValuePages(int firstPageBytes) {
        this.nextPageBytes = Math.min(MAX_PAGE_BYTES, Math.max(FIRST_PAGE_BYTES, firstPageBytes));
    }

    /**
     * Copies the bytes in.
     *
     * @return the address of the first one
     */
    public long append(byte[] bytes) {
        if (current < 0 || capacity - used < bytes.length) {
            int pageBytes = Math.max(nextPageBytes, bytes.length);
            current = addPage(pageBytes);
            capacity = pageBytes;
            used = 0;
            nextPageBytes = Math.min(MAX_PAGE_BYTES, nextPageBytes * 2);
        }
        long address = address(current, used);
        putBytes(address, bytes);
        used += bytes.length;
        return address;
    }
}
