/**
 * Copyright 2014 
 * SMEdit https://github.com/StarMade/SMEdit
 * SMTools https://github.com/StarMade/SMTools
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not
 * use this file except in compliance with the License. You may obtain a copy of
 * the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS, WITHOUT
 * WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied. See the
 * License for the specific language governing permissions and limitations under
 * the License.
 **/
package smc.smedit.logic;

import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.swing.JFrame;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

import smc.smedit.mods.IRunnableWithProgress;
import smc.smedit.ui.DlgError;
import smc.smedit.ui.act.plugin.PluginProgressDlg;


public class RunnableLogic {

    private static final Logger log = Logger.getLogger(RunnableLogic.class.getName());

    /** How many {@link #runInBackground} operations are still running. */
    private static final AtomicInteger sBusy = new AtomicInteger();

    /**
     * Whether a background operation is running. Edits (tools, other operations, undo) check this
     * and stand down, so nothing changes the model under the worker or gets overwritten by its result.
     */
    public static boolean isBusy() {
        return sBusy.get() > 0;
    }

    /**
     * Runs {@code runnable} on a worker thread and returns at once, leaving the app usable (the
     * viewport can still be orbited and panned). A modeless progress dialog with Cancel appears if
     * the work takes more than a second. While it runs, {@link #isBusy()} is true. Failures are
     * shown to the user on the EDT once the work ends; a Cancel is not a failure. Call on the EDT.
     */
    public static void runInBackground(JFrame frame, String title, final IRunnableWithProgress runnable) {
        final PluginProgressDlg progress = new PluginProgressDlg(frame, title, false);
        final boolean[] done = {false}; // EDT-only
        final Timer showLater = new Timer(1000, e -> {
            if (!done[0] && !progress.isPleaseCancel()) {
                progress.setVisible(true);
            }
        });
        showLater.setRepeats(false);
        sBusy.incrementAndGet();
        Thread t = new Thread(title) {
            @Override
            public void run() {
                try {
                    runnable.run(progress);
                } catch (PluginProgressDlg.Cancelled e) {
                    log.fine(title + " canceled");
                } catch (Throwable e) {
                    log.log(Level.WARNING, title + " failed", e);
                    if (progress.getError() == null) {
                        progress.setError(e);
                    }
                } finally {
                    SwingUtilities.invokeLater(() -> {
                        done[0] = true;
                        showLater.stop();
                        progress.dispose();
                        sBusy.decrementAndGet();
                        if (progress.getError() != null) {
                            String errorTitle = progress.getErrorTitle() != null
                                    ? progress.getErrorTitle() : title + " failed";
                            DlgError.showError(frame, errorTitle, progress.getErrorDescription(),
                                    progress.getError());
                        }
                    });
                }
            }
        };
        t.setDaemon(true);
        t.start();
        showLater.start();
    }

    /**
     * Runs {@code runnable} on a worker thread. A progress dialog (modal, with Cancel) appears if the
     * work takes more than a second; quicker work shows nothing and returns as soon as it is done.
     * Failures are shown to the user; a Cancel is not a failure.
     */
    public static void run(JFrame frame, String title, final IRunnableWithProgress runnable) {
        final PluginProgressDlg progress = new PluginProgressDlg(frame, title);
        Thread t = new Thread(title) {
            @Override
            public void run() {
                try {
                    runnable.run(progress);
                } catch (PluginProgressDlg.Cancelled e) {
                    log.fine(title + " canceled");
                } catch (Throwable e) {
                    log.log(Level.WARNING, title + " failed", e);
                    if (progress.getError() == null) {
                        progress.setError(e);
                    }
                } finally {
                    // On the EDT: it closes the modal dialog even when that is shown after this runs.
                    SwingUtilities.invokeLater(progress::dispose);
                }
            }
        };
        t.start();
        try {
            t.join(1000); // returns as soon as the work is done: quick work doesn't block the UI for long
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (t.isAlive() && !progress.isPleaseCancel()) {
            progress.setVisible(true); // modal: returns once the worker's dispose runs
        }
        try {
            t.join();
        } catch (InterruptedException e) {
            log.log(Level.WARNING, "run failed!", e);
            Thread.currentThread().interrupt();
        }
        if (progress.getError() != null) {
            String errorTitle = progress.getErrorTitle() != null ? progress.getErrorTitle() : title + " failed";
            DlgError.showError(frame, errorTitle, progress.getErrorDescription(), progress.getError());
        }
    }
}
