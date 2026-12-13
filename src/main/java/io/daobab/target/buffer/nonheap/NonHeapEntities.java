package io.daobab.target.buffer.nonheap;

import io.daobab.creation.EntityCreator;
import io.daobab.error.DaobabException;
import io.daobab.model.Entity;
import io.daobab.model.RelatedTo;
import io.daobab.model.TableColumn;
import io.daobab.result.EntitiesProvider;
import io.daobab.target.buffer.nonheap.codec.CodecRegistry;
import io.daobab.target.buffer.query.BufferQueryEntity;
import io.daobab.target.buffer.single.Entities;
import io.daobab.target.buffer.single.EntityList;
import io.daobab.target.buffer.single.PlateBuffer;
import io.daobab.target.buffer.single.Plates;
import io.daobab.target.buffer.transaction.OpenedTransactionBufferTarget;
import io.daobab.target.protection.OperationType;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Entities of one class kept off the Java heap (see {@link NonHeapBuffer}). Every column type needs a codec of the
 * {@link CodecRegistry} - the built-in types and enums have one.
 *
 * <pre>
 * NonHeapEntities&lt;Film&gt; films = new NonHeapEntities&lt;&gt;(db.select(tabFilm).findMany());
 * films.select(tabFilm).where(and().greater(tabFilm.colLength(), 120)).findMany();
 * </pre>
 *
 * @param <E> the entity type
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public class NonHeapEntities<E extends Entity> extends NonHeapBuffer<E> implements EntitiesProvider<E> {

    private static final int DEFAULT_CAPACITY = 16;

    protected final Class<E> entityClass;
    private final String[] fieldNames;

    /**
     * A buffer of the entities. An empty list has to be an {@link Entities} (which knows its class).
     */
    public NonHeapEntities(List<E> entities) {
        this(entities, new CodecRegistry());
    }

    /**
     * A buffer of the entities, with the codecs of the registry. An empty list has to be an {@link Entities}.
     */
    public NonHeapEntities(List<E> entities, CodecRegistry codecs) {
        this(shapeOf(entities), Math.max(DEFAULT_CAPACITY, entities.size()), codecs);
        addAll(entities);
    }

    /**
     * An empty buffer of the entity's class (the entity is not added).
     */
    public NonHeapEntities(E entity) {
        this(entity, new CodecRegistry());
    }

    /**
     * An empty buffer of the entity's class (the entity is not added), with the codecs of the registry.
     */
    public NonHeapEntities(E entity, CodecRegistry codecs) {
        this(entity, DEFAULT_CAPACITY, codecs);
    }

    /**
     * An empty buffer of the entity's class (the entity is not added), sized for {@code capacity} rows at first.
     */
    @SuppressWarnings("unchecked")
    public NonHeapEntities(E entity, int capacity, CodecRegistry codecs) {
        super(entity.columns(), codecs, capacity);
        this.entityClass = (Class<E>) entity.entityClass();
        this.fieldNames = columns.stream().map(column -> column.getColumn().getFieldName()).toArray(String[]::new);
    }

    /**
     * An empty buffer of the class.
     */
    public NonHeapEntities(Class<E> entityClass) {
        this(EntityCreator.createEntity(entityClass));
    }

    @SuppressWarnings("unchecked")
    private static <E extends Entity> E shapeOf(List<E> entities) {
        if (entities == null) {
            throw new DaobabException("No entities given: use new NonHeapEntities<>(entityClass) for an empty buffer");
        }
        if (!entities.isEmpty()) {
            return entities.getFirst();
        }
        if (entities instanceof Entities<?> typed && typed.getEntityClass() != null) {
            return (E) EntityCreator.createEntity(typed.getEntityClass());
        }
        //it threw a NullPointerException
        throw new DaobabException("An empty list does not tell the class of its entities: use new NonHeapEntities<>(entityClass)");
    }

    @Override
    public boolean addAll(Collection<? extends E> entities) {
        for (E entity : entities) {
            if (!entityClass.isInstance(entity)) {
                throw new DaobabException("A buffer of %s cannot hold %s", entityClass.getName(), entity == null ? null : entity.getClass().getName());
            }
        }
        return super.addAll(entities);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    @Override
    protected Object[] valuesOf(E entity) {
        Object[] values = new Object[columns.size()];
        for (int i = 0; i < values.length; i++) {
            values[i] = columns.get(i).getColumn().getValue((RelatedTo) entity);
        }
        return values;
    }

    /**
     * The entity itself (one of another class is refused by {@link #addAll}).
     */
    @SuppressWarnings("unchecked")
    @Override
    protected E rowToInsert(Entity entity) {
        return (E) entity;
    }

    @Override
    protected E rowOf(Object[] values) {
        Map<String, Object> parameters = new HashMap<>((int) (values.length / 0.75f) + 1);
        for (int i = 0; i < values.length; i++) {
            parameters.put(fieldNames[i], values[i]);
        }
        return EntityCreator.createEntityFromOwnedMap(entityClass, parameters);
    }

    @Override
    protected Plates platesOf(List<E> rows) {
        return new PlateBuffer(new EntityList<>(rows, entityClass));
    }

    @SuppressWarnings("unchecked")
    @Override
    public <E1 extends Entity> E1 readEntity(BufferQueryEntity<E1> query) {
        getAccessProtector().validateEntityAllowedFor(query.getEntityName(), OperationType.READ);
        getAccessProtector().removeViolatedInfoColumns3(query.getFields(), OperationType.READ);
        //one row is needed: the scan stops at it, or only the first row of the order is kept
        List<E> rows = reading(() -> rowsAt(select(query, 1)));
        return rows.isEmpty() ? null : (E1) rows.getFirst();
    }

    @SuppressWarnings("unchecked")
    @Override
    public <E1 extends Entity> Entities<E1> readEntityList(BufferQueryEntity<E1> query) {
        getAccessProtector().validateEntityAllowedFor(query.getEntityName(), OperationType.READ);
        getAccessProtector().removeViolatedInfoColumns3(query.getFields(), OperationType.READ);
        List<E> rows = reading(() -> rowsAt(select(query, 0)));
        return new EntityList<>((List<E1>) rows, query.getEntityClass());
    }

    @Override
    public OpenedTransactionBufferTarget beginTransaction() {
        return null;
    }

    @Override
    public Class<E> getEntityClass() {
        return entityClass;
    }

    @Override
    public Entities<E> findMany() {
        return findAll(EntityCreator.createEntity(entityClass));
    }

    @Override
    public Optional<E> findFirst() {
        return Optional.ofNullable(findOne());
    }

    @Override
    public NonHeapEntities<E> toNonHeap() {
        return this;
    }

    /**
     * The columns of the buffered entities.
     */
    public List<TableColumn> getColumns() {
        return columns;
    }
}
