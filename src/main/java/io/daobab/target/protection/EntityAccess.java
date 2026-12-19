package io.daobab.target.protection;

import io.daobab.model.Entity;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/**
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 * @deprecated not used by Daobab anymore: access rights are declared through {@link AccessProtector}. Kept so code
 * compiled against an earlier release still links.
 */
@Deprecated(since = "1.8.3", forRemoval = true)
public class EntityAccess {

    private Entity entity;
    private Set<Access> accessRights = new HashSet<>();

    public EntityAccess(Entity entity, Access... accessRights) {
        setEntity(entity);

        this.accessRights.addAll(Arrays.asList(accessRights));
    }

    public Entity getEntity() {
        return entity;
    }

    public void setEntity(Entity entity) {
        this.entity = entity;
    }


    public Set<Access> getAccessRights() {
        return accessRights;
    }

    public void setAccessRights(Set<Access> accessRights) {
        this.accessRights = accessRights;
    }
}
