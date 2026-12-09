package com.dinesh.bankcreditalarm;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.TimePickerDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class MainActivity extends AppCompatActivity {

    private Switch masterSwitch, switch247, switchSchedule;
    private TextView liveClockTv, schedStartTv, schedEndTv, ringtoneNameTv, errorBoxText;
    private LinearLayout errorBoxContainer, controlsWrapper, logsListContainer;
    private Button btnPickStart, btnPickEnd, btnResetSchedule, btnSelectRingtone;
    private Button btnDur5, btnDur10, btnDur15, btnDurUnlimited;
    private Button btnSaveLockInputs, btnTestGuide, btnSandboxSim, btnClearAllLogs, btnPermissions;
    private EditText etMinAmount, etMaxAmount, etSampleSms;

    private final Handler clockHandler = new Handler(Looper.getMainLooper());
    private Runnable clockRunnable;
    private boolean isBindingUi = false;
    private boolean areInputsLocked = true;

    private final ActivityResultLauncher<Intent> ringtoneLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                    Uri uri = result.getData().getParcelableExtra(RingtoneManager.EXTRA_RINGTONE_PICKED_URI);
                    if (uri != null) {
                        Ringtone rt = RingtoneManager.getRingtone(this, uri);
                        String title = (rt != null) ? rt.getTitle(this) : "Custom Alarm Tone";
                        CreditIntelligenceEngine.getPrefs(this).edit()
                                .putString(CreditIntelligenceEngine.KEY_RINGTONE_URI, uri.toString())
                                .putString(CreditIntelligenceEngine.KEY_RINGTONE_NAME, title)
                                .apply();
                        ringtoneNameTv.setText("Selected Tone: " + title);
                    }
                }
            }
    );

    private final BroadcastReceiver logRefreshReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            refreshErrorBanner();
            renderScanLogs();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildCompleteDashboard();
        bindStateFromPrefs();
        checkAndPromptPermissionsOnLaunch();
        startLiveCalendarClock();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(logRefreshReceiver,
                    new IntentFilter("com.dinesh.bankcreditalarm.REFRESH_LOGS"),
                    Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(logRefreshReceiver,
                    new IntentFilter("com.dinesh.bankcreditalarm.REFRESH_LOGS"));
        }
        refreshErrorBanner();
        renderScanLogs();
        ensureServiceMatchesMasterSwitch();
    }

    @Override
    protected void onPause() {
        super.onPause();
        try {
            unregisterReceiver(logRefreshReceiver);
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onDestroy() {
        if (clockRunnable != null) clockHandler.removeCallbacks(clockRunnable);
        super.onDestroy();
    }

    private void buildCompleteDashboard() {
        ScrollView scrollView = new ScrollView(this);
        scrollView.setBackgroundColor(Color.parseColor("#0F172A"));
        scrollView.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(32, 36, 32, 60);

        // Tap anywhere outside to clear focus & hide keyboard
        root.setOnClickListener(v -> hideKeyboardAndClearFocus());

        // 1. Header & Real-Time Calendar Clock
        TextView titleTv = new TextView(this);
        titleTv.setText("BANK CREDIT ALARM PRO");
        titleTv.setTextColor(Color.WHITE);
        titleTv.setTextSize(20f);
        titleTv.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(titleTv);

        liveClockTv = new TextView(this);
        liveClockTv.setTextColor(Color.parseColor("#38BDF8"));
        liveClockTv.setTextSize(13f);
        liveClockTv.setPadding(0, 6, 0, 20);
        root.addView(liveClockTv);

        // 2. Dismissible Red Error Banner (with X button)
        errorBoxContainer = new LinearLayout(this);
        errorBoxContainer.setOrientation(LinearLayout.HORIZONTAL);
        errorBoxContainer.setGravity(Gravity.CENTER_VERTICAL);
        errorBoxContainer.setBackground(makeRoundedBox(Color.parseColor("#7F1D1D"), Color.parseColor("#EF4444"), 16));
        errorBoxContainer.setPadding(24, 20, 24, 20);
        LinearLayout.LayoutParams errParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        errParams.setMargins(0, 0, 0, 20);
        errorBoxContainer.setLayoutParams(errParams);
        errorBoxContainer.setVisibility(View.GONE);

        errorBoxText = new TextView(this);
        errorBoxText.setTextColor(Color.WHITE);
        errorBoxText.setTextSize(13f);
        errorBoxText.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        errorBoxContainer.addView(errorBoxText);

        TextView closeErrBtn = new TextView(this);
        closeErrBtn.setText(" ✕ ");
        closeErrBtn.setTextColor(Color.parseColor("#FCA5A5"));
        closeErrBtn.setTextSize(18f);
        closeErrBtn.setTypeface(Typeface.DEFAULT_BOLD);
        closeErrBtn.setPadding(16, 4, 4, 4);
        closeErrBtn.setOnClickListener(v -> {
            CreditIntelligenceEngine.setSystemError(this, "");
            errorBoxContainer.setVisibility(View.GONE);
        });
        errorBoxContainer.addView(closeErrBtn);
        root.addView(errorBoxContainer);

        // 3. Top Master Power Switch Card
        LinearLayout masterCard = makeCard();
        LinearLayout masterRow = new LinearLayout(this);
        masterRow.setOrientation(LinearLayout.HORIZONTAL);
        masterRow.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout masterTextCol = new LinearLayout(this);
        masterTextCol.setOrientation(LinearLayout.VERTICAL);
        masterTextCol.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView masterTitle = new TextView(this);
        masterTitle.setText("MASTER POWER SWITCH");
        masterTitle.setTextColor(Color.WHITE);
        masterTitle.setTextSize(16f);
        masterTitle.setTypeface(Typeface.DEFAULT_BOLD);
        masterTextCol.addView(masterTitle);

        TextView masterSub = new TextView(this);
        masterSub.setText("Overrides all controls. Stays alive after reboot & clear all.");
        masterSub.setTextColor(Color.parseColor("#94A3B8"));
        masterSub.setTextSize(12f);
        masterTextCol.addView(masterSub);

        masterRow.addView(masterTextCol);

        masterSwitch = new Switch(this);
        masterSwitch.setScaleX(1.25f);
        masterSwitch.setScaleY(1.25f);
        masterRow.addView(masterSwitch);
        masterCard.addView(masterRow);
        root.addView(masterCard);

        // Wrapper for all lower controls (Locked when Master Switch is OFF)
        controlsWrapper = new LinearLayout(this);
        controlsWrapper.setOrientation(LinearLayout.VERTICAL);

        // 4. Operation Mode Card
        LinearLayout modeCard = makeCard();
        modeCard.addView(makeSectionHeader("1. OPERATION MODE & CALENDAR SCHEDULE"));

        LinearLayout row247 = new LinearLayout(this);
        row247.setOrientation(LinearLayout.HORIZONTAL);
        row247.setGravity(Gravity.CENTER_VERTICAL);
        row247.setPadding(0, 12, 0, 12);
        TextView tv247 = new TextView(this);
        tv247.setText("24/7 Always ON Mode");
        tv247.setTextColor(Color.WHITE);
        tv247.setTextSize(15f);
        tv247.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        row247.addView(tv247);
        switch247 = new Switch(this);
        row247.addView(switch247);
        modeCard.addView(row247);

        LinearLayout rowSched = new LinearLayout(this);
        rowSched.setOrientation(LinearLayout.HORIZONTAL);
        rowSched.setGravity(Gravity.CENTER_VERTICAL);
        rowSched.setPadding(0, 12, 0, 16);
        TextView tvSched = new TextView(this);
        tvSched.setText("Calendar Schedule Mode");
        tvSched.setTextColor(Color.WHITE);
        tvSched.setTextSize(15f);
        tvSched.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        rowSched.addView(tvSched);
        switchSchedule = new Switch(this);
        rowSched.addView(switchSchedule);
        modeCard.addView(rowSched);

        schedStartTv = new TextView(this);
        schedStartTv.setTextColor(Color.parseColor("#CBD5E1"));
        schedStartTv.setTextSize(13f);
        modeCard.addView(schedStartTv);

        schedEndTv = new TextView(this);
        schedEndTv.setTextColor(Color.parseColor("#CBD5E1"));
        schedEndTv.setTextSize(13f);
        schedEndTv.setPadding(0, 6, 0, 16);
        modeCard.addView(schedEndTv);

        LinearLayout schedBtnRow = new LinearLayout(this);
        schedBtnRow.setOrientation(LinearLayout.HORIZONTAL);

        btnPickStart = makeActionButton("Set Start", Color.parseColor("#1D4ED8"));
        btnPickEnd = makeActionButton("Set End", Color.parseColor("#1D4ED8"));
        btnResetSchedule = makeActionButton("Reset (0)", Color.parseColor("#475569"));

        LinearLayout.LayoutParams thirdParams = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        thirdParams.setMargins(4, 0, 4, 0);
        btnPickStart.setLayoutParams(thirdParams);
        btnPickEnd.setLayoutParams(thirdParams);
        btnResetSchedule.setLayoutParams(thirdParams);

        schedBtnRow.addView(btnPickStart);
        schedBtnRow.addView(btnPickEnd);
        schedBtnRow.addView(btnResetSchedule);
        modeCard.addView(schedBtnRow);
        controlsWrapper.addView(modeCard);

        // 5. Mandatory Amount Range & Bank Sample Intelligence Card (With Save & Lock Toggle)
        LinearLayout filterCard = makeCard();
        LinearLayout filterHeaderRow = new LinearLayout(this);
        filterHeaderRow.setOrientation(LinearLayout.HORIZONTAL);
        filterHeaderRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView filterHeaderTv = makeSectionHeader("2. CREDIT AMOUNT & INTENT");
        filterHeaderTv.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        filterHeaderRow.addView(filterHeaderTv);

        btnSaveLockInputs = makeActionButton("Edit Settings", Color.parseColor("#D97706"));
        btnSaveLockInputs.setPadding(24, 14, 24, 14);
        filterHeaderRow.addView(btnSaveLockInputs);
        filterCard.addView(filterHeaderRow);

        TextView rangeNote = new TextView(this);
        rangeNote.setText("Ignores 'Avl Bal' & Ref Numbers. Tap 'Edit Settings' to modify values:");
        rangeNote.setTextColor(Color.parseColor("#94A3B8"));
        rangeNote.setTextSize(12f);
        rangeNote.setPadding(0, 8, 0, 14);
        filterCard.addView(rangeNote);

        LinearLayout amountRow = new LinearLayout(this);
        amountRow.setOrientation(LinearLayout.HORIZONTAL);

        etMinAmount = makeInputBox("Min Amount (e.g. 20000)", InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        etMaxAmount = makeInputBox("Max Amount (e.g. 100000)", InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
        LinearLayout.LayoutParams halfParams = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        halfParams.setMargins(6, 0, 6, 0);
        etMinAmount.setLayoutParams(halfParams);
        etMaxAmount.setLayoutParams(halfParams);

        amountRow.addView(etMinAmount);
        amountRow.addView(etMaxAmount);
        filterCard.addView(amountRow);

        TextView sampleLabel = new TextView(this);
        sampleLabel.setText("Sample Bank Credit SMS / Mail (Locked when saved):");
        sampleLabel.setTextColor(Color.parseColor("#CBD5E1"));
        sampleLabel.setTextSize(13f);
        sampleLabel.setPadding(0, 18, 0, 8);
        filterCard.addView(sampleLabel);

        etSampleSms = makeInputBox("Paste or type sample bank credit SMS here...", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        etSampleSms.setMinLines(2);
        filterCard.addView(etSampleSms);

        LinearLayout testToolsRow = new LinearLayout(this);
        testToolsRow.setOrientation(LinearLayout.HORIZONTAL);
        testToolsRow.setPadding(0, 16, 0, 0);

        btnTestGuide = makeActionButton("Test Alarm Guide", Color.parseColor("#0F766E"));
        btnSandboxSim = makeActionButton("Live SMS Simulator", Color.parseColor("#0369A1"));
        btnTestGuide.setLayoutParams(halfParams);
        btnSandboxSim.setLayoutParams(halfParams);

        testToolsRow.addView(btnTestGuide);
        testToolsRow.addView(btnSandboxSim);
        filterCard.addView(testToolsRow);
        controlsWrapper.addView(filterCard);

        // 6. Ringtone Selector & Alarm Ring Duration Card
        LinearLayout soundCard = makeCard();
        soundCard.addView(makeSectionHeader("3. RINGTONE & RING DURATION"));

        ringtoneNameTv = new TextView(this);
        ringtoneNameTv.setTextColor(Color.parseColor("#CBD5E1"));
        ringtoneNameTv.setTextSize(13f);
        ringtoneNameTv.setPadding(0, 8, 0, 14);
        soundCard.addView(ringtoneNameTv);

        btnSelectRingtone = makeActionButton("Select Custom Ringtone / Alarm Sound", Color.parseColor("#6D28D9"));
        soundCard.addView(btnSelectRingtone);

        TextView durLabel = new TextView(this);
        durLabel.setText("Alarm Ring Duration (Once Triggered):");
        durLabel.setTextColor(Color.parseColor("#CBD5E1"));
        durLabel.setTextSize(13f);
        durLabel.setPadding(0, 20, 0, 10);
        soundCard.addView(durLabel);

        LinearLayout durRow = new LinearLayout(this);
        durRow.setOrientation(LinearLayout.HORIZONTAL);

        btnDur5 = makeDurationPill("5 Min");
        btnDur10 = makeDurationPill("10 Min");
        btnDur15 = makeDurationPill("15 Min");
        btnDurUnlimited = makeDurationPill("Unlimited");

        LinearLayout.LayoutParams quarterParams = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        quarterParams.setMargins(4, 0, 4, 0);
        btnDur5.setLayoutParams(quarterParams);
        btnDur10.setLayoutParams(quarterParams);
        btnDur15.setLayoutParams(quarterParams);
        btnDurUnlimited.setLayoutParams(quarterParams);

        durRow.addView(btnDur5);
        durRow.addView(btnDur10);
        durRow.addView(btnDur15);
        durRow.addView(btnDurUnlimited);
        soundCard.addView(durRow);

        btnPermissions = makeActionButton("Check & Grant Background Permissions", Color.parseColor("#334155"));
        LinearLayout.LayoutParams permParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        permParams.setMargins(0, 20, 0, 0);
        btnPermissions.setLayoutParams(permParams);
        soundCard.addView(btnPermissions);

        controlsWrapper.addView(soundCard);

        // 7. Live Scanned & Rejected Message Diagnostic Box
        LinearLayout logCard = makeCard();
        LinearLayout logHeaderRow = new LinearLayout(this);
        logHeaderRow.setOrientation(LinearLayout.HORIZONTAL);
        logHeaderRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView logTitle = makeSectionHeader("4. LIVE SCAN & REJECTED LOGS");
        logTitle.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        logHeaderRow.addView(logTitle);

        btnClearAllLogs = makeActionButton("Clear All", Color.parseColor("#B91C1C"));
        btnClearAllLogs.setPadding(24, 14, 24, 14);
        logHeaderRow.addView(btnClearAllLogs);
        logCard.addView(logHeaderRow);

        TextView logSub = new TextView(this);
        logSub.setText("Green border = Matched & Triggered | Red border = Rejected with exact reason");
        logSub.setTextColor(Color.parseColor("#94A3B8"));
        logSub.setTextSize(12f);
        logSub.setPadding(0, 6, 0, 16);
        logCard.addView(logSub);

        logsListContainer = new LinearLayout(this);
        logsListContainer.setOrientation(LinearLayout.VERTICAL);
        logCard.addView(logsListContainer);

        controlsWrapper.addView(logCard);
        root.addView(controlsWrapper);

        scrollView.addView(root);
        setContentView(scrollView);

        attachListeners();
    }

    private void attachListeners() {
        masterSwitch.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isBindingUi) return;
            hideKeyboardAndClearFocus();
            CreditIntelligenceEngine.getPrefs(this).edit()
                    .putBoolean(CreditIntelligenceEngine.KEY_MASTER_ON, isChecked).apply();
            updateMasterLockVisuals(isChecked);
            ensureServiceMatchesMasterSwitch();
            Toast.makeText(this, isChecked ? "Master Guard ACTIVATED" : "Master Guard TURNED OFF", Toast.LENGTH_SHORT).show();
        });

        switch247.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isBindingUi) return;
            isBindingUi = true;
            if (isChecked) switchSchedule.setChecked(false);
            CreditIntelligenceEngine.getPrefs(this).edit()
                    .putBoolean(CreditIntelligenceEngine.KEY_MODE_24_7, isChecked)
                    .putBoolean(CreditIntelligenceEngine.KEY_MODE_SCHEDULE, switchSchedule.isChecked())
                    .apply();
            isBindingUi = false;
        });

        switchSchedule.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (isBindingUi) return;
            isBindingUi = true;
            if (isChecked) switch247.setChecked(false);
            CreditIntelligenceEngine.getPrefs(this).edit()
                    .putBoolean(CreditIntelligenceEngine.KEY_MODE_SCHEDULE, isChecked)
                    .putBoolean(CreditIntelligenceEngine.KEY_MODE_24_7, switch247.isChecked())
                    .apply();
            isBindingUi = false;
        });

        btnPickStart.setOnClickListener(v -> pickDateTime(true));
        btnPickEnd.setOnClickListener(v -> pickDateTime(false));

        btnResetSchedule.setOnClickListener(v -> {
            CreditIntelligenceEngine.getPrefs(this).edit()
                    .putLong(CreditIntelligenceEngine.KEY_SCHED_START, 0L)
                    .putLong(CreditIntelligenceEngine.KEY_SCHED_END, 0L)
                    .apply();
            updateScheduleLabels();
            Toast.makeText(this, "Schedule Date & Time Reset to 0", Toast.LENGTH_SHORT).show();
        });

        // Save & Lock / Edit Toggle Button
        btnSaveLockInputs.setOnClickListener(v -> {
            if (areInputsLocked) {
                setInputsLockState(false);
                etMinAmount.requestFocus();
                Toast.makeText(this, "Edit Mode Unlocked — Make changes & tap Save & Lock", Toast.LENGTH_SHORT).show();
            } else {
                CreditIntelligenceEngine.getPrefs(this).edit()
                        .putString(CreditIntelligenceEngine.KEY_MIN_AMOUNT, etMinAmount.getText().toString().trim())
                        .putString(CreditIntelligenceEngine.KEY_MAX_AMOUNT, etMaxAmount.getText().toString().trim())
                        .putString(CreditIntelligenceEngine.KEY_SAMPLE_PATTERN, etSampleSms.getText().toString().trim())
                        .apply();
                setInputsLockState(true);
                Toast.makeText(this, "Saved & Locked! Accidental edits disabled.", Toast.LENGTH_SHORT).show();
            }
        });

        etMinAmount.addTextChangedListener(new SimpleTextSaver(CreditIntelligenceEngine.KEY_MIN_AMOUNT));
        etMaxAmount.addTextChangedListener(new SimpleTextSaver(CreditIntelligenceEngine.KEY_MAX_AMOUNT));
        etSampleSms.addTextChangedListener(new SimpleTextSaver(CreditIntelligenceEngine.KEY_SAMPLE_PATTERN));

        btnTestGuide.setOnClickListener(v -> showTestAlarmGuideDialog());
        btnSandboxSim.setOnClickListener(v -> showLiveSandboxSimulatorDialog());

        btnSelectRingtone.setOnClickListener(v -> {
            Intent intent = new Intent(RingtoneManager.ACTION_RINGTONE_PICKER);
            intent.putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALL);
            intent.putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Select Bank Credit Alarm Tone");
            intent.putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false);
            intent.putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI,
                    CreditIntelligenceEngine.getSelectedRingtoneUri(this));
            ringtoneLauncher.launch(intent);
        });

        btnDur5.setOnClickListener(v -> setRingDuration(5));
        btnDur10.setOnClickListener(v -> setRingDuration(10));
        btnDur15.setOnClickListener(v -> setRingDuration(15));
        btnDurUnlimited.setOnClickListener(v -> setRingDuration(0));

        btnPermissions.setOnClickListener(v -> openAllPermissionSteps());

        btnClearAllLogs.setOnClickListener(v -> {
            CreditIntelligenceEngine.clearAllLogs(this);
            renderScanLogs();
            Toast.makeText(this, "All scan logs cleared", Toast.LENGTH_SHORT).show();
        });
    }

    private void setInputsLockState(boolean lock) {
        areInputsLocked = lock;
        applyEditTextLock(etMinAmount, !lock);
        applyEditTextLock(etMaxAmount, !lock);
        applyEditTextLock(etSampleSms, !lock);

        if (lock) {
            hideKeyboardAndClearFocus();
            btnSaveLockInputs.setText("Edit Settings");
            btnSaveLockInputs.setBackground(makeRoundedBox(Color.parseColor("#D97706"), Color.TRANSPARENT, 14));
        } else {
            btnSaveLockInputs.setText("Save & Lock");
            btnSaveLockInputs.setBackground(makeRoundedBox(Color.parseColor("#10B981"), Color.TRANSPARENT, 14));
        }
    }

    private void applyEditTextLock(EditText et, boolean editable) {
        et.setFocusable(editable);
        et.setFocusableInTouchMode(editable);
        et.setCursorVisible(editable);
        et.setLongClickable(editable);
        et.setBackground(makeRoundedBox(
                editable ? Color.parseColor("#0F172A") : Color.parseColor("#162032"),
                editable ? Color.parseColor("#10B981") : Color.parseColor("#334155"),
                14));
        if (!editable) {
            et.clearFocus();
        }
    }

    private void hideKeyboardAndClearFocus() {
        View current = getCurrentFocus();
        if (current != null) {
            current.clearFocus();
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) {
                imm.hideSoftInputFromWindow(current.getWindowToken(), 0);
            }
        }
    }

    private void bindStateFromPrefs() {
        isBindingUi = true;
        SharedPreferences p = CreditIntelligenceEngine.getPrefs(this);
        boolean masterOn = p.getBoolean(CreditIntelligenceEngine.KEY_MASTER_ON, false);
        masterSwitch.setChecked(masterOn);
        switch247.setChecked(p.getBoolean(CreditIntelligenceEngine.KEY_MODE_24_7, true));
        switchSchedule.setChecked(p.getBoolean(CreditIntelligenceEngine.KEY_MODE_SCHEDULE, false));

        etMinAmount.setText(p.getString(CreditIntelligenceEngine.KEY_MIN_AMOUNT, "20000"));
        etMaxAmount.setText(p.getString(CreditIntelligenceEngine.KEY_MAX_AMOUNT, "100000"));
        etSampleSms.setText(p.getString(CreditIntelligenceEngine.KEY_SAMPLE_PATTERN, ""));

        String toneName = p.getString(CreditIntelligenceEngine.KEY_RINGTONE_NAME, "System Default Alarm");
        ringtoneNameTv.setText("Selected Tone: " + toneName);

        updateScheduleLabels();
        highlightDurationButton(p.getInt(CreditIntelligenceEngine.KEY_ALARM_DURATION_MIN, 0));
        updateMasterLockVisuals(masterOn);
        setInputsLockState(true); // Start safely locked with no blinking cursor
        isBindingUi = false;
    }

    private void updateMasterLockVisuals(boolean masterOn) {
        controlsWrapper.setAlpha(masterOn ? 1.0f : 0.42f);
        setViewHierarchyEnabled(controlsWrapper, masterOn);
        if (masterOn) {
            setInputsLockState(areInputsLocked);
        }
    }

    private void setViewHierarchyEnabled(View view, boolean enabled) {
        view.setEnabled(enabled);
        if (view instanceof LinearLayout) {
            LinearLayout group = (LinearLayout) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                setViewHierarchyEnabled(group.getChildAt(i), enabled);
            }
        }
    }

    private void setRingDuration(int minutes) {
        CreditIntelligenceEngine.getPrefs(this).edit()
                .putInt(CreditIntelligenceEngine.KEY_ALARM_DURATION_MIN, minutes).apply();
        highlightDurationButton(minutes);
        String msg = (minutes == 0)
                ? "Alarm will ring UNLIMITED until manually stopped"
                : "Alarm will ring for " + minutes + " minutes once triggered";
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
    }

    private void highlightDurationButton(int activeMin) {
        stylePill(btnDur5, activeMin == 5);
        stylePill(btnDur10, activeMin == 10);
        stylePill(btnDur15, activeMin == 15);
        stylePill(btnDurUnlimited, activeMin == 0);
    }

    private void stylePill(Button btn, boolean active) {
        btn.setBackground(makeRoundedBox(
                active ? Color.parseColor("#10B981") : Color.parseColor("#334155"),
                active ? Color.parseColor("#6EE7B7") : Color.parseColor("#475569"), 14));
        btn.setTextColor(Color.WHITE);
    }

    private void pickDateTime(boolean isStart) {
        Calendar now = Calendar.getInstance();
        new DatePickerDialog(this, (view, year, month, dayOfMonth) -> {
            new TimePickerDialog(this, (tView, hourOfDay, minute) -> {
                Calendar chosen = Calendar.getInstance();
                chosen.set(Calendar.YEAR, year);
                chosen.set(Calendar.MONTH, month);
                chosen.set(Calendar.DAY_OF_MONTH, dayOfMonth);
                chosen.set(Calendar.HOUR_OF_DAY, hourOfDay);
                chosen.set(Calendar.MINUTE, minute);
                chosen.set(Calendar.SECOND, isStart ? 0 : 59);

                SharedPreferences p = CreditIntelligenceEngine.getPrefs(this);
                long millis = chosen.getTimeInMillis();
                if (isStart) {
                    p.edit().putLong(CreditIntelligenceEngine.KEY_SCHED_START, millis).apply();
                } else {
                    long start = p.getLong(CreditIntelligenceEngine.KEY_SCHED_START, 0L);
                    if (start > 0L && millis < start) {
                        Toast.makeText(this, "Warning: End time is earlier than Start time!", Toast.LENGTH_LONG).show();
                    }
                    p.edit().putLong(CreditIntelligenceEngine.KEY_SCHED_END, millis).apply();
                }
                updateScheduleLabels();
            }, now.get(Calendar.HOUR_OF_DAY), now.get(Calendar.MINUTE), false).show();
        }, now.get(Calendar.YEAR), now.get(Calendar.MONTH), now.get(Calendar.DAY_OF_MONTH)).show();
    }

    private void updateScheduleLabels() {
        SharedPreferences p = CreditIntelligenceEngine.getPrefs(this);
        long s = p.getLong(CreditIntelligenceEngine.KEY_SCHED_START, 0L);
        long e = p.getLong(CreditIntelligenceEngine.KEY_SCHED_END, 0L);
        schedStartTv.setText("Start Date & Time: " + CreditIntelligenceEngine.formatDateTime(s));
        schedEndTv.setText("End Date & Time:   " + CreditIntelligenceEngine.formatDateTime(e));
    }

    private void showTestAlarmGuideDialog() {
        new AlertDialog.Builder(this)
                .setTitle("Test Alarm Guide")
                .setMessage("1. Turn ON the top Master Power Switch.\n\n"
                        + "2. Choose either '24/7 Always ON Mode' or set an active 'Calendar Schedule Mode'.\n\n"
                        + "3. Tap 'Edit Settings' to set your Minimum and Maximum credit limits, then tap 'Save & Lock'.\n\n"
                        + "4. Send a real bank-style credit SMS from another phone or tap 'Live SMS Simulator'.\n\n"
                        + "5. Check Section 4 below to see whether the message was Matched (Green) or Rejected (Red).")
                .setPositiveButton("Close", (dialog, which) -> dialog.dismiss())
                .show();
    }

    private void showLiveSandboxSimulatorDialog() {
        EditText input = new EditText(this);
        input.setHint("Type or paste any bank SMS to test...");
        input.setText("Dear Customer, Your A/C XXXXX4046 has a credit by Transfer of Rs 25,000.00 on 10/12/26. Avl Bal Rs 25,500.00.");
        input.setMinLines(3);
        input.setPadding(32, 24, 32, 24);

        new AlertDialog.Builder(this)
                .setTitle("Live SMS Intelligence Simulator")
                .setMessage("Test how the AI engine parses any SMS message right now:")
                .setView(input)
                .setPositiveButton("Simulate Scan", (dialog, which) -> {
                    String simMsg = input.getText().toString().trim();
                    if (!simMsg.isEmpty()) {
                        AlarmGuardService.processIncomingMessage(this, "SIMULATOR-TEST", simMsg, "Sandbox");
                    }
                })
                .setNegativeButton("Close", (dialog, which) -> dialog.dismiss())
                .show();
    }

    private void renderScanLogs() {
        logsListContainer.removeAllViews();
        List<CreditIntelligenceEngine.ScanLogItem> logs = CreditIntelligenceEngine.getScanLogs(this);
        if (logs.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("No scanned messages yet. Incoming SMS and notifications will appear here.");
            empty.setTextColor(Color.parseColor("#64748B"));
            empty.setTextSize(13f);
            empty.setPadding(8, 16, 8, 16);
            logsListContainer.addView(empty);
            return;
        }

        for (CreditIntelligenceEngine.ScanLogItem item : logs) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            int borderColor = item.matched ? Color.parseColor("#10B981") : Color.parseColor("#EF4444");
            int bgColor = item.matched ? Color.parseColor("#064E3B") : Color.parseColor("#450A0A");
            card.setBackground(makeRoundedBox(bgColor, borderColor, 16));
            card.setPadding(24, 20, 24, 20);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, 0, 16);
            card.setLayoutParams(lp);

            LinearLayout topRow = new LinearLayout(this);
            topRow.setOrientation(LinearLayout.HORIZONTAL);
            topRow.setGravity(Gravity.CENTER_VERTICAL);

            TextView metaTv = new TextView(this);
            metaTv.setText(item.sender + "  •  " + item.timestamp);
            metaTv.setTextColor(Color.parseColor("#E2E8F0"));
            metaTv.setTextSize(12f);
            metaTv.setTypeface(Typeface.DEFAULT_BOLD);
            metaTv.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            topRow.addView(metaTv);

            TextView delBtn = new TextView(this);
            delBtn.setText("DELETE");
            delBtn.setTextColor(Color.parseColor("#FCA5A5"));
            delBtn.setTextSize(11f);
            delBtn.setTypeface(Typeface.DEFAULT_BOLD);
            delBtn.setPadding(16, 6, 8, 6);
            delBtn.setOnClickListener(v -> {
                CreditIntelligenceEngine.deleteSingleLog(this, item.id);
                renderScanLogs();
            });
            topRow.addView(delBtn);
            card.addView(topRow);

            TextView bodyTv = new TextView(this);
            bodyTv.setText(item.body);
            bodyTv.setTextColor(Color.WHITE);
            bodyTv.setTextSize(13f);
            bodyTv.setPadding(0, 10, 0, 12);
            card.addView(bodyTv);

            View indicatorLine = new View(this);
            LinearLayout.LayoutParams lineParams = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 6);
            lineParams.setMargins(0, 0, 0, 8);
            indicatorLine.setLayoutParams(lineParams);
            indicatorLine.setBackgroundColor(borderColor);
            card.addView(indicatorLine);

            TextView reasonTv = new TextView(this);
            reasonTv.setText((item.matched ? "✅ " : "❌ REJECTED — ") + item.reason);
            reasonTv.setTextColor(item.matched ? Color.parseColor("#A7F3D0") : Color.parseColor("#FECACA"));
            reasonTv.setTextSize(12f);
            reasonTv.setTypeface(Typeface.DEFAULT_BOLD);
            card.addView(reasonTv);

            logsListContainer.addView(card);
        }
    }

    private void refreshErrorBanner() {
        String err = CreditIntelligenceEngine.getSystemError(this);
        if (!TextUtils.isEmpty(err)) {
            errorBoxText.setText(err);
            errorBoxContainer.setVisibility(View.VISIBLE);
        } else {
            errorBoxContainer.setVisibility(View.GONE);
        }
    }

    private void ensureServiceMatchesMasterSwitch() {
        boolean masterOn = CreditIntelligenceEngine.getPrefs(this)
                .getBoolean(CreditIntelligenceEngine.KEY_MASTER_ON, false);
        Intent svc = new Intent(this, AlarmGuardService.class);
        if (masterOn) {
            ContextCompat.startForegroundService(this, svc);
        } else {
            stopService(svc);
        }
    }

    private void checkAndPromptPermissionsOnLaunch() {
        List<String> needed = new ArrayList<>();
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECEIVE_SMS) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.RECEIVE_SMS);
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.READ_SMS);
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            needed.add(Manifest.permission.READ_PHONE_STATE);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                needed.add(Manifest.permission.POST_NOTIFICATIONS);
            }
        }
        if (!needed.isEmpty()) {
            ActivityCompat.requestPermissions(this, needed.toArray(new String[0]), 101);
        }
    }

    private void openAllPermissionSteps() {
        checkAndPromptPermissionsOnLaunch();
        new AlertDialog.Builder(this)
                .setTitle("Background & Lock-Screen Setup")
                .setMessage("To ensure alarms never fail when screen is locked or cleared from recents, please verify:\n\n"
                        + "1. Battery Optimization: Set to 'No Restrictions'\n"
                        + "2. Display Over Other Apps: Allow\n"
                        + "3. Notification Access: Enable for Bank Credit Alarm")
                .setPositiveButton("Battery Settings", (d, w) -> {
                    try {
                        Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                        i.setData(Uri.parse("package:" + getPackageName()));
                        startActivity(i);
                    } catch (Exception e) {
                        startActivity(new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS));
                    }
                })
                .setNeutralButton("Overlay & Lock Screen", (d, w) -> {
                    try {
                        Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:" + getPackageName()));
                        startActivity(i);
                    } catch (Exception ignored) {
                    }
                })
                .setNegativeButton("Notification Access", (d, w) -> {
                    try {
                        startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                    } catch (Exception ignored) {
                    }
                })
                .show();
    }

    private void startLiveCalendarClock() {
        clockRunnable = new Runnable() {
            @Override
            public void run() {
                SimpleDateFormat sdf = new SimpleDateFormat("EEE, dd MMM yyyy  •  hh:mm:ss a", Locale.ENGLISH);
                liveClockTv.setText("System Calendar: " + sdf.format(new Date()));
                clockHandler.postDelayed(this, 1000L);
            }
        };
        clockHandler.post(clockRunnable);
    }

    private LinearLayout makeCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(makeRoundedBox(Color.parseColor("#1E293B"), Color.parseColor("#334155"), 20));
        card.setPadding(28, 24, 28, 24);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, 0, 0, 22);
        card.setLayoutParams(params);
        return card;
    }

    private TextView makeSectionHeader(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.parseColor("#38BDF8"));
        tv.setTextSize(13f);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        return tv;
    }

    private Button makeActionButton(String label, int bgColor) {
        Button btn = new Button(this);
        btn.setText(label);
        btn.setTextColor(Color.WHITE);
        btn.setAllCaps(false);
        btn.setTextSize(13f);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setBackground(makeRoundedBox(bgColor, Color.TRANSPARENT, 14));
        btn.setPadding(20, 24, 20, 24);
        btn.setMinHeight(0);
        btn.setMinimumHeight(0);
        return btn;
    }

    private Button makeDurationPill(String label) {
        Button btn = new Button(this);
        btn.setText(label);
        btn.setAllCaps(false);
        btn.setTextSize(12f);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setPadding(12, 22, 12, 22);
        btn.setMinHeight(0);
        btn.setMinimumHeight(0);
        return btn;
    }

    private EditText makeInputBox(String hint, int inputType) {
        EditText et = new EditText(this);
        et.setHint(hint);
        et.setHintTextColor(Color.parseColor("#64748B"));
        et.setTextColor(Color.WHITE);
        et.setTextSize(14f);
        et.setInputType(inputType);
        et.setBackground(makeRoundedBox(Color.parseColor("#0F172A"), Color.parseColor("#475569"), 14));
        et.setPadding(24, 22, 24, 22);
        return et;
    }

    private GradientDrawable makeRoundedBox(int fillColor, int strokeColor, int radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fillColor);
        gd.setCornerRadius(radiusDp);
        if (strokeColor != Color.TRANSPARENT) {
            gd.setStroke(3, strokeColor);
        }
        return gd;
    }

    private class SimpleTextSaver implements TextWatcher {
        private final String key;

        SimpleTextSaver(String key) {
            this.key = key;
        }

        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {
        }

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
        }

        @Override
        public void afterTextChanged(Editable s) {
            if (isBindingUi) return;
            CreditIntelligenceEngine.getPrefs(MainActivity.this).edit()
                    .putString(key, s.toString().trim()).apply();
        }
    }
}
