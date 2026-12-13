package io.daobab.target.buffer.nonheap;

import io.daobab.target.buffer.nonheap.codec.ColumnCodec;
import io.daobab.target.buffer.nonheap.codec.FixedWidthCodec;
import io.daobab.target.buffer.nonheap.codec.VariableWidthCodec;
import io.daobab.target.buffer.nonheap.memory.RowPages;
import io.daobab.target.buffer.nonheap.memory.ValuePages;

import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.Objects;

/**
 * The rows of an off-heap buffer. Each row takes a fixed-width slot: a bitmap of its null columns, then one field per
 * column - the value itself for a {@link FixedWidthCodec}, the address and the length of its bytes for a
 * {@link VariableWidthCodec}, which keeps them in {@link ValuePages} (so a text has no size limit). A row is found by
 * its position (0 to {@link #size()} - 1, in the order the rows were added); a removed row's slot is reused, and the
 * bytes of its values are reclaimed when they outweigh the live ones.
 * <p>
 * Not synchronized: the buffer reads under a shared lock and changes under an exclusive one.
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
final class RowStore {

    /** The bytes of a reference to a variable-width value: its address and its length. */
    private static final int REFERENCE_BYTES = 12;
    /** The dead bytes of variable-width values worth a compaction, when they outweigh the live ones too. */
    private static final long COMPACTION_MIN_BYTES = 1L << 20;

    private final Field[] fields;
    private final boolean hasVariableFields;
    private final RowPages rows;
    private ValuePages values;

    /** The slot of each position. */
    private int[] slots = new int[16];
    private int size;
    private int[] freeSlots = new int[8];
    private int freeCount;
    private int nextSlot;

    private long liveValueBytes;
    private long deadValueBytes;

    RowStore(List<ColumnCodec<?>> codecs, int initialRows) {
        int nullBytes = (codecs.size() + 7) >>> 3;
        int offset = nullBytes;
        fields = new Field[codecs.size()];
        boolean variable = false;
        for (int column = 0; column < fields.length; column++) {
            ColumnCodec<?> codec = codecs.get(column);
            fields[column] = Field.of(codec, offset);
            offset += switch (codec) {
                case FixedWidthCodec<?> fixed -> fixed.width();
                case VariableWidthCodec<?> ignored -> REFERENCE_BYTES;
            };
            variable |= codec instanceof VariableWidthCodec<?>;
        }
        hasVariableFields = variable;
        rows = new RowPages(Math.max(1, offset), initialRows);
    }

    int size() {
        return size;
    }

    long reservedBytes() {
        return rows.reservedBytes() + (values == null ? 0 : values.reservedBytes());
    }

    /**
     * The column whose value is not of its codec's type, or -1.
     */
    int mismatchedColumn(Object[] row) {
        for (int column = 0; column < fields.length; column++) {
            if (row[column] != null && !fields[column].type().isInstance(row[column])) {
                return column;
            }
        }
        return -1;
    }

    /**
     * Adds a row at the next position (its values checked by {@link #mismatchedColumn} first).
     */
    void add(Object[] row) {
        int slot = freeCount > 0 ? freeSlots[--freeCount] : nextSlot++;
        rows.ensureSlot(slot);
        writeRow(rows.rowAddress(slot), row);
        if (size == slots.length) {
            slots = Arrays.copyOf(slots, size * 2);
        }
        slots[size++] = slot;
    }

    /**
     * Replaces the values of the row at the position (checked by {@link #mismatchedColumn} first): the row keeps its
     * position.
     */
    void replace(int position, Object[] row) {
        long base = rows.rowAddress(slots[Objects.checkIndex(position, size)]);
        releaseValues(base);
        writeRow(base, row);
        compactIfWasteful();
    }

    /**
     * Removes the row at the position: the rows after it move one position down.
     */
    void remove(int position) {
        Objects.checkIndex(position, size);
        int slot = slots[position];
        releaseValues(rows.rowAddress(slot));
        System.arraycopy(slots, position + 1, slots, position, size - position - 1);
        size--;
        freeSlot(slot);
        compactIfWasteful();
    }

    /**
     * Removes the rows at the positions, in one pass: the rows left keep their order and move down.
     */
    void removeAll(BitSet positions) {
        int kept = 0;
        for (int position = 0; position < size; position++) {
            int slot = slots[position];
            if (positions.get(position)) {
                releaseValues(rows.rowAddress(slot));
                freeSlot(slot);
            } else {
                slots[kept++] = slot;
            }
        }
        size = kept;
        compactIfWasteful();
    }

    private void writeRow(long base, Object[] row) {
        int nullBytes = (fields.length + 7) >>> 3;
        for (int b = 0; b < nullBytes; b++) {
            byte nulls = 0;
            for (int bit = 0; bit < 8 && (b << 3) + bit < fields.length; bit++) {
                if (row[(b << 3) + bit] == null) {
                    nulls |= (byte) (1 << bit);
                }
            }
            rows.putByte(base + b, nulls);
        }
        for (int column = 0; column < fields.length; column++) {
            if (row[column] != null) {
                fields[column].write(this, base, row[column]);
            }
        }
    }

    /**
     * Counts the variable-width values of the row as dead bytes (the row is removed or rewritten).
     */
    private void releaseValues(long base) {
        if (!hasVariableFields) {
            return;
        }
        for (int column = 0; column < fields.length; column++) {
            if (fields[column] instanceof Variable variable && !isNull(base, column)) {
                int length = rows.getInt(base + variable.offset() + 8);
                liveValueBytes -= length;
                deadValueBytes += length;
            }
        }
    }

    private void freeSlot(int slot) {
        if (freeCount == freeSlots.length) {
            freeSlots = Arrays.copyOf(freeSlots, freeCount * 2);
        }
        freeSlots[freeCount++] = slot;
    }

    /**
     * The value of a column of the row at the position.
     */
    Object read(int position, int column) {
        long base = rows.rowAddress(slots[Objects.checkIndex(position, size)]);
        return isNull(base, column) ? null : fields[column].read(this, base);
    }

    /**
     * Whether the column of the row at the position is null (its value is not read).
     */
    boolean isNull(int position, int column) {
        return isNull(rows.rowAddress(slots[Objects.checkIndex(position, size)]), column);
    }

    /**
     * The values of the row at the position, by column.
     */
    Object[] readRow(int position) {
        long base = rows.rowAddress(slots[Objects.checkIndex(position, size)]);
        Object[] row = new Object[fields.length];
        for (int column = 0; column < fields.length; column++) {
            row[column] = isNull(base, column) ? null : fields[column].read(this, base);
        }
        return row;
    }

    private boolean isNull(long base, int column) {
        return (rows.getByte(base + (column >>> 3)) & (1 << (column & 7))) != 0;
    }

    private long append(byte[] bytes) {
        if (values == null) {
            values = new ValuePages(ValuePages.FIRST_PAGE_BYTES);
        }
        liveValueBytes += bytes.length;
        return values.append(bytes);
    }

    private byte[] valueBytes(long base, Variable field) {
        byte[] bytes = new byte[rows.getInt(base + field.offset() + 8)];
        values.getBytes(rows.getLong(base + field.offset()), bytes);
        return bytes;
    }

    /**
     * Copies the live variable-width values into new pages once the removed rows' ones outweigh them.
     */
    private void compactIfWasteful() {
        if (values == null || deadValueBytes < COMPACTION_MIN_BYTES || deadValueBytes < liveValueBytes) {
            return;
        }
        ValuePages compacted = new ValuePages((int) Math.min(Integer.MAX_VALUE, liveValueBytes));
        for (int position = 0; position < size; position++) {
            long base = rows.rowAddress(slots[position]);
            for (int column = 0; column < fields.length; column++) {
                if (fields[column] instanceof Variable variable && !isNull(base, column)) {
                    rows.putLong(base + variable.offset(), compacted.append(valueBytes(base, variable)));
                }
            }
        }
        values = compacted;
        deadValueBytes = 0;
    }

    /**
     * A column's field of the row.
     */
    private sealed interface Field permits Fixed, Variable {

        @SuppressWarnings("unchecked")
        static Field of(ColumnCodec<?> codec, int offset) {
            return switch (codec) {
                case FixedWidthCodec<?> fixed -> new Fixed(offset, (FixedWidthCodec<Object>) fixed);
                case VariableWidthCodec<?> variable -> new Variable(offset, (VariableWidthCodec<Object>) variable);
            };
        }

        Class<?> type();

        void write(RowStore store, long base, Object value);

        Object read(RowStore store, long base);
    }

    private record Fixed(int offset, FixedWidthCodec<Object> codec) implements Field {

        @Override
        public Class<?> type() {
            return codec.type();
        }

        @Override
        public void write(RowStore store, long base, Object value) {
            codec.write(store.rows, base + offset, value);
        }

        @Override
        public Object read(RowStore store, long base) {
            return codec.read(store.rows, base + offset);
        }
    }

    private record Variable(int offset, VariableWidthCodec<Object> codec) implements Field {

        @Override
        public Class<?> type() {
            return codec.type();
        }

        @Override
        public void write(RowStore store, long base, Object value) {
            byte[] bytes = codec.encode(value);
            store.rows.putLong(base + offset, store.append(bytes));
            store.rows.putInt(base + offset + 8, bytes.length);
        }

        @Override
        public Object read(RowStore store, long base) {
            return codec.decode(store.valueBytes(base, this));
        }
    }
}
