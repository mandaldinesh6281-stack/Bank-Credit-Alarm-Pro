package com.dinesh.bankcreditalarm;

import android.app.AlarmManager;
import android.app.KeyguardManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.telephony.TelephonyManager;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.util.Locale;

public class AlarmActivity extends AppCompatActivity {

    private MediaPlayer mediaPlayer;
    private Vibrator vibrator;
    private Handler handler = new Handler(Looper.getMainLooper());
    private Runnable durationStopRunnable;
    private Runnable callMonitorRunnable;
    private boolean isPlayingFullVolume = false;
    private int dismissStep = 0;

    private double amount;
    private String sender;
    private String body;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
            KeyguardManager km = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
            if (km != null) {
                km.requestDismissKeyguard(this, null);
            }
        }
        getWindow().addFlags(
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                        | WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
                        | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                        | WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
        );

        amount = getIntent().getDoubleExtra("amount", 0.0);
        sender = getIntent().getStringExtra("sender");
        body = getIntent().getStringExtra("body");
        if (sender == null) sender = "Bank Alert";
        if (body == null) body = "Credit transaction detected.";

        buildUi();
        startSmartAlarmAudioAndVibration();
        scheduleConfiguredRingDuration();
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#991B1B"));
        scroll.setFillViewport(true);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER);
        root.setPadding(48, 64, 48, 64);

        TextView badge = new TextView(this);
        badge.setText("BANK CREDIT ALERT");
        badge.setTextColor(Color.parseColor("#FEF08A"));
        badge.setTextSize(18f);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setGravity(Gravity.CENTER);
        root.addView(badge);

        TextView amountTv = new TextView(this);
        amountTv.setText(String.format(Locale.ENGLISH, "₹ %.2f", amount));
        amountTv.setTextColor(Color.WHITE);
        amountTv.setTextSize(42f);
        amountTv.setTypeface(Typeface.DEFAULT_BOLD);
        amountTv.setGravity(Gravity.CENTER);
        amountTv.setPadding(0, 28, 0, 12);
        root.addView(amountTv);

        TextView senderTv = new TextView(this);
        senderTv.setText("From: " + sender);
        senderTv.setTextColor(Color.parseColor("#FECACA"));
        senderTv.setTextSize(16f);
        senderTv.setGravity(Gravity.CENTER);
        senderTv.setPadding(0, 0, 0, 28);
        root.addView(senderTv);

        TextView bodyBox = new TextView(this);
        bodyBox.setText(body);
        bodyBox.setTextColor(Color.WHITE);
        bodyBox.setTextSize(15f);
        bodyBox.setBackgroundColor(Color.parseColor("#7F1D1D"));
        bodyBox.setPadding(32, 28, 32, 28);
        LinearLayout.LayoutParams boxParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        boxParams.setMargins(0, 0, 0, 48);
        bodyBox.setLayoutParams(boxParams);
        root.addView(bodyBox);

        int durMin = CreditIntelligenceEngine.getPrefs(this)
                .getInt(CreditIntelligenceEngine.KEY_ALARM_DURATION_MIN, 0);
        TextView durInfo = new TextView(this);
        durInfo.setText(durMin == 0
                ? "Ring Mode: Unlimited (Until Manually Stopped)"
                : "Auto-Stop Timer: " + durMin + " Minutes");
        durInfo.setTextColor(Color.parseColor("#FDE68A"));
        durInfo.setTextSize(13f);
        durInfo.setGravity(Gravity.CENTER);
        durInfo.setPadding(0, 0, 0, 32);
        root.addView(durInfo);

        Button dismissBtn = new Button(this);
        dismissBtn.setText("TAP TO CONFIRM & STOP ALARM");
        dismissBtn.setTextColor(Color.parseColor("#991B1B"));
        dismissBtn.setBackgroundColor(Color.WHITE);
        dismissBtn.setTypeface(Typeface.DEFAULT_BOLD);
        dismissBtn.setTextSize(16f);
        dismissBtn.setPadding(32, 36, 32, 36);
        LinearLayout.LayoutParams btnParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        btnParams.setMargins(0, 0, 0, 24);
        dismissBtn.setLayoutParams(btnParams);

        dismissBtn.setOnClickListener(v -> {
            if (dismissStep == 0) {
                dismissStep = 1;
                dismissBtn.setText("TAP AGAIN TO SILENCE NOW");
                dismissBtn.setBackgroundColor(Color.parseColor("#FEF08A"));
            } else {
                stopAllAndFinish();
            }
        });
        root.addView(dismissBtn);

        Button snoozeBtn = new Button(this);
        snoozeBtn.setText("SNOOZE 5 MINUTES");
        snoozeBtn.setTextColor(Color.WHITE);
        snoozeBtn.setBackgroundColor(Color.parseColor("#B91C1C"));
        snoozeBtn.setTextSize(14f);
        snoozeBtn.setPadding(24, 28, 24, 28);
        snoozeBtn.setLayoutParams(btnParams);
        snoozeBtn.setOnClickListener(v -> {
            scheduleSnooze5Min();
            stopAllAndFinish();
        });
        root.addView(snoozeBtn);

        scroll.addView(root);
        setContentView(scroll);
    }

    private boolean isPhoneInCall() {
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am != null) {
                int mode = am.getMode();
                if (mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION) {
                    return true;
                }
            }
            TelephonyManager tm = (TelephonyManager) getSystemService(Context.TELEPHONY_SERVICE);
            if (tm != null && tm.getCallState() != TelephonyManager.CALL_STATE_IDLE) {
                return true;
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private void startSmartAlarmAudioAndVibration() {
        vibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
        if (vibrator != null && vibrator.hasVibrator()) {
            long[] pattern = {0, 800, 400, 800, 400};
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createWaveform(pattern, 0));
            } else {
                vibrator.vibrate(pattern, 0);
            }
        }

        if (isPhoneInCall()) {
            playAlarmAudio(false); // Gentle volume while in active phone call
            callMonitorRunnable = new Runnable() {
                @Override
                public void run() {
                    if (!isPhoneInCall() && !isPlayingFullVolume) {
                        playAlarmAudio(true); // Boost to full speaker volume as soon as call ends
                    } else if (!isPlayingFullVolume) {
                        handler.postDelayed(this, 1500L);
                    }
                }
            };
            handler.postDelayed(callMonitorRunnable, 1500L);
        } else {
            playAlarmAudio(true);
        }
    }

    private void playAlarmAudio(boolean fullVolume) {
        try {
            if (mediaPlayer != null) {
                mediaPlayer.stop();
                mediaPlayer.release();
                mediaPlayer = null;
            }
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            if (am != null && fullVolume) {
                int maxVol = am.getStreamMaxVolume(AudioManager.STREAM_ALARM);
                am.setStreamVolume(AudioManager.STREAM_ALARM, maxVol, 0);
            }
            Uri toneUri = CreditIntelligenceEngine.getSelectedRingtoneUri(this);
            mediaPlayer = new MediaPlayer();
            mediaPlayer.setDataSource(this, toneUri);
            mediaPlayer.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build());
            mediaPlayer.setLooping(true);
            if (!fullVolume) {
                mediaPlayer.setVolume(0.25f, 0.25f);
            } else {
                mediaPlayer.setVolume(1.0f, 1.0f);
                isPlayingFullVolume = true;
            }
            mediaPlayer.prepare();
            mediaPlayer.start();
        } catch (Exception e) {
            try {
                mediaPlayer = MediaPlayer.create(this, android.provider.Settings.System.DEFAULT_ALARM_ALERT_URI);
                if (mediaPlayer != null) {
                    mediaPlayer.setLooping(true);
                    mediaPlayer.start();
                }
            } catch (Exception ignored) {
            }
        }
    }

    private void scheduleConfiguredRingDuration() {
        int durMin = CreditIntelligenceEngine.getPrefs(this)
                .getInt(CreditIntelligenceEngine.KEY_ALARM_DURATION_MIN, 0);
        if (durMin > 0) {
            long delayMs = durMin * 60L * 1000L;
            durationStopRunnable = this::stopAllAndFinish;
            handler.postDelayed(durationStopRunnable, delayMs);
        }
    }

    private void scheduleSnooze5Min() {
        try {
            Intent intent = new Intent(this, BootAndRestartReceiver.class);
            intent.setAction("com.dinesh.bankcreditalarm.SNOOZE_TRIGGER");
            intent.putExtra("amount", amount);
            intent.putExtra("sender", sender);
            intent.putExtra("body", body);
            PendingIntent pi = PendingIntent.getBroadcast(
                    this, 505, intent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            AlarmManager am = (AlarmManager) getSystemService(Context.ALARM_SERVICE);
            if (am != null) {
                am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                        SystemClock.elapsedRealtime() + (5 * 60 * 1000L), pi);
            }
            Toast.makeText(this, "Alarm snoozed for 5 minutes", Toast.LENGTH_SHORT).show();
        } catch (Exception ignored) {
        }
    }

    private void stopAllAndFinish() {
        if (durationStopRunnable != null) handler.removeCallbacks(durationStopRunnable);
        if (callMonitorRunnable != null) handler.removeCallbacks(callMonitorRunnable);
        if (mediaPlayer != null) {
            try {
                mediaPlayer.stop();
                mediaPlayer.release();
            } catch (Exception ignored) {
            }
            mediaPlayer = null;
        }
        if (vibrator != null) {
            vibrator.cancel();
        }
        finish();
    }

    @Override
    protected void onDestroy() {
        stopAllAndFinish();
        super.onDestroy();
    }
}
