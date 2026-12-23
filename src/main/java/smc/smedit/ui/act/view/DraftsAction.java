package smc.smedit.ui.act.view;

import java.awt.event.ActionEvent;

import smc.smedit.logic.StarMadeLogic;
import smc.smedit.ui.RenderFrame;
import smc.smedit.ui.RenderPanel;
import smc.smedit.ui.act.GenericAction;

/** Shows or hides the drafts (the game's shape guides) saved with the entities. */
@SuppressWarnings("serial")
public class DraftsAction extends GenericAction {

    private static final String PROP_VIEWPORT_DRAFTS = "viewport.drafts";

    private final RenderFrame mFrame;

    public DraftsAction(RenderFrame frame) {
        mFrame = frame;
        setName("Drafts");
        setToolTipText("Show the drafts saved with blueprints");
        setChecked(mFrame.getClient().isDrafts());
    }

    @Override
    public void actionPerformed(ActionEvent ev) {
        toggle(mFrame.getClient());
        setChecked(mFrame.getClient().isDrafts());
    }

    /** Whether the saved preferences show drafts. */
    public static boolean saved() {
        return !"false".equalsIgnoreCase(StarMadeLogic.getProps().getProperty(PROP_VIEWPORT_DRAFTS, "true"));
    }

    /** Shows or hides the viewport's drafts and remembers it for next time. */
    public static void toggle(RenderPanel panel) {
        panel.setDrafts(!panel.isDrafts());
        StarMadeLogic.setProperty(PROP_VIEWPORT_DRAFTS, panel.isDrafts());
    }
}
