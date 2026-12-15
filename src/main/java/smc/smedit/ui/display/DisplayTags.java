package smc.smedit.ui.display;

import java.util.ArrayList;
import java.util.List;

/**
 * Everything that can be put into a display's text, for the editor's tag list (after the game's
 * {@code DisplayTagReference}). The game fills value tags in live; here they're just inserted.
 */
final class DisplayTags {

    /**
     * @param insert what picking it writes, or null for a note that writes nothing
     * @param caretBack how far back from the end of the inserted text the caret goes
     */
    record Entry(String category, String insert, int caretBack, String label, String description) {
    }

    private DisplayTags() {
    }

    static final String[] COLORS = {"#FFFFFF", "#FF4040", "#FF9020", "#FFE040", "#50E050", "#40D0FF",
        "#4070FF", "#B060FF", "#FF70C0", "#808080"};
    static final String[] COLOR_NAMES = {"White", "Red", "Orange", "Yellow", "Green", "Cyan", "Blue",
        "Purple", "Pink", "Gray"};
    /** Font sizes by {@code f=} index, in pixels. */
    static final int[] SIZES = {16, 18, 20, 24, 30, 40, 70, 100, 300, 450, 600, 900, 1200};
    static final String[] BACKGROUNDS = {"blue", "red", "green", "yellow", "purple", "false"};
    /** Game defaults (server.cfg DISPLAY_MODULE_CHAR_LIMIT / LINE_LIMIT). */
    static final int CHAR_LIMIT = 2000;
    static final int LINE_LIMIT = 20;

