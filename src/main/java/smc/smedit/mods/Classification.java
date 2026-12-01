package smc.smedit.mods;

import java.util.Arrays;
import java.util.List;

/** One (entity type, subtype) pair a plugin declares in {@link IStarMadePlugin#getClassifications()}. */
public record Classification(EntityType type, Subtype subtype) {

    /** {@code subtype} for each of {@code types}. */
    public static List<Classification> of(Subtype subtype, EntityType... types) {
        return Arrays.stream(types).map(t -> new Classification(t, subtype)).toList();
    }

    /** {@code subtype} for every concrete entity type. */
    public static List<Classification> everywhere(Subtype subtype) {
        return of(subtype, EntityType.SHIP, EntityType.STATION, EntityType.SHOP,
                EntityType.FLOATINGROCK, EntityType.PLANET);
    }

    /** Whether any of {@code classifications} has {@code subtype}. */
    public static boolean has(List<Classification> classifications, Subtype subtype) {
        return classifications != null && classifications.stream().anyMatch(c -> c.subtype() == subtype);
    }
}
