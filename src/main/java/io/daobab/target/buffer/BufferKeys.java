package io.daobab.target.buffer;

import io.daobab.error.DaobabException;
import io.daobab.model.Entity;
import io.daobab.model.IdGeneratorType;
import io.daobab.model.PrimaryKey;
import io.daobab.model.RelatedTo;
import io.daobab.target.buffer.query.BufferQueryInsert;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.function.Supplier;

/**
 * The keys an in-memory buffer gives the entities inserted into it. A buffer has no sequence and no auto increment: an
 * entity whose primary key comes of one of them, and has no value, gets the greatest key of the buffer plus one - the
 * next key a database would give. One instance serves one insert, of one or more entities: it counts on from the key
 * it gave last.
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public final class BufferKeys {

    private Object last;

    /**
     * The entity of the insert, with the next key when the buffer has to give one.
     *
     * @param greatestKey the greatest key of the buffer ({@code null} when it has none), asked once
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    public <E extends Entity> E keyed(BufferQueryInsert<E> query, Supplier<Object> greatestKey) {
        E entity = query.getEntity();
        if (entity == null) {
            throw new DaobabException("An insert into a buffer needs an entity");
        }
        IdGeneratorType generator = query.getDictIdGenerator();
        if (!(entity instanceof PrimaryKey pk) || pk.getId() != null
                || !(IdGeneratorType.SEQUENCE.equals(generator) || IdGeneratorType.AUTO_INCREMENT.equals(generator))) {
            return entity;
        }
        if (last == null) {
            Object greatest = greatestKey.get();
            last = greatest == null ? zeroOf(pk.colID().getFieldClass(), pk) : greatest;
        }
        last = plusOne(last, pk);
        return (E) pk.colID().setValue((RelatedTo) entity, last);
    }

    /**
     * The greater of the two keys, {@code null} counting as none.
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    public static Object greater(Object greatest, Object key) {
        if (key == null) return greatest;
        return greatest == null || ((Comparable) key).compareTo(greatest) > 0 ? key : greatest;
    }

    private static Object zeroOf(Class<?> type, PrimaryKey<?, ?, ?> pk) {
        if (Integer.class.equals(type)) return 0;
        if (Long.class.equals(type)) return 0L;
        if (BigDecimal.class.equals(type)) return BigDecimal.ZERO;
        if (BigInteger.class.equals(type)) return BigInteger.ZERO;
        throw new DaobabException("A buffer cannot give the next key of %s: its type %s is not a number, set the key",
                pk.colID().getColumnName(), type.getName());
    }

    private static Object plusOne(Object key, PrimaryKey<?, ?, ?> pk) {
        return switch (key) {
            case Integer i -> i + 1;
            case Long l -> l + 1;
            case BigDecimal d -> d.add(BigDecimal.ONE);
            case BigInteger b -> b.add(BigInteger.ONE);
            default -> zeroOf(key.getClass(), pk);
        };
    }
}