    static List<Entry> entries() {
        List<Entry> l = new ArrayList<>();
        style(l, "c=#FF0000", "Text color, from here on. Can change mid line");
        style(l, "f=3", "Text size, 0 (16 pixels) to 12 (1200 pixels), from here on. Can change mid line");
        style(l, "bg=blue", "Background: red, green, yellow, purple, blue or false");
        style(l, "bgs=2:1.5", "Background size in blocks, wide:high, or one number for a square");
        style(l, "h=false", "Hologram effect on or off");
        style(l, "o=0:0.5:0", "Move the sign out, up and sideways, up to 10 blocks");
        style(l, "r=0:0:45", "Turn the sign, in degrees around each axis");
        style(l, "c=#FF0000,f=3,bg=blue", "Several styles at once. A sign can have 128 styled sections");

        value(l, "Ship", "name", "Name of the ship or station");
        value(l, "Ship", "mass", "Mass");
        value(l, "Ship", "blockCount", "Number of blocks");
        value(l, "Ship", "speed", "Current speed");
        value(l, "Ship", "maxSpeed", "Top speed");
        value(l, "Ship", "tmr", "Thrust to mass ratio");
        value(l, "Ship", "structureHp", "Structure HP");
        value(l, "Ship", "structureHpCap", "Full structure HP");
        value(l, "Ship", "structureHpPercent", "Structure HP, in percent");
        value(l, "Ship", "sector", "Sector coordinates");
        value(l, "Ship", "system", "System coordinates");
        value(l, "Ship", "systemName", "Name of the system");
        value(l, "Ship", "faction", "Name of the faction");
        value(l, "Ship", "docked", "Whether it's docked");
        value(l, "Ship", "dockedTo", "What it's docked to");
        value(l, "Ship", "dockedRoot", "The main ship or station it's docked to");
        value(l, "Ship", "cloaked", "Whether it's cloaked");
        value(l, "Ship", "jamming", "Whether it's jamming radar");
        value(l, "Ship", "missileCapacity", "Missiles loaded");
        value(l, "Ship", "missileCapacityMax", "Most missiles it can load");
        value(l, "Ship", "repairCapacity", "Repair paste loaded");
        value(l, "Ship", "repairCapacityMax", "Most repair paste it can load");

        value(l, "Reactor", "activeReactorId", "Active reactor's ID");
        value(l, "Reactor", "activeReactorRecharge", "Power the active reactor makes");
        value(l, "Reactor", "activeReactorConsumption", "Power being used");
        value(l, "Reactor", "activeReactorConsumptionPercent", "Power being used, in percent of what the reactor makes");
        value(l, "Reactor", "activeReactorHp", "Active reactor's HP");
        value(l, "Reactor", "activeReactorMaxHp", "Active reactor's full HP");
        value(l, "Reactor", "activeReactorHpPercent", "Active reactor's HP, in percent");
        value(l, "Reactor", "activeReactorLevel", "Active reactor's level");
        value(l, "Reactor", "activeReactorSize", "Active reactor's size");
        value(l, "Reactor", "reactorLevel0", "Reactor's level. 0 is the first reactor, 1 the second");
        value(l, "Reactor", "reactorHp0", "Reactor's HP. 0 is the first reactor, 1 the second");
        value(l, "Reactor", "reactorPercent0", "Reactor's HP in percent");
        l.add(new Entry("Reactor", "[power:]", 1, "[power:category]", "Power one kind of system uses, such as thrust"));
        l.add(new Entry("Reactor", "[powerPercent:]", 1, "[powerPercent:category]", "The same, in percent of what the reactor makes"));

        value(l, "Shields", "totalShieldHp", "Strength of all shields together");
        value(l, "Shields", "totalShieldMaxHp", "Full strength of all shields together");
        value(l, "Shields", "totalShieldPercent", "Strength of all shields together, in percent");
        value(l, "Shields", "totalShieldRecharge", "Recharge of all shields together");
        value(l, "Shields", "shieldPercent0", "Shield's strength in percent. 0 is the first shield");
        value(l, "Shields", "shieldHp0", "Shield's strength. 0 is the first shield");
        value(l, "Shields", "shieldMaxHp0", "Shield's full strength. 0 is the first shield");

        l.add(new Entry("Logic", "[var:]", 1, "[var:name]", "Shows a variable saved on this ship"));
        l.add(new Entry("Logic", "[set:=]", 2, "[set:name=value]", "Saves a variable (up to 128 per ship). Not shown on the sign"));
        l.add(new Entry("Logic", "[unset:]", 1, "[unset:name]", "Deletes a variable"));
        l.add(new Entry("Logic", "[if:|yes|no]", 8, "[if:condition|yes|no]", "Shows one text or the other, as in [if:floor==3|Top|Not top]"));
        l.add(new Entry("Logic", "[bar:|]", 2, "[bar:value|max|width]", "A bar that fills as value reaches max, as in [bar:shieldPercent0|100|20]"));
        l.add(new Entry("Logic", "[repeat:|]", 2, "[repeat:text|count]", "Text this many times. Up to 256 characters"));
        l.add(new Entry("Logic", "[password]", 0, "[password]", "Hides everything after it"));
        l.add(new Entry("Logic", "[add]", 0, "[add]", "Start of a sign: adds the rest to the sign it's linked to"));
        l.add(new Entry("Logic", "[del]", 0, "[del]", "Start of a sign: removes this many characters from the linked sign"));
        l.add(new Entry("Logic", "[replaceFirst][WITH]", 6, "[replaceFirst]old[WITH]new", "Start of a sign: replaces the first match on the linked sign"));
        l.add(new Entry("Logic", "[replaceAll][WITH]", 6, "[replaceAll]old[WITH]new", "Start of a sign: replaces every match on the linked sign"));
        l.add(new Entry("Logic", "[=]", 0, "[=]x+1", "Start of a sign: does math on the linked sign's number, x"));

        l.add(new Entry("Math", "[=]", 1, "[=math]", "Shows the result, as in [=floor*10]. Variables work by name"));
        l.add(new Entry("Math", null, 0, "+ - * / % ^", "Add, subtract, multiply, divide, remainder, power"));
        l.add(new Entry("Math", null, 0, "< <= > >= == !=", "Compare. Gives 1 if true and 0 if not"));
        for (String f : new String[]{"min(a,b)", "max(a,b)", "round(a)", "floor(a)", "ceil(a)", "abs(a)",
            "if(test,yes,no)", "not(a)", "mod(a,b)", "pow(a,b)", "sqrt(a)", "sin(a)", "cos(a)", "tan(a)"}) {
            l.add(new Entry("Math", f.substring(0, f.indexOf('(') + 1), 0, f, "Math function"));
        }
        return l;
    }

    private static void style(List<Entry> l, String body, String description) {
        String tag = "<style>" + body + "</style>";
        l.add(new Entry("Style", tag, 0, tag, description));
    }

    private static void value(List<Entry> l, String category, String name, String description) {
        String tag = "[" + name + "]";
        l.add(new Entry(category, tag, 0, tag, description));
    }
}
