package io.daobab.target.database.converter;

import io.daobab.error.DaobabException;
import io.daobab.model.Column;
import io.daobab.model.Entity;
import io.daobab.model.PrimaryKey;
import io.daobab.statement.function.type.ColumnFunction;
import io.daobab.target.database.DataBaseTarget;
import io.daobab.target.database.converter.enums.IntBasedEnum;
import io.daobab.target.database.converter.enums.LongBasedEnum;
import io.daobab.target.database.converter.enums.StringBasedEnum;
import io.daobab.target.database.converter.standard.*;
import io.daobab.target.database.converter.type.DatabaseTypeConverter;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URI;
import java.net.URL;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public class DatabaseConverterManager {

    private final DataBaseTarget target;
    // One manager is shared by every thread using the target, and getConverter() fills the cache
    // lazily. With plain HashMaps two threads hitting a not-yet-cached column at the same time met
    // inside computeIfAbsent and one of them got ConcurrentModificationException.
    private final Map<String, Optional<DatabaseTypeConverter<?, ?>>> cache = new ConcurrentHashMap<>();
    private final Map<String, DatabaseTypeConverter<?, ?>> columnConverters = new ConcurrentHashMap<>();
    private final Map<Class<?>, DatabaseTypeConverter<?, ?>> typeConverters = new ConcurrentHashMap<>();

    @SuppressWarnings({"rawtypes", "unchecked"})
    public DatabaseConverterManager(DataBaseTarget target) {
        this.target = target;
        registerTypeConverter(BigDecimal.class, new StandardTypeConverterBigDecimal());
        registerTypeConverter(BigInteger.class, new StandardTypeConverterBigInteger());
        registerTypeConverter(Boolean.class, new StandardTypeConverterBoolean());
        registerTypeConverter(boolean.class, new StandardTypeConverterBoolean());
        registerTypeConverter(byte[].class, new StandardTypeConverterBytes());
        registerTypeConverter(Double.class, new StandardTypeConverterDouble());
        registerTypeConverter(double.class, new StandardTypeConverterDouble());
        registerTypeConverter(Float.class, new StandardTypeConverterFloat());
        registerTypeConverter(float.class, new StandardTypeConverterFloat());
        registerTypeConverter(Integer.class, new StandardTypeConverterInteger());
        registerTypeConverter(int.class, new StandardTypeConverterInteger());
        registerTypeConverter(Byte.class, new StandardTypeConverterByte());
        registerTypeConverter(byte.class, new StandardTypeConverterByte());
        registerTypeConverter(Short.class, new StandardTypeConverterShort());
        registerTypeConverter(short.class, new StandardTypeConverterShort());
        registerTypeConverter(Long.class, new StandardTypeConverterLong());
        registerTypeConverter(long.class, new StandardTypeConverterLong());
        registerTypeConverter(java.sql.Date.class, new StandardTypeConverterSqlDate(target));
        registerTypeConverter(String.class, new StandardTypeConverterString());
        registerTypeConverter(Time.class, new StandardTypeConverterTime(target));
        registerTypeConverter(Timestamp.class, new StandardTypeConverterTimestamp(target));
        registerTypeConverter(java.util.Date.class, new StandardTypeConverterUtilDate(target));
        registerTypeConverter(LocalDate.class, new StandardTypeConverterLocalDate(target));
        registerTypeConverter(LocalDateTime.class, new StandardTypeConverterLocalDateTime(target));
        registerTypeConverter(ZonedDateTime.class, new StandardTypeConverterZonedDateTime(target));
        registerTypeConverter(Instant.class, new StandardTypeConverterInstant(target));
        registerTypeConverter(LocalTime.class, new StandardTypeConverterLocalTime(target));
        registerTypeConverter(URL.class, new StandardTypeConverterURL());
        registerTypeConverter(UUID.class, new StandardTypeConverterUUID(target));
        registerTypeConverter(URI.class, new StandardTypeConverterURI());
        registerTypeConverter(Locale.class, new StandardTypeConverterLocale());
        registerTypeConverter(Character.class, new StandardTypeConverterCharacter());
        registerTypeConverter(char.class, new StandardTypeConverterCharacter());
        registerTypeConverter(Duration.class, new StandardTypeConverterDuration());
        registerTypeConverter(Period.class, new StandardTypeConverterPeriod());
        registerTypeConverter(YearMonth.class, new StandardTypeConverterYearMonth());
        registerTypeConverter(MonthDay.class, new StandardTypeConverterMonthDay());
        registerTypeConverter(OffsetDateTime.class, new StandardTypeConverterOffsetDateTime());
        registerTypeConverter(OffsetTime.class, new StandardTypeConverterOffsetTime());
        registerTypeConverter(Year.class, new StandardTypeConverterYear());
        registerTypeConverter(Month.class, new StandardTypeConverterMonth());
        registerTypeConverter(DayOfWeek.class, new StandardTypeConverterDayOfWeek());

        for (Entity entity : target.getTables()) {
            if (entity instanceof PrimaryKey) {
                Class pkFieldType = ((PrimaryKey) entity).colID().getFieldClass();
                registerTypeConverter(entity.getClass(), new StandardTypeConverterPrimaryKeyEntity(target, typeConverters.get(pkFieldType), entity));
            }
        }
    }

    private DataBaseTarget getTarget() {
        return target;
    }

    @SuppressWarnings({"java:S1452", "java:S3776", "unchecked", "rawtypes"})
    public Optional<DatabaseTypeConverter<?, ?>> getConverter(Column<?, ?, ?> column) {
        String columnKey = columnKey(column);
        boolean function = column instanceof ColumnFunction;
        // a function aliased like a column of its entity (avg(tabFilm.colLength()).as("Length")) has the column's
        // key, but its own result type (BigDecimal). Keyed by the name alone, whichever came first got cached for
        // both, and every Film read after such a select got its Integer LENGTH as a BigDecimal.
        // So a function has its own entries, and the field class is part of the key (cast() changes it).
        Class<?> fieldClass = column.getFieldClass();
        String cacheKey = columnKey + '#' + (fieldClass == null ? "" : fieldClass.getName()) + (function ? "#function" : "");
        return cache.computeIfAbsent(cacheKey, k -> {

            // a converter set for a column (setColumnConverter) is not one for a function over it
            DatabaseTypeConverter<?, ?> rv = function ? null : columnConverters.get(columnKey);
            // a converter set at runtime (setColumnConverter) overrides the one the column declares
            // (@DaobabColumn(typeConverterClass)) - also after the cache got cleared by registerTypeConverter()
            if (rv == null && column.getColumnTypeConverter() != null) {
                return Optional.of(instantiateColumnConverter(column));
            }
            if (rv == null) {
                if (column.getColumnName() == null) {
                    if (List.class.isAssignableFrom(column.getFieldClass())) {
                        //TODO: list?
                        rv = new StandardTypeConverterVoid(getTarget());
                    } else {
                        rv = new StandardTypeConverterVoid(getTarget());
                    }

                } else {
                    rv = typeConverters.get(column.getFieldClass());
                }
            }
            if (rv == null && List.class.isAssignableFrom(column.getFieldClass())) {
                DatabaseTypeConverter<?, ?> entityConvert = typeConverters.get(column.getInstance().getClass());
                if (entityConvert instanceof StandardTypeConverterPrimaryKeyEntity<?, ?> standardTypeConverterPrimaryKeyEntity) {
                    rv = standardTypeConverterPrimaryKeyEntity.toMany();
                }
            }
            if (rv == null && column.getFieldClass().isEnum()) {
                Class enumClass = column.getFieldClass();
                if (IntBasedEnum.class.isAssignableFrom(enumClass)) {
                    rv = new StandardTypeConverterEnumIntBased<>(enumClass);
                } else if (LongBasedEnum.class.isAssignableFrom(enumClass)) {
                    rv = new StandardTypeConverterEnumLongBased<>(enumClass);
                } else if (StringBasedEnum.class.isAssignableFrom(enumClass)) {
                    rv = new StandardTypeConverterEnumStringBased<>(enumClass);
                } else {
                    rv = new StandardTypeConverterEnum(enumClass);
                }
            }

            return Optional.ofNullable(rv);
        });
    }


    public <F> DatabaseConverterManager setColumnConverter(Column<?, F, ?> column, DatabaseTypeConverter<F, ?> typeConverter) {
        String key = columnKey(column);
        // ConcurrentHashMap does not accept null values - a null converter means "no column override",
        // so the column falls back to the automatically resolved converter on its next lookup.
        if (typeConverter == null) {
            columnConverters.remove(key);
        } else {
            columnConverters.put(key, typeConverter);
        }
        // the cache keys carry the field class as well: drop every entry of the column, resolved anew on next use
        cache.keySet().removeIf(cacheKey -> cacheKey.startsWith(key + '#'));
        return this;
    }

    private String columnKey(Column<?, ?, ?> column) {
        return target.getEntityName(column.entityClass()) + column.getFieldName();
    }

    private static DatabaseTypeConverter<?, ?> instantiateColumnConverter(Column<?, ?, ?> column) {
        Class<?> converterClass = column.getColumnTypeConverter();
        try {
            return (DatabaseTypeConverter<?, ?>) converterClass.getDeclaredConstructor().newInstance();
        } catch (ReflectiveOperationException e) {
            throw new DaobabException("Cannot instantiate the type converter " + converterClass.getName()
                    + " of column " + column.getFieldName() + " - it needs an accessible no-argument constructor", e);
        }
    }

    public <F> DatabaseConverterManager registerTypeConverter(Class<?> type, DatabaseTypeConverter<F, ?> typeConverter) {
        if (typeConverter == null) {
            typeConverters.remove(type);
        } else {
            typeConverters.put(type, typeConverter);
        }
        cache.clear();
        return this;
    }

    public void clear() {
        columnConverters.clear();
        typeConverters.clear();
        cache.clear();
    }
}
