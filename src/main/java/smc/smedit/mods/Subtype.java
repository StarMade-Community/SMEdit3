package smc.smedit.mods;

/** What a plugin does, which decides where it shows up (menus, shelf, scripting). */
public enum Subtype {
    PAINT,
    MODIFY,
    GENERATE,
    EDIT,
    /** Import/export: a returned grid is a new object, not an edit. */
    FILE,
    VIEW
}
