package io.daobab.target.database.query.frozen;

import io.daobab.model.Entity;
import io.daobab.target.database.QueryTarget;
import io.daobab.target.database.query.DataBaseQueryEntity;

public final class NativeDataBaseQueryEntity<E extends Entity> extends FrozenDataBaseQueryEntity<E>{

    private final String nativeQuery;

    public NativeDataBaseQueryEntity(String nativeQuery, QueryTarget target,E entity) {
        super(new DataBaseQueryEntity<>(target,entity));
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
