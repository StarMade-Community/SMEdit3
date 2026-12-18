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
package smc.smedit.ui.act.plugin;

import java.util.logging.Logger;
import java.awt.BorderLayout;
import java.awt.Dialog;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;

import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.SwingUtilities;

import smc.smedit.logic.utils.StringUtils;
import smc.smedit.mods.IPluginCallback;

/**
 * @Auther Jo Jaquinta for SMEdit Classic - version 1.0
 **/
@SuppressWarnings("serial")
public class PluginProgressDlg extends JDialog implements IPluginCallback {

    private static final Logger log = Logger.getLogger(PluginProgressDlg.class.getName());

    private final JLabel mMessage;
    private final JProgressBar mProgress;
    private final JButton mCancel;

    private String mErrorTitle;
    private String mErrorDescription;
    private Throwable mError;

    // Written by the worker thread, read by the EDT (and the reverse for the cancel flag).
    private volatile int mTotalUnits;
    private volatile int mUnitsDone;
    private volatile boolean mPleaseCancel;

    /** What {@link #workTask} throws once the user pressed Cancel: a stop, not a failure. */
    public static final class Cancelled extends IllegalStateException {
        private static final long serialVersionUID = 1L;

        public Cancelled() {
            super("Operation canceled at user request");
        }
    }

    public PluginProgressDlg(JFrame base, String title) {
        this(base, title, true);
    }

    /** {@code modal} false: the dialog floats over the frame without blocking it. */
    public PluginProgressDlg(JFrame base, String title, boolean modal) {
        super(base, title, modal ? Dialog.ModalityType.DOCUMENT_MODAL : Dialog.ModalityType.MODELESS);
        mMessage = new JLabel("");
        mProgress = new JProgressBar(0, 100);
        mProgress.setStringPainted(true);
        mProgress.setVisible(false);
        mCancel = new JButton("Cancel");
        // layout
        JPanel client = new JPanel();
        getContentPane().add(client);
        client.setLayout(new BorderLayout());
        client.add(BorderLayout.NORTH, mMessage);
        client.add(BorderLayout.CENTER, mProgress);
        client.add(BorderLayout.SOUTH, mCancel);
        //links
        mCancel.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                mPleaseCancel = true;
            }
        });
        // Closing the window asks the work to stop, like Cancel; the dialog goes once it has.
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                mPleaseCancel = true;
            }
        });
        setSize(320, 240);
        setLocationRelativeTo(base);
    }

    /** Called from the worker thread: the bar is updated on the EDT. */
    private void updateProgress() {
        SwingUtilities.invokeLater(() -> {
            mProgress.setMaximum(mTotalUnits);
            mProgress.setValue(mUnitsDone);
        });
    }

    @Override
    public void setStatus(String status) {
        log.fine(String.valueOf(status));
        SwingUtilities.invokeLater(() -> mMessage.setText(status));
    }

    @Override
    public void startTask(int size) {
        mTotalUnits = size;
        mUnitsDone = 0;
        SwingUtilities.invokeLater(() -> mProgress.setVisible(true));
        updateProgress();
    }

    @Override
    public void workTask(int amnt) {
        mUnitsDone += amnt;
        updateProgress();
        if (mPleaseCancel) {
            throw new Cancelled();
        }
    }

    @Override
    public void endTask() {
        mUnitsDone = mTotalUnits;
        updateProgress();
        SwingUtilities.invokeLater(() -> mProgress.setVisible(false));
    }

    @Override
    public boolean isPleaseCancel() {
        return mPleaseCancel;
    }

    public void setPleaseCancel(boolean pleaseCancel) {
        mPleaseCancel = pleaseCancel;
    }

    public String getErrorTitle() {
        return mErrorTitle;
    }

    @Override
    public void setErrorTitle(String errorTitle) {
        mErrorTitle = errorTitle;
    }

    public String getErrorDescription() {
        return mErrorDescription;
    }

    @Override
    public void setErrorDescription(String errorDescription) {
        mErrorDescription = errorDescription;
    }

    public Throwable getError() {
        return mError;
    }

    @Override
    public void setError(Throwable error) {
        mError = error;
        if (StringUtils.isTrivial(mErrorTitle)) {
            SwingUtilities.invokeLater(() -> setTitle(String.valueOf(error)));
        }
    }
}
