package io.daobab.target.buffer.nonheap.memory;

/**
 * The fixed-width row slots, in pages that double in size - the first one holds the initial capacity - until a page
 * reaches {@value #MAX_PAGE_BYTES} bytes; the next ones keep that size. A slot's address takes a shift and a mask, and
 * a growing buffer never copies its rows (the pages used to be merged into ones twice as large).
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public final class RowPages extends DirectPages {

    static final int MAX_PAGE_BYTES = 1 << 26;
    private static final int MIN_FIRST_ROWS = 16;

    private final int rowWidth;
    /** log2 of the rows of the first page. */
    private final int firstShift;
    /** log2 of the rows of a page of the largest size. */
    private final int capShift;
    /** The pages from 0 to this one double; together they hold the rows below 1 << capShift. */
    private final int doublingPages;

    public RowPages(int rowWidth, int initialRows) {
        this.rowWidth = rowWidth;
        int capRows = Integer.highestOneBit(Math.max(1, MAX_PAGE_BYTES / rowWidth));
        int wanted = Math.max(MIN_FIRST_ROWS, initialRows);
        int firstRows = Math.min(capRows, wanted > (1 << 30) ? 1 << 30 : Integer.highestOneBit(wanted - 1) << 1);
        this.firstShift = Integer.numberOfTrailingZeros(firstRows);
        this.capShift = Integer.numberOfTrailingZeros(capRows);
        this.doublingPages = capShift - firstShift;
        addPage(firstRows * rowWidth);
    }

    /**
     * The address of the slot's first byte (its page has to exist: see {@link #ensureSlot}).
     */
    public long rowAddress(int slot) {
        if (slot >>> capShift == 0) {
            int q = slot >>> firstShift;
            if (q == 0) {
                return address(0, slot * rowWidth);
            }
            int page = 32 - Integer.numberOfLeadingZeros(q);
            return address(page, (slot - (1 << (firstShift + page - 1))) * rowWidth);
        }
        int page = doublingPages + (slot >>> capShift);
        return address(page, (slot & ((1 << capShift) - 1)) * rowWidth);
    }

    /**
     * Adds the pages up to the one holding the slot.
     */
    public void ensureSlot(int slot) {
        int page = pageOf(rowAddress(slot));
        while (pageCount() <= page) {
            addPage(rowsOfPage(pageCount()) * rowWidth);
        }
    }

    private int rowsOfPage(int page) {
        if (page == 0) {
            return 1 << firstShift;
        }
        return page <= doublingPages ? 1 << (firstShift + page - 1) : 1 << capShift;
    }
}
