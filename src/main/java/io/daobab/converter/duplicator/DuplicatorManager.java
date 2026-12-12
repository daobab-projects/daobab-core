package io.daobab.converter.duplicator;

import io.daobab.converter.duplicator.duplication.EntityDuplication;
import io.daobab.converter.duplicator.duplication.FieldDuplication;
import io.daobab.converter.duplicator.type.DateDuplicator;
import io.daobab.converter.duplicator.type.SqlDateDuplicator;
import io.daobab.converter.duplicator.type.SqlTimeDuplicator;
import io.daobab.converter.duplicator.type.SqlTimestampDuplicator;
import io.daobab.model.Entity;
import io.daobab.model.Field;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The duplicators of the field types, and the per-field and per-entity duplications built from them. A single
 * shared instance serves every thread, so its maps are concurrent ones; an entity's duplication is kept per entity
 * class (it used to be kept per entity instance, one more entry - holding the entity - with every duplicated one).
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public class DuplicatorManager {

    private final Map<String, Optional<Duplicator<?>>> cache = new ConcurrentHashMap<>();
    private final Map<Field<?, ?, ?>, Duplicator<?>> fieldDuplicators = new ConcurrentHashMap<>();
    private final Map<Field<?, ?, ?>, FieldDuplication<?>> fieldDuplications = new ConcurrentHashMap<>();
    private final Map<Class<?>, EntityDuplication<?>> entityDuplications = new ConcurrentHashMap<>();
    private final Map<Class<?>, Duplicator<?>> typeDuplicators = new ConcurrentHashMap<>();

    public static final DuplicatorManager INSTANCE = new DuplicatorManager();

    private DuplicatorManager() {

        registerDuplicator(java.sql.Date.class, new SqlDateDuplicator());
        registerDuplicator(Time.class, new SqlTimeDuplicator());
        registerDuplicator(Timestamp.class, new SqlTimestampDuplicator());
        registerDuplicator(java.util.Date.class, new DateDuplicator());

        registerDuplicatorForMany(new ImmutableDuplicator<>(), String.class, LocalDate.class, LocalDateTime.class, Year.class,
                Month.class, DayOfWeek.class, UUID.class, Locale.class, BigDecimal.class, BigInteger.class, Boolean.class,
                boolean.class, Double.class, double.class, Float.class,
                float.class, Integer.class, int.class, Byte.class,
                byte.class, Short.class, short.class, Long.class, long.class);
    }


    @SuppressWarnings({"java:S1452", "java:S3776"})
    public Optional<Duplicator<?>> getConverter(Field<?, ?, ?> field) {
        Duplicator<?> jc = fieldDuplicators.computeIfAbsent(field, f -> {
            if (f.getFieldClass().isEnum()){
                return new ImmutableDuplicator<>();
            }
            return typeDuplicators.get(f.getFieldClass());
        });
        return Optional.ofNullable(jc);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public <E extends Entity> EntityDuplication<E> getEntityDuplication(E entity) {
        return (EntityDuplication<E>) entityDuplications.computeIfAbsent(entity.entityClass(), c -> new EntityDuplication(entity, this));
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public <F> FieldDuplication<F> getFieldDuplication(Field<?, F, ?> entity) {
        return (FieldDuplication<F>) fieldDuplications.computeIfAbsent(entity, f -> new FieldDuplication(f, this));
    }

    public void registerDuplicatorForMany(Duplicator typeConverter, Class... types) {
        Arrays.stream(types).forEach(type -> registerDuplicator(type, typeConverter));
    }

    public <F> DuplicatorManager registerDuplicator(Class<F> type, Duplicator<F> typeConverter) {
        typeDuplicators.put(type, typeConverter);
        cache.clear();
        return this;
    }

    public void clear() {
        fieldDuplicators.clear();
        fieldDuplications.clear();
        entityDuplications.clear();
        typeDuplicators.clear();
        cache.clear();
    }


}
