package smc.smedit.data;

import java.util.ArrayList;
import java.util.List;

/**
 * Orders edits across SMEdit's separate undo histories (the active grid's {@link UndoBuffer} and the
 * scene's dock edits), so Undo always takes back whichever edit came last. A new edit in any history
 * forks the timeline, dropping every history's redo.
 */
public final class EditHistory {

    private static long sSeq;
    private static final List<Runnable> sRedoClearers = new ArrayList<>();

    private EditHistory() {
    }

    /** The next edit's place in the timeline. */
    public static synchronized long next() {
        return ++sSeq;
    }

    /** The latest edit's place in the timeline (0 before any). */
    public static synchronized long last() {
        return sSeq;
    }

    /** Registers how a history drops its redo stack when the timeline forks. */
    public static synchronized void onFork(Runnable clearRedo) {
        sRedoClearers.add(clearRedo);
    }

    /** A new edit is being recorded: no history can redo past it. */
    public static synchronized void forked() {
        for (Runnable r : sRedoClearers) {
            r.run();
        }
    }
}
