package io.daobab.target.database.query.frozen;

import io.daobab.model.Column;
import io.daobab.model.Entity;
import io.daobab.target.database.QueryTarget;
import io.daobab.target.database.query.DataBaseQueryField;

public final class NativeDataBaseQueryField<E extends Entity,F> extends FrozenDataBaseQueryField<E,F>{

    private final String nativeQuery;

    public NativeDataBaseQueryField(String nativeQuery, QueryTarget target, Column<E, F, ?> column) {
        super(new DataBaseQueryField<>(target,column));
        this.nativeQuery = nativeQuery;
        setSentQuery(nativeQuery);
    }

    /**
     * The native SQL as given. The frozen query underneath generates the SQL of a plain select of the column(s)
     * or entity, and that is what used to run - the native SQL was only recorded as the sent query.
     */
    @Override
    public String getFrozenQuery() {
        return nativeQuery;
    }

}
