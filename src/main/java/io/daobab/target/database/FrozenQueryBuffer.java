package io.daobab.target.database;

import io.daobab.target.database.query.frozen.FrozenDataBaseQueryBase;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class FrozenQueryBuffer {

    private final Map<String, FrozenDataBaseQueryBase<?, ?, ?>> cache;

    public FrozenQueryBuffer() {
        // shared by every thread using the target
        cache = new ConcurrentHashMap<>();
    }

    public void putFrozenQuery(String query, FrozenDataBaseQueryBase<?, ?, ?> frozenQuery) {
        cache.put(query, frozenQuery);
    }

    public Map<String, FrozenDataBaseQueryBase<?, ?, ?>> getBuffer() {
        return cache;
    }
}
