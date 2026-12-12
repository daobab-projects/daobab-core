package io.daobab.target.buffer.nonheap.access.index;

import io.daobab.model.TableColumn;
import io.daobab.result.predicate.InValues;
import io.daobab.statement.condition.Operator;
import io.daobab.statement.condition.base.OrderComparator;
import io.daobab.target.buffer.nonheap.access.array.BitArrayBaseNotNull;
import io.daobab.target.buffer.nonheap.access.array.BitArrayUnsignedIntegerNotNull;
import io.daobab.target.buffer.nonheap.access.array.BitArrayUnsignedIntegerShortNotNull;
import io.daobab.target.buffer.nonheap.access.field.BitField;
import io.daobab.target.buffer.nonheap.index.BitBufferIndexBase;
import io.daobab.target.buffer.nonheap.index.BitBufferIndexCounterBase;

import java.nio.ByteBuffer;
import java.time.temporal.TemporalAccessor;
import java.util.*;
import java.util.stream.IntStream;

/**
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public abstract class BitIndex<K, B extends BitField<K>, I extends BitIndex<K, B, I>> implements BitBufferIndexBase<K>, BitBufferIndexCounterBase<K> {

    final BitArrayBaseNotNull<Integer, ?> bitIntArray;

    final boolean useMatrix;

    final int positionValues;
    final int positionNullValues;
    final int nullValuesLength;
    final ByteBuffer byteBuffer;
    final BitArrayBaseNotNull<K, B> bitKeyArray;
    final SortedMap<K, Integer> keysQueue;
    protected final TableColumn tableColumn;
    protected final B bitKeyField;
    final KeyLengthPosition<K>[] keysArray;
    private final int keysLength;

    protected BitIndex(I original, final TableColumn tableColumn, final Collection<K> keys, final boolean nullValues) {
        nullValuesLength = nullValues ? original.nullValuesLength : 0;
        keysLength = keys.size();
        this.bitKeyArray = original.bitKeyArray;
        this.bitKeyField = bitKeyArray.getTypeBitField();
        this.tableColumn = tableColumn;
        this.positionValues = original.positionValues;
        bitIntArray = original.bitIntArray;
        keysQueue = new TreeMap<>(bitKeyField.comparator());
        keysArray = new KeyLengthPosition[keys.size()];
        useMatrix = original.useMatrix;

        int i = 0;
        for (K key : keys) {
            KeyLengthPosition<K> klp = new KeyLengthPosition<>(key);
            Integer originalKeyPosition = original.keysQueue.get(key);
            klp.setLength(original.keysArray[originalKeyPosition].getLength());
            klp.setPosition(original.keysArray[originalKeyPosition].getPosition());

            keysQueue.put(key, i);
            keysArray[i] = klp;
            i++;
        }

        this.byteBuffer = original.byteBuffer;

        //null values array
        positionNullValues = original.positionNullValues;

    }

    protected BitIndex(final TableColumn tableColumn, final SortedMap<K, Collection<Integer>> valueIndex, final List<Integer> nullValues, final BitArrayBaseNotNull<K, B> bitKeyArray) {
        nullValuesLength = nullValues.size();
        keysLength = valueIndex.size();
        this.bitKeyArray = bitKeyArray;
        this.bitKeyField = bitKeyArray.getTypeBitField();
        this.tableColumn = tableColumn;

        keysQueue = new TreeMap<>(bitKeyField.comparator());
        Set<K> keys = valueIndex.keySet();
        int totalElements = valueIndex.values().stream().mapToInt(Collection::size).sum();
        keysArray = new KeyLengthPosition[keys.size()];

        if (totalElements < (Short.MAX_VALUE * 2) - 1) {
            bitIntArray = new BitArrayUnsignedIntegerShortNotNull(tableColumn);
            useMatrix = true;
        } else {
            bitIntArray = new BitArrayUnsignedIntegerNotNull(tableColumn);
            useMatrix = false;
        }


        int i = 0;
        for (K key : keys) {
            KeyLengthPosition<K> klp = new KeyLengthPosition<>(key);
            keysQueue.put(key, i);
            keysArray[i] = klp;
            i++;
        }


        int bufferSpace = (
                +bitIntArray.calculateSpace(nullValuesLength) //values -int
                        + bitIntArray.calculateSpace(totalElements + keysLength)); //space for values -int
        this.byteBuffer = ByteBuffer.allocateDirect(bufferSpace);

        int position = 0;


        //null values array
        positionNullValues = position;
        bitIntArray.writeValue(byteBuffer, position, nullValues);
        position += bitIntArray.calculateSpace(nullValuesLength);

        int counter = 0;
        positionValues = position;
        //writting each collection linked to a key
        for (Map.Entry<K, Collection<Integer>> entry : valueIndex.entrySet()) {
            bitIntArray.writeValueWithoutLength(byteBuffer, position, entry.getValue());
            keysArray[counter].setLength(entry.getValue().size());
            keysArray[counter].setPosition(position);
//            System.out.println("counter "+counter+" length "+entry.getValue().size()+" position "+ position);
            position += bitIntArray.calculateSpace(entry.getValue().size()) - bitIntArray.getTypeSize();
            counter++;
        }

    }

    public static Integer[] flatten(Integer[][] a2) {
        Integer[] result = new Integer[totalSize(a2)];
        int index = 0;
        for (Integer[] a1 : a2) {
            for (Integer s : a1) {
                result[index++] = s;
            }
        }
        return result;
    }

    public int countGetNullValues() {
        return nullValuesLength;
    }

    public Set<K> getKeys() {
        return keysQueue.keySet();
    }

    public static int totalSize(Integer[][] a2) {
        int result = 0;
        for (Integer[] a1 : a2) {
            result += a1.length;
        }
        return result;
    }

    public int countGet(K key) {
        Integer keyPositionInQueue = keysQueue.get(key);
        return keyPositionInQueue == null ? 0 : keysArray[keyPositionInQueue].getLength();
    }

    public static Integer[] flattenList(List<Integer[]> a2) {
        Integer[] result = new Integer[totalSizeList(a2)];
        int index = 0;
        for (Integer[] a1 : a2) {
            for (Integer s : a1) {
                result[index++] = s;
            }
        }
        return result;
    }

    public int countGet(KeyLengthPosition<K> klp) {
        return klp.getLength();
    }

    public static int totalSizeList(List<Integer[]> a2) {
        int result = 0;
        for (Integer[] a1 : a2) {
            result += a1.length;
        }
        return result;
    }

    public Integer[] getNullValues() {
        if (nullValuesLength == 0) {
            return new Integer[0];
        }
        return bitIntArray.readValue(byteBuffer, positionNullValues);
    }

    public K firstKey() {
        return getKeyAt(0);
    }

    public K lastKey() {
        return getKeyAt(keysLength - 1);
    }

    public K getKeyAt(int position) {
        return keysArray[position].getKey();
    }

    public boolean isEmpty() {
        return keysLength == 0;
    }
//
//    public I subIndex(K fromKey, boolean fromInclusive, K toKey, boolean toInclusive, boolean includeNulls) {
//        int fromKeyNo = keysQueue.get(fromKey);
//        int toKeyNo = keysQueue.get(toKey);
//        if (!fromInclusive) {
//            fromKeyNo++;
//        }
//        if (toInclusive) {
//            toKeyNo++;
//        }
//
//        fromKeyNo = Math.max(0, fromKeyNo);
//        toKeyNo = Math.min(keysLength - 1, toKeyNo);
//
//        List<K> subKeys = new ArrayList<>();
//        for (int i = fromKeyNo; i < toKeyNo; i++) {
//            subKeys.add(keysArray[i].getKey());
//        }
//
//        return createSubIndex((I) this, tableColumn, subKeys, includeNulls);
//    }

    /**
     * The rows holding the key - none for a key the index does not hold (unboxing its missing position threw a
     * NullPointerException).
     */
    public Integer[] get(K key) {
        Integer keyPositionInQueue = keysQueue.get(key);
        return keyPositionInQueue == null ? new Integer[0] : get(keysArray[keyPositionInQueue]);
    }


    public Integer[] get(KeyLengthPosition<K> klp) {
        Integer[] readTo = new Integer[klp.getLength()];
        bitIntArray.readValueListWithLength(byteBuffer, readTo, klp.getPosition(), klp.getLength());
        return readTo;
    }

    public int countAllValues() {
        int count = 0;

        for (int i = 0; i < keysLength; i++) {
            count += countGet(keysArray[i]);
        }

        return count;
    }

    protected abstract I createInstance(final TableColumn tableColumn, final SortedMap<K, Collection<Integer>> valueIndex, final List<Integer> nullValues);

    protected abstract I createSubIndex(I original, final TableColumn tableColumn, final Collection<K> keys, final boolean nullValues);

    public Integer[] getValuesForKeys(List<K> keys) {
        List<Integer[]> rv = new ArrayList<>();
        for (K key : keys) {
            rv.add(get(key));
        }

//        return keys.stream()
//                .map(this::get)
//                .flatMap(Arrays::stream)
//                .collect(Collectors.toList());

        return flattenList(rv);
    }


    public int countGetValuesForKeys(List<K> keys) {
        return keys.stream()
                .map(this::get)
                .map(a -> a.length)
                .mapToInt(Integer::intValue)
                .sum();
    }





    /**
     * Not supported: a bit index is written once into its own off-heap buffer. It used to do nothing, silently, so the
     * index went on returning the rows it was built with; the non-heap buffers rebuild their indexes after a change.
     */
    @Override
    public void addValue(K value, int pointer) {
        throw new UnsupportedOperationException("A bit index is immutable: the buffer rebuilds it after a change");
    }

    /**
     * Not supported, see {@link #addValue(Object, int)}.
     */
    @Override
    public boolean removeValue(K value, int pointer) {
        throw new UnsupportedOperationException("A bit index is immutable: the buffer rebuilds it after a change");
    }

    public Integer[] allValues() {

        Integer[][] rv = new Integer[keysLength][];
        for (int i = 0; i < keysLength; i++) {
            rv[i] = get(keysArray[i]);
        }
//        List<Integer> rv = new ArrayList<>();
//
//        for (int i = 0; i < keysLength; i++) {
//            rv.addAll(get(keysArray[i]));
//        }

        return flatten(rv);
    }

    /**
     * The operators the index answers by itself; any other one (a LIKE, ...) is left to the row predicates. The
     * index used to answer such an operator with no row, and as its condition was then skipped, the query matched
     * nothing.
     */
    @Override
    public boolean supports(Operator operator) {
        return switch (operator) {
            case EQ, NOT_EQ, IN, NOT_IN, GT, GTEQ, LT, LTEQ, IS_NULL, NOT_NULL -> true;
            default -> false;
        };
    }

    @Override
    public Integer[] filter(Operator operator, K... keys) {
        if (Operator.IN.equals(operator) || Operator.NOT_IN.equals(operator)) {
            return filter(operator, (Object) Arrays.asList(keys));
        }
        return keys.length == 1 ? filter(operator, (Object) keys[0]) : new Integer[0];
    }

    public Integer countFilter(Operator operator, K... keys) {
        if (Operator.IN.equals(operator) || Operator.NOT_IN.equals(operator)) {
            return countFilter(operator, (Object) Arrays.asList(keys));
        }
        return keys.length == 1 ? countFilter(operator, (Object) keys[0]) : 0;
    }

    /**
     * The rows matching the condition, key by key. It follows the row predicates: a text compares as ORDER BY
     * compares it ({@link OrderComparator#compareAscending}), numbers in a list by value
     * ({@link InValues}), and a null value or a null row matches nothing but {@code IS NULL}.
     */
    @Override
    public Integer[] filter(Operator operator, Object value) {
        return switch (operator) {
            case IS_NULL -> getNullValues();
            case NOT_NULL -> allValues();
            default -> valuesAt(keyPositions(operator, value));
        };
    }

    /**
     * The rows not matching the condition, nulls aside - its complementary operator's rows.
     */
    @Override
    public Integer[] filterNegative(Operator operator, Object value) {
        return filter(operator.negated(), value);
    }

    @Override
    public Integer countFilter(Operator operator, Object value) {
        return switch (operator) {
            case IS_NULL -> countGetNullValues();
            case NOT_NULL -> countAllValues();
            default -> {
                int count = 0;
                for (int position : keyPositions(operator, value)) {
                    count += keysArray[position].getLength();
                }
                yield count;
            }
        };
    }

    @Override
    public Integer countFilterNegative(Operator operator, Object value) {
        return countFilter(operator.negated(), value);
    }

    /**
     * The positions in {@link #keysArray} of the keys the condition selects, ascending. A value the index does not
     * hold selects what it should: a NOT EQ every key, a GT the keys above it (both threw a NullPointerException), an
     * IN list the keys on it (the whole list was cast to a key - a ClassCastException), a NOT IN the keys on none of
     * it (it took a key unless it equalled every value on the list).
     */
    private int[] keyPositions(Operator operator, Object value) {
        if (value == null || isEmpty()) {
            return new int[0];
        }
        return switch (operator) {
            case EQ -> equalPositions(value);
            case NOT_EQ -> complement(equalPositions(value));
            case IN -> inPositions(value);
            case NOT_IN -> complement(inPositions(value));
            case GT, GTEQ, LT, LTEQ -> rangePositions(operator, value);
            default -> new int[0];
        };
    }

    private int[] equalPositions(Object value) {
        if (!getKeyAt(0).getClass().isInstance(value)) {
            //another type (a Long for an Integer column): compared by value, as an IN list compares
            return inPositions(value);
        }
        Integer position = keysQueue.get(value);
        return position == null ? new int[0] : new int[]{position};
    }

    private int[] inPositions(Object value) {
        Collection<?> values = value instanceof Collection<?> collection ? collection : List.of(value);
        Class<?> keyClass = getKeyAt(0).getClass();
        if (values.size() < keysLength / 8 && values.stream().allMatch(keyClass::isInstance)) {
            //a short list of the index's own type: each value is looked up
            return values.stream()
                    .map(keysQueue::get)
                    .filter(Objects::nonNull)
                    .mapToInt(Integer::intValue)
                    .distinct()
                    .sorted()
                    .toArray();
        }
        InValues in = new InValues(values);
        return IntStream.range(0, keysLength).filter(position -> in.contains(getKeyAt(position))).toArray();
    }

    private int[] rangePositions(Operator operator, Object value) {
        if (!orderedLikeTheKeys(value)) {
            //a text: the index sorts it case-sensitively, the condition compares it ignoring the case - each key is
            //compared
            return IntStream.range(0, keysLength)
                    .filter(position -> inRange(operator, OrderComparator.compareAscending(getKeyAt(position), value)))
                    .toArray();
        }
        //the keys are sorted as the condition compares: the range is found by a binary search
        return switch (operator) {
            case GT -> IntStream.range(firstKeyAbove(value, false), keysLength).toArray();
            case GTEQ -> IntStream.range(firstKeyAbove(value, true), keysLength).toArray();
            case LT -> IntStream.range(0, firstKeyAbove(value, true)).toArray();
            default -> IntStream.range(0, firstKeyAbove(value, false)).toArray();
        };
    }

    private static boolean inRange(Operator operator, int comparison) {
        return switch (operator) {
            case GT -> comparison > 0;
            case GTEQ -> comparison >= 0;
            case LT -> comparison < 0;
            default -> comparison <= 0;
        };
    }

    /**
     * Whether the keys are sorted in the order a condition compares the value in: numbers, dates and times of the
     * index's own type (texts are not - the index sorts them case-sensitively).
     */
    private boolean orderedLikeTheKeys(Object value) {
        return value.getClass() == getKeyAt(0).getClass() && (value instanceof Number || value instanceof Date
                || value instanceof TemporalAccessor || value instanceof Boolean);
    }

    /**
     * The position of the first key above the value - or equal to it too, when {@code orEqual}; the number of keys
     * when there is none.
     */
    private int firstKeyAbove(Object value, boolean orEqual) {
        int low = 0;
        int high = keysLength;
        while (low < high) {
            int middle = (low + high) >>> 1;
            int comparison = OrderComparator.compareAscending(getKeyAt(middle), value);
            if (comparison > 0 || (orEqual && comparison == 0)) {
                high = middle;
            } else {
                low = middle + 1;
            }
        }
        return low;
    }

    private int[] complement(int[] positions) {
        BitSet excluded = new BitSet(keysLength);
        for (int position : positions) {
            excluded.set(position);
        }
        return IntStream.range(0, keysLength).filter(position -> !excluded.get(position)).toArray();
    }

    private Integer[] valuesAt(int[] positions) {
        int total = 0;
        for (int position : positions) {
            total += keysArray[position].getLength();
        }
        Integer[] rows = new Integer[total];
        int index = 0;
        for (int position : positions) {
            Integer[] keyRows = get(keysArray[position]);
            System.arraycopy(keyRows, 0, rows, index, keyRows.length);
            index += keyRows.length;
        }
        return rows;
    }

}
