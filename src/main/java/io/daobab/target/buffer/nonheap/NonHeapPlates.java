package io.daobab.target.buffer.nonheap;

import io.daobab.creation.PlateCreator;
import io.daobab.error.DaobabException;
import io.daobab.model.Entity;
import io.daobab.model.Plate;
import io.daobab.model.TableColumn;
import io.daobab.target.buffer.nonheap.codec.CodecRegistry;
import io.daobab.target.buffer.query.BufferQueryEntity;
import io.daobab.target.buffer.single.Entities;
import io.daobab.target.buffer.single.EntityList;
import io.daobab.target.buffer.single.PlateBuffer;
import io.daobab.target.buffer.single.Plates;
import io.daobab.target.buffer.transaction.OpenedTransactionBufferTarget;
import io.daobab.target.protection.OperationType;

import java.util.ArrayList;
import java.util.List;

/**
 * Plates - rows of columns, possibly of several entities - kept off the Java heap (see {@link NonHeapBuffer}). The
 * columns are those of the first plate.
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public class NonHeapPlates extends NonHeapBuffer<Plate> {

    private static final int DEFAULT_CAPACITY = 16;

    public NonHeapPlates(List<Plate> plates) {
        this(plates, new CodecRegistry());
    }

    public NonHeapPlates(List<Plate> plates, CodecRegistry codecs) {
        this(shapeOf(plates), Math.max(DEFAULT_CAPACITY, plates.size()), codecs);
        addAll(plates);
    }

    /**
     * An empty buffer of plates of the plate's columns (the plate is not added).
     */
    public NonHeapPlates(Plate plate) {
        this(plate, new CodecRegistry());
    }

    /**
     * An empty buffer of plates of the plate's columns (the plate is not added), with the codecs of the registry.
     */
    public NonHeapPlates(Plate plate, CodecRegistry codecs) {
        this(plate, DEFAULT_CAPACITY, codecs);
    }

    /**
     * An empty buffer of plates of the plate's columns (the plate is not added), sized for {@code capacity} rows.
     */
    public NonHeapPlates(Plate plate, int capacity, CodecRegistry codecs) {
        super(plate.columns(), codecs, capacity);
    }

    private static Plate shapeOf(List<Plate> plates) {
        if (plates == null || plates.isEmpty()) {
            //it threw a NullPointerException
            throw new DaobabException("An empty list does not tell the columns of its plates: use new NonHeapPlates(plate)");
        }
        return plates.getFirst();
    }

    /**
     * A plate of the entity's values of the buffer's columns: an entity of none of them is refused.
     */
    @Override
    protected Plate rowToInsert(Entity entity) {
        Plate plate = new Plate(entity);
        boolean related = columns.stream().anyMatch(c -> plate.fields().stream()
                .anyMatch(f -> c.getColumn().equalsFieldAndEntity(f)));
        if (!related) {
            throw new DaobabException("A buffer of the columns %s cannot hold %s", columns.stream()
                    .map(c -> c.getColumn().getColumnName()).toList(), entity.getClass().getName());
        }
        return plate;
    }

    @Override
    protected Object[] valuesOf(Plate plate) {
        Object[] values = new Object[columns.size()];
        for (int i = 0; i < values.length; i++) {
            values[i] = plate.getValue(columns.get(i).getColumn());
        }
        return values;
    }

    @Override
    protected Plate rowOf(Object[] values) {
        Plate plate = PlateCreator.ofTableColumnList(columns);
        for (int i = 0; i < values.length; i++) {
            plate.setValue(columns.get(i), values[i]);
        }
        return plate;
    }

    @Override
    protected Plates platesOf(List<Plate> rows) {
        return new PlateBuffer(rows);
    }

    @SuppressWarnings("unchecked")
    @Override
    public <E extends Entity> E readEntity(BufferQueryEntity<E> query) {
        Entities<E> entities = readEntities(query, 1);
        return entities.isEmpty() ? null : entities.getFirst();
    }

    @Override
    public <E extends Entity> Entities<E> readEntityList(BufferQueryEntity<E> query) {
        return readEntities(query, 0);
    }

    private <E extends Entity> Entities<E> readEntities(BufferQueryEntity<E> query, int maxRows) {
        getAccessProtector().validateEntityAllowedFor(query.getEntityName(), OperationType.READ);
        getAccessProtector().removeViolatedInfoColumns3(query.getFields(), OperationType.READ);
        List<Plate> plates = reading(() -> rowsAt(select(query, maxRows)));
        //the entities of the plates' cells (a plate used to be returned cast to the entity)
        List<E> entities = new ArrayList<>(plates.size());
        for (Plate plate : plates) {
            entities.add(plate.toEntity(query.getEntityClass(), query.getFields()));
        }
        return new EntityList<>(entities, query.getEntityClass());
    }

    @Override
    public OpenedTransactionBufferTarget beginTransaction() {
        return null;
    }

    /**
     * The columns of the buffered plates.
     */
    public List<TableColumn> getColumns() {
        return columns;
    }
}
