package io.daobab.test.dao.table;

import io.daobab.creation.ColumnCreator;
import io.daobab.creation.DaobabCache;
import io.daobab.model.Column;
import io.daobab.model.CompositeColumns;
import io.daobab.model.PrimaryCompositeKey;
import io.daobab.model.Table;
import io.daobab.model.TableColumn;
import io.daobab.model.TableInformation;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * A test entity with a two column primary key and a version column, for exercising optimistic concurrency on a
 * {@link PrimaryCompositeKey}. Its columns are built with {@link ColumnCreator} rather than declared as column
 * interfaces, because nothing else shares them.
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
@TableInformation(name = "VERSIONED_COMPOSITE")
public class VersionedComposite extends Table<VersionedComposite>
        implements PrimaryCompositeKey<VersionedComposite, VersionedComposite> {

    public VersionedComposite() {
        super();
    }

    public VersionedComposite(Map<String, Object> parameters) {
        super(parameters);
    }

    public Column<VersionedComposite, Integer, VersionedComposite> colEventId() {
        return ColumnCreator.<VersionedComposite, Integer, VersionedComposite>createColumn("EventId", "EVENT_ID", this, Integer.class);
    }

    public Column<VersionedComposite, Integer, VersionedComposite> colSeatNo() {
        return ColumnCreator.<VersionedComposite, Integer, VersionedComposite>createColumn("SeatNo", "SEAT_NO", this, Integer.class);
    }

    public Column<VersionedComposite, Long, VersionedComposite> colVersion() {
        return ColumnCreator.<VersionedComposite, Long, VersionedComposite>createColumn("Version", "VERSION", this, Long.class);
    }

    public VersionedComposite setEventId(Integer val) {
        return storeParam("EventId", val);
    }

    public VersionedComposite setSeatNo(Integer val) {
        return storeParam("SeatNo", val);
    }

    public VersionedComposite setVersion(Long val) {
        return storeParam("Version", val);
    }

    public Long getVersion() {
        return readParam("Version");
    }

    @Override
    public List<TableColumn> columns() {
        return DaobabCache.getTableColumns(this, () -> Arrays.asList(
                new TableColumn(colEventId()),
                new TableColumn(colSeatNo()),
                new TableColumn(colVersion())));
    }

    @Override
    public CompositeColumns<VersionedComposite> colCompositeId() {
        return new CompositeColumns<>(new TableColumn(colEventId()), new TableColumn(colSeatNo()));
    }
}
