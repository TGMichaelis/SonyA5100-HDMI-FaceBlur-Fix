package com.a5100.nofacesmooth;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Landscape D-pad UI for Sony a5100 Clean HDMI Face-Smoothing RAM Fix.
 */
public class MainActivity extends Activity
        implements Runnable, View.OnClickListener, View.OnFocusChangeListener {
    private static final int COLOR_BG = 0xFF101216;
    private static final int COLOR_CARD = 0xFF1A1E24;
    private static final int COLOR_ACCENT = 0xFFE67E00;
    private static final int COLOR_BTN_IDLE = 0xFF282E38;
    private static final int COLOR_BTN_FOCUS = 0xFFE67E00;
    private static final int COLOR_TEXT = 0xFFF0F2F5;
    private static final int COLOR_MUTED = 0xFF9EA7B3;
    private static final int COLOR_GREEN = 0xFF4CD964;
    private static final int COLOR_GREEN_BG = 0xFF173824;
    private static final int COLOR_AMBER = 0xFFFFB74D;
    private static final int COLOR_AMBER_BG = 0xFF3A2B14;
    private static final int COLOR_RED = 0xFFFF6B6B;
    private static final int COLOR_RED_BG = 0xFF3D1919;
    private static final int COLOR_LOG_BG = 0xFF0A0C0F;
    private static final int COLOR_LOG_TEXT = 0xFFC5D1DE;

    private static final int WAIT_NONE = 0;
    private static final int WAIT_LOAD = 1;
    private static final int WAIT_UNLOAD = 2;
    private static final int WAIT_STATUS = 3;
    private static final long POLL_INTERVAL_MS = 400L;

    private final Handler mHandler = new Handler();

    private TextView mStatusBadge;
    private TextView mValKernel;
    private TextView mValPatch;
    private TextView mValAutoStart;
    private TextView mValVer;
    private LinearLayout mRowIpcErr;
    private TextView mValIpcErr;

    private Button mBtnLoad;
    private Button mBtnUnload;
    private Button mBtnAutoStart;
    private Button mBtnExit;

    private TextView mLogView;

    private String mErrorStatus = null;
    private int mWaitMode = WAIT_NONE;
    private int mPollTicksLeft = 0;

    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        String deployErr = ModDeployer.ensureDeployed(this, false);
        if (deployErr != null) {
            mErrorStatus = "DEPLOY ERROR";
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(COLOR_BG);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(14, 10, 14, 12);

        // Header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setPadding(0, 0, 0, 6);

        TextView title = new TextView(this);
        title.setText("A5100 HDMI Fix v1.0");
        title.setTextSize(17.0f);
        title.setTextColor(COLOR_ACCENT);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        header.addView(title, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f));

        mStatusBadge = new TextView(this);
        mStatusBadge.setTextSize(11.5f);
        mStatusBadge.setTypeface(Typeface.DEFAULT_BOLD);
        mStatusBadge.setPadding(10, 3, 10, 3);
        mStatusBadge.setGravity(Gravity.CENTER);
        header.addView(mStatusBadge, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(header);

        // Status card
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundColor(COLOR_CARD);
        card.setPadding(10, 7, 10, 7);
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.setMargins(0, 0, 0, 8);

        mValKernel = addStatusRow(card, "Camera Kernel");
        mValPatch = addStatusRow(card, "MARBLE:MOV Fix");
        mValAutoStart = addStatusRow(card, "AutoStart");
        mValVer = addStatusRow(card, "Payload Build");

        mRowIpcErr = new LinearLayout(this);
        mRowIpcErr.setOrientation(LinearLayout.HORIZONTAL);
        mRowIpcErr.setPadding(0, 2, 0, 1);
        TextView ipcErrKey = new TextView(this);
        ipcErrKey.setText("IPC Error");
        ipcErrKey.setTextSize(12.0f);
        ipcErrKey.setTextColor(COLOR_RED);
        ipcErrKey.setTypeface(Typeface.DEFAULT_BOLD);
        mRowIpcErr.addView(ipcErrKey, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.40f));
        mValIpcErr = new TextView(this);
        mValIpcErr.setTextSize(12.0f);
        mValIpcErr.setTextColor(COLOR_RED);
        mRowIpcErr.addView(mValIpcErr, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.60f));
        mRowIpcErr.setVisibility(View.GONE);
        card.addView(mRowIpcErr);

        root.addView(card, cardLp);

        // 2x2 Button Grid
        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams row1Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        row1Lp.setMargins(0, 0, 0, 6);

        mBtnLoad = createButton("Apply Fix");
        mBtnUnload = createButton("Disable (Stock)");
        row1.addView(mBtnLoad, gridButtonLp(0, 4));
        row1.addView(mBtnUnload, gridButtonLp(4, 0));
        root.addView(row1, row1Lp);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams row2Lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        row2Lp.setMargins(0, 0, 0, 8);

        mBtnAutoStart = createButton("AutoStart: ON");
        mBtnExit = createButton("Exit");
        row2.addView(mBtnAutoStart, gridButtonLp(0, 4));
        row2.addView(mBtnExit, gridButtonLp(4, 0));
        root.addView(row2, row2Lp);

        // boot.log
        mLogView = new TextView(this);
        mLogView.setBackgroundColor(COLOR_LOG_BG);
        mLogView.setTextColor(COLOR_LOG_TEXT);
        mLogView.setTextSize(10.0f);
        mLogView.setTypeface(Typeface.MONOSPACE);
        mLogView.setPadding(8, 6, 8, 6);
        root.addView(mLogView);

        scroll.addView(root);
        setContentView(scroll);

        mBtnLoad.requestFocus();
        styleButton(mBtnLoad, true);
    }

    protected void onResume() {
        super.onResume();
        refreshUi();
    }

    protected void onPause() {
        super.onPause();
        stopPolling();
    }

    public void run() {
        refreshUi();
        boolean loaded = ModDeployer.isPatchLoaded();
        boolean guard = ModDeployer.isBootLoopGuardTripped();

        boolean done = false;
        if (mWaitMode == WAIT_LOAD) {
            if (loaded) {
                mErrorStatus = null;
                if (guard) {
                    mWaitMode = WAIT_STATUS;
                    mPollTicksLeft = 10;
                    mHandler.postDelayed(this, POLL_INTERVAL_MS);
                    return;
                }
                mWaitMode = WAIT_NONE;
                done = true;
            }
        } else if (mWaitMode == WAIT_UNLOAD) {
            if (!loaded) {
                mErrorStatus = null;
                mWaitMode = WAIT_NONE;
                done = true;
            }
        } else if (mWaitMode == WAIT_STATUS) {
            if (!guard && mPollTicksLeft <= 1) {
                mWaitMode = WAIT_NONE;
                done = true;
            }
        } else {
            done = true;
        }

        if (!done && mPollTicksLeft > 0) {
            mPollTicksLeft--;
            mHandler.postDelayed(this, POLL_INTERVAL_MS);
        } else {
            mWaitMode = WAIT_NONE;
            refreshUi();
        }
    }

    public void onClick(View v) {
        if (v == mBtnLoad) {
            onLoadClicked();
        } else if (v == mBtnUnload) {
            onUnloadClicked();
        } else if (v == mBtnAutoStart) {
            onToggleAutoStart();
        } else if (v == mBtnExit) {
            finish();
        }
    }

    public void onFocusChange(View v, boolean hasFocus) {
        if (v instanceof Button) {
            styleButton((Button) v, hasFocus);
        }
    }

    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_MENU || keyCode == KeyEvent.KEYCODE_BACK) {
            finish();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    private TextView addStatusRow(LinearLayout parent, String label) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, 2, 0, 2);

        TextView key = new TextView(this);
        key.setText(label);
        key.setTextSize(12.0f);
        key.setTextColor(COLOR_MUTED);
        row.addView(key, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.40f));

        TextView val = new TextView(this);
        val.setTextSize(12.0f);
        val.setTextColor(COLOR_TEXT);
        val.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(val, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.60f));

        parent.addView(row);
        return val;
    }

    private Button createButton(String label) {
        Button btn = new Button(this);
        btn.setText(label);
        btn.setTextSize(12.5f);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(8, 8, 8, 8);
        btn.setFocusable(true);
        btn.setFocusableInTouchMode(false);
        btn.setOnFocusChangeListener(this);
        btn.setOnClickListener(this);
        styleButton(btn, false);
        return btn;
    }

    private LinearLayout.LayoutParams gridButtonLp(int leftMargin, int rightMargin) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        lp.setMargins(leftMargin, 0, rightMargin, 0);
        return lp;
    }

    private void styleButton(Button btn, boolean focused) {
        if (focused) {
            btn.setBackgroundColor(COLOR_BTN_FOCUS);
            btn.setTextColor(0xFF000000);
        } else {
            btn.setBackgroundColor(COLOR_BTN_IDLE);
            btn.setTextColor(COLOR_TEXT);
        }
    }

    private void onLoadClicked() {
        mErrorStatus = null;
        if (!ModDeployer.isExpectedKernel()) {
            mErrorStatus = "UNSUPPORTED KERNEL";
            refreshUi();
            return;
        }
        String err = ModDeployer.ensureDeployed(this, true);
        if (err != null) {
            mErrorStatus = "DEPLOY FAILED";
            refreshUi();
            return;
        }
        int rc = NativeShell.execAutorun(this, "force");
        if (rc == 0) {
            startPolling(WAIT_LOAD, 20);
        } else {
            mErrorStatus = "IPC ERROR (" + rc + ")";
        }
        refreshUi();
    }

    private void onUnloadClicked() {
        mErrorStatus = null;
        int rc = NativeShell.execAutorun(this, "unload");
        if (rc == 0) {
            startPolling(WAIT_UNLOAD, 20);
        } else {
            mErrorStatus = "IPC ERROR (" + rc + ")";
        }
        refreshUi();
    }

    private void onToggleAutoStart() {
        mErrorStatus = null;
        boolean currentlyDisabled = ModDeployer.isAutoStartDisabled(this);
        boolean ok = ModDeployer.setAutoStartDisabled(this, !currentlyDisabled);
        if (ok) {
            startPolling(WAIT_STATUS, 6);
        } else {
            mErrorStatus = "AUTOSTART ERROR";
        }
        refreshUi();
    }

    private void startPolling(int mode, int maxTicks) {
        mHandler.removeCallbacks(this);
        mWaitMode = mode;
        mPollTicksLeft = maxTicks;
        mHandler.postDelayed(this, POLL_INTERVAL_MS);
    }

    private void stopPolling() {
        mHandler.removeCallbacks(this);
        mWaitMode = WAIT_NONE;
        mPollTicksLeft = 0;
    }

    private void refreshUi() {
        String kernel = ModDeployer.getKernelRelease();
        boolean kernelOk = ModDeployer.isExpectedKernel();
        boolean loaded = ModDeployer.isPatchLoaded();
        boolean autoDisabled = ModDeployer.isAutoStartDisabled(this);
        boolean guard = ModDeployer.isBootLoopGuardTripped();

        if (!kernelOk) {
            mStatusBadge.setText("UNSUPPORTED");
            mStatusBadge.setTextColor(COLOR_RED);
            mStatusBadge.setBackgroundColor(COLOR_RED_BG);
        } else if (mWaitMode == WAIT_LOAD) {
            mStatusBadge.setText("APPLYING...");
            mStatusBadge.setTextColor(COLOR_AMBER);
            mStatusBadge.setBackgroundColor(COLOR_AMBER_BG);
        } else if (mWaitMode == WAIT_UNLOAD) {
            mStatusBadge.setText("DISABLING...");
            mStatusBadge.setTextColor(COLOR_AMBER);
            mStatusBadge.setBackgroundColor(COLOR_AMBER_BG);
        } else if (mErrorStatus != null) {
            mStatusBadge.setText(mErrorStatus);
            mStatusBadge.setTextColor(COLOR_RED);
            mStatusBadge.setBackgroundColor(COLOR_RED_BG);
        } else if (loaded) {
            mStatusBadge.setText("STATUS: ACTIVE");
            mStatusBadge.setTextColor(COLOR_GREEN);
            mStatusBadge.setBackgroundColor(COLOR_GREEN_BG);
        } else {
            mStatusBadge.setText("STATUS: STOCK");
            mStatusBadge.setTextColor(COLOR_AMBER);
            mStatusBadge.setBackgroundColor(COLOR_AMBER_BG);
        }

        mValKernel.setText(kernel + (kernelOk ? " (OK)" : " (Unsupported)"));
        mValKernel.setTextColor(kernelOk ? COLOR_GREEN : COLOR_RED);

        mValPatch.setText(loaded ? "ACTIVE (face blur OFF)" : "Disabled (stock)");
        mValPatch.setTextColor(loaded ? COLOR_GREEN : COLOR_AMBER);

        if (autoDisabled) {
            mValAutoStart.setText("OFF (manual only)");
            mValAutoStart.setTextColor(COLOR_AMBER);
        } else if (guard) {
            mValAutoStart.setText(loaded ? "ON (stabilizing...)" : "PAUSED (tap Apply Fix)");
            mValAutoStart.setTextColor(loaded ? COLOR_AMBER : COLOR_RED);
        } else {
            mValAutoStart.setText("ON (survives battery pull)");
            mValAutoStart.setTextColor(COLOR_GREEN);
        }

        mValVer.setText(ModDeployer.getInstalledVersion(this));
        mValVer.setTextColor(COLOR_TEXT);

        if (!NativeShell.isAvailable()) {
            mRowIpcErr.setVisibility(View.VISIBLE);
            mValIpcErr.setText(String.valueOf(NativeShell.getLoadError()));
        } else {
            mRowIpcErr.setVisibility(View.GONE);
        }

        mBtnAutoStart.setText(autoDisabled ? "AutoStart: OFF" : "AutoStart: ON");
        mLogView.setText(ModDeployer.getBootLogTail(this, 8));
    }
}
