package com.dinesh.bankcreditalarm;

import android.app.KeyguardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import java.io.File;

public class AlarmActivity extends AppCompatActivity {

    private MediaPlayer mediaPlayer;
    private Vibrator vibrator;
    private final Handler durationHandler = new Handler(Looper.getMainLooper());
    private Runnable autoStopRunnable;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        wakeScreenAndBypassLock();

        String amount = getIntent().getStringExtra("amount");
        String sender = getIntent().getStringExtra("sender");
        String body = getIntent().getStringExtra("body");
        if (amount == null) amount = "CREDIT RECEIVED";
        if (sender == null) sender = "Bank Alert";
        if (body == null) body = "Bank credit transaction detected.";

        buildFullScreenAlarmUi(amount, sender, body);
        startLoudAlarmAndVibration();
        scheduleAutoStopIfConfigured();
    }

    private void wakeScreenAndBypassLock() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
            KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
            if (km != null) {
                km.requestDismissKeyguard(this, null);
            }
        }
        getWindow().addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                        | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
                        | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                        | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
        );
    }

    private void buildFullScreenAlarmUi(String amount, String sender, String body) {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setBackgroundColor(Color.parseColor("#7F1D1D"));
        root.setPadding(44, 60, 44, 60);

        TextView badge = new TextView(this);
        badge.setText("BANK CREDIT ALERT");
        badge.setTextColor(Color.parseColor("#FDE047"));
        badge.setTextSize(18f);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setGravity(Gravity.CENTER);
        root.addView(badge);

        TextView amountTv = new TextView(this);
        amountTv.setText("₹ " + amount);
        amountTv.setTextColor(Color.WHITE);
        amountTv.setTextSize(42f);
        amountTv.setTypeface(Typeface.DEFAULT_BOLD);
        amountTv.setGravity(Gravity.CENTER);
        amountTv.setPadding(0, 24, 0, 12);
        root.addView(amountTv);

        TextView senderTv = new TextView(this);
        senderTv.setText("From: " + sender);
        senderTv.setTextColor(Color.parseColor("#FCA5A5"));
        senderTv.setTextSize(16f);
        senderTv.setGravity(Gravity.CENTER);
        root.addView(senderTv);

        TextView bodyBox = new TextView(this);
        bodyBox.setText(body);
        bodyBox.setTextColor(Color.WHITE);
        bodyBox.setTextSize(14f);
        bodyBox.setBackground(makeRoundedBox(Color.parseColor("#991B1B"), 18));
        bodyBox.setPadding(28, 24, 28, 24);
        LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        bodyParams.setMargins(0, 32, 0, 36);
        bodyBox.setLayoutParams(bodyParams);
        root.addView(bodyBox);

        int durMin = CreditIntelligenceEngine.getPrefs(this)
                .getInt(CreditIntelligenceEngine.KEY_ALARM_DURATION_MIN, 0);
        TextView durInfo = new TextView(this);
        durInfo.setText(durMin == 0
                ? "Ring Mode: Unlimited (Until Manually Stopped)"
                : "Ring Mode: Auto-stops after " + durMin + " Minutes");
        durInfo.setTextColor(Color.parseColor("#FDE68A"));
        durInfo.setTextSize(13f);
        durInfo.setGravity(Gravity.CENTER);
        durInfo.setPadding(0, 0, 0, 28);
        root.addView(durInfo);

        // Only Main Confirm & Stop Button (Snooze button permanently removed)
        Button stopBtn = new Button(this);
        stopBtn.setText("TAP TO CONFIRM & STOP ALARM");
        stopBtn.setTextColor(Color.parseColor("#7F1D1D"));
        stopBtn.setTextSize(17f);
        stopBtn.setTypeface(Typeface.DEFAULT_BOLD);
        stopBtn.setBackground(makeRoundedBox(Color.WHITE, 20));
        stopBtn.setPadding(24, 34, 24, 34);
        stopBtn.setOnClickListener(v -> stopAlarmAndClose());
        root.addView(stopBtn);

        setContentView(root);
    }

    private Uri resolveCustomAlarmUri() {
        // 1. First check permanently saved local audio copy (100% immune to Android URI permission loss)
        File localAudio = new File(getFilesDir(), "custom_alarm_sound.audio");
        if (localAudio.exists() && localAudio.length() > 0) {
            return Uri.fromFile(localAudio);
        }

        // 2. Next check saved URI in preferences
        Uri savedUri = CreditIntelligenceEngine.getSelectedRingtoneUri(this);
        if (savedUri != null) {
            return savedUri;
        }

        // 3. Fallback to system alarm tone
        Uri defAlarm = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        return defAlarm != null ? defAlarm : RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
    }

    private void startLoudAlarmAndVibration() {
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                int maxVol = am.getStreamMaxVolume(AudioManager.STREAM_ALARM);
                am.setStreamVolume(AudioManager.STREAM_ALARM, maxVol, 0);
            }

            Uri alarmUri = resolveCustomAlarmUri();
            mediaPlayer = new MediaPlayer();
            mediaPlayer.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build());

            try {
                if ("file".equalsIgnoreCase(alarmUri.getScheme()) && alarmUri.getPath() != null) {
                    mediaPlayer.setDataSource(alarmUri.getPath());
                } else {
                    mediaPlayer.setDataSource(this, alarmUri);
                }
            } catch (Exception primaryEx) {
                Uri fallback = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
                mediaPlayer.reset();
                mediaPlayer.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build());
                mediaPlayer.setDataSource(this, fallback);
            }

            mediaPlayer.setLooping(true);
            mediaPlayer.prepare();
            mediaPlayer.start();
        } catch (Exception e) {
            CreditIntelligenceEngine.setSystemError(this, "Alarm audio error: " + e.getMessage());
        }

        try {
            vibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            if (vibrator != null && vibrator.hasVibrator()) {
                long[] pattern = {0, 800, 400, 800, 400};
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    vibrator.vibrate(VibrationEffect.createWaveform(pattern, 0));
                } else {
                    vibrator.vibrate(pattern, 0);
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void scheduleAutoStopIfConfigured() {
        int durMin = CreditIntelligenceEngine.getPrefs(this)
                .getInt(CreditIntelligenceEngine.KEY_ALARM_DURATION_MIN, 0);
        if (durMin > 0) {
            long delayMs = durMin * 60L * 1000L;
            autoStopRunnable = this::stopAlarmAndClose;
            durationHandler.postDelayed(autoStopRunnable, delayMs);
        }
    }

    private void stopAlarmAndClose() {
        if (autoStopRunnable != null) durationHandler.removeCallbacks(autoStopRunnable);
        if (mediaPlayer != null) {
            try {
                if (mediaPlayer.isPlaying()) mediaPlayer.stop();
                mediaPlayer.release();
            } catch (Exception ignored) {
            }
            mediaPlayer = null;
        }
        if (vibrator != null) {
            try {
                vibrator.cancel();
            } catch (Exception ignored) {
            }
        }
        finish();
    }

    @Override
    protected void onDestroy() {
        stopAlarmAndClose();
        super.onDestroy();
    }

    private GradientDrawable makeRoundedBox(int fillColor, int radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fillColor);
        gd.setCornerRadius(radiusDp);
        return gd;
    }
}
