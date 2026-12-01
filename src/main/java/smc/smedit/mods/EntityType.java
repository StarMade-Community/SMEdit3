package smc.smedit.mods;

/** The kind of entity a plugin works on; {@link #ALL} matches every kind. */
public enum EntityType {
    ALL("All"),
    SHIP("Ship"),
    STATION("Station"),
    SHOP("Shop"),
    PLANET("Planet"),
    FLOATINGROCK("Floating Rock");

    private final String label;

    EntityType(String label) {
        this.label = label;
    }

    /** Whether a plugin classified for {@code this} applies to an entity of {@code type}. */
    public boolean matches(EntityType type) {
        return this == ALL || type == ALL || this == type;
    }

    @Override
    public String toString() {
        return label;
    }
}
