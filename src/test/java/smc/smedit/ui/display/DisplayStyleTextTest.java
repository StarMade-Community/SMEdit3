package smc.smedit.ui.display;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static smc.smedit.ui.display.DisplayStyleText.setForSelection;
import static smc.smedit.ui.display.DisplayStyleText.setForSign;
import static smc.smedit.ui.display.DisplayStyleText.valueAt;

import org.junit.jupiter.api.Test;

import smc.smedit.ui.display.DisplayStyleText.Edit;

/** The game's own DisplayStyleText self-checks, so text written here matches its sign editor. */
class DisplayStyleTextTest {

    private static final String W = "#FFFFFF";

    @Test
    void signAttributes() {
        assertEquals("<style>bg=red</style>A", setForSign("A", "bg", "red"));
        assertEquals("<style>bg=blue</style>A", setForSign("<style>background=red</style>A", "bg", "blue"));
        assertEquals("<style>c=#f00,bg=red</style>A", setForSign("<style>c=#f00</style>A", "bg", "red"));
        assertEquals("<style>h=true</style>A<style>bg=blue</style>B",
                setForSign("<style>h=true</style>A<style>bg=red</style>B", "bg", "blue"));
    }

    @Test
    void caretStylesWhatFollows() {
        assertEquals("A<style>c=#f00</style>BC", setForSelection("ABC", 1, 1, "c", "#f00", W).text());
        assertEquals("<style>c=#f00</style>", setForSelection("", 0, 0, "c", "#f00", W).text());
        assertEquals("<style>f=2,c=#f00</style>A", setForSelection("<style>f=2</style>A", 18, 18, "c", "#f00", W).text());
    }

    @Test
    void selectionStylesItself() {
        Edit e = setForSelection("Shield: 50%", 8, 11, "c", "#f00", W);
        assertEquals("Shield: <style>c=#f00</style>50%", e.text());
        assertEquals("50%", e.text().substring(e.from(), e.to()));
        e = setForSelection("ABC", 1, 2, "c", "#f00", W);
        assertEquals("A<style>c=#f00</style>B<style>c=#FFFFFF</style>C", e.text());
        assertEquals("B", e.text().substring(e.from(), e.to()));
        e = setForSelection(e.text(), e.from(), e.to(), "c", "#0f0", W);
        assertEquals("A<style>c=#0f0</style>B<style>c=#FFFFFF</style>C", e.text());
        e = setForSelection(e.text(), e.from(), e.to(), "f", "3", "-1");
        assertEquals("A<style>c=#0f0,f=3</style>B<style>c=#FFFFFF,f=-1</style>C", e.text());
        e = setForSelection("<style>c=#00f</style>ABC", 22, 23, "c", "#f00", W);
        assertEquals("<style>c=#00f</style>A<style>c=#f00</style>B<style>c=#00f</style>C", e.text());
        assertEquals("A<style>c=#f00</style>BC", setForSelection("ABC", 1, 3, "c", "#f00", W).text());
        assertEquals("<style>c=#f00</style>AB", setForSelection("<style>c=#f00</style>AB", 21, 22, "c", "#f00", W).text());
        assertEquals("<style>c=#f00</style>AB", setForSelection("A<style>c=#00f</style>B", 0, 23, "c", "#f00", W).text());
        assertEquals("<style>c=#f00</style>A<style>f=2,c=#FFFFFF</style>B",
                setForSelection("A<style>f=2</style>B", 0, 5, "c", "#f00", W).text());
    }

    @Test
    void wholeLines() {
        Edit e = setForSelection("A\nB\nC", 2, 4, "c", "#f00", W);
        assertEquals("A\n<style>c=#f00</style>B<style>c=#FFFFFF</style>\nC", e.text());
        assertEquals("B", e.text().substring(e.from(), e.to()));
        assertEquals("<style>c=#f00</style>A\nB", setForSelection("A\nB", 0, 3, "c", "#f00", W).text());
        assertEquals("#f00", valueAt(setForSelection("A\nBCD", 4, 4, "c", "#f00", W).text(), "c", 100));
    }
}
