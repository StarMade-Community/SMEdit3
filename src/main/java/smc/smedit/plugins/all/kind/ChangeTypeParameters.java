package smc.smedit.plugins.all.kind;

import smc.smedit.mods.EntityType;
import smc.smedit.ui.act.plugin.Description;

@Description(displayName = "Change Entity Type", shortDescription = "Turn this entity into a ship, station, shop, asteroid or planet")
public class ChangeTypeParameters {

    @Description(displayName = "Type", shortDescription = "Ships get a core at 16,16,16; every other type has none")
    private EntityType mType = EntityType.SHIP;

    public EntityType getType() {
        return mType;
    }

    public void setType(EntityType type) {
        mType = type;
    }
}
