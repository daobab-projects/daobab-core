package io.daobab.target.protection;

import io.daobab.model.Entity;

/**
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 * @deprecated not used by Daobab anymore: access rights are declared through {@link AccessProtector}. Kept so code
 * compiled against an earlier release still links.
 */
@Deprecated(since = "1.8.3", forRemoval = true)
public class ColumnAccess {

    private Entity entity;
    private Access accessRight;

    public ColumnAccess(Entity entity, Access accessRight) {
        setEntity(entity);
        setAccessRight(accessRight);
    }

    public Entity getEntity() {
        return entity;
    }

    public void setEntity(Entity entity) {
        this.entity = entity;
    }

    public Access getAccessRight() {
        return accessRight;
    }

    public void setAccessRight(Access accessRight) {
        this.accessRight = accessRight;
    }
}
