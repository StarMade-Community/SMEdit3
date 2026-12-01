package smc.smedit.logic.script;

import smc.smedit.mods.IPluginCallback;

/** A tool callback with no progress UI that keeps the tool's error so scripts can raise it. */
public final class NullPluginCallback implements IPluginCallback {

    private String mTitle;
    private String mDescription;
    private Throwable mError;

    @Override
    public void setStatus(String status) {
    }

    @Override
    public void startTask(int size) {
    }

    @Override
    public void workTask(int amnt) {
    }

    @Override
    public void endTask() {
    }

    @Override
    public boolean isPleaseCancel() {
        return false;
    }

    @Override
    public void setErrorTitle(String title) {
        mTitle = title;
    }

    @Override
    public void setErrorDescription(String desc) {
        mDescription = desc;
    }

    @Override
    public void setError(Throwable t) {
        mError = t;
    }

    /** Throws whatever error the tool reported. */
    void rethrow(String tool) {
        if (mError == null && mTitle == null && mDescription == null) {
            return;
        }
        final String msg = tool + " failed: " + (mTitle != null ? mTitle
                : mDescription != null ? mDescription.replaceAll("<[^>]+>", " ").trim()
                : String.valueOf(mError.getMessage()));
        throw new IllegalStateException(msg, mError);
    }
}
