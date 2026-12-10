package com.dinesh.bankcreditalarm;

import android.app.KeyguardManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import java.io.File;
import java.io.FileInputStream;

public class AlarmActivity extends AppCompatActivity {

    private MediaPlayer mediaPlayer;
    private Vibrator vibrator;
    private PowerManager.WakeLock wakeLock;
    private final Handler durationHandler = new Handler(Looper.getMainLooper());
    private final Handler flashHandler = new Handler(Looper.getMainLooper());
    private Runnable autoStopRunnable;
    private Runnable flashBlinkRunnable;

    private CameraManager cameraManager;
    private String backCameraId;
    private boolean isTorchOn = false;
    private boolean isAlarmActive = true;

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

        // Clean invisible simulator marker if present
        body = body.replaceAll("\u200B\\d+$", "");

        buildFullScreenAlarmUi(amount, sender, body);
        startLoudAlarmAndVibration();
        startCameraFlashBlinkIfEnabled();
        scheduleAutoStopIfConfigured();
    }

    private void wakeScreenAndBypassLock() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null) {
                wakeLock = pm.newWakeLock(
                        PowerManager.PARTIAL_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP,
                        "BankCreditAlarm:AlarmWakeLock");
                wakeLock.acquire(15 * 60 * 1000L);
            }
        } catch (Exception ignored) {
        }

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
        root.setPadding(40, 32, 40, 32);

        TextView badge = new TextView(this);
        badge.setText("BANK CREDIT ALERT");
        badge.setTextColor(Color.parseColor("#FDE047"));
        badge.setTextSize(17f);
        badge.setTypeface(Typeface.DEFAULT_BOLD);
        badge.setGravity(Gravity.CENTER);
        root.addView(badge);

        TextView amountTv = new TextView(this);
        amountTv.setText("\u20B9 " + amount);
        amountTv.setTextColor(Color.WHITE);
        amountTv.setTextSize(30f);
        amountTv.setTypeface(Typeface.DEFAULT_BOLD);
        amountTv.setGravity(Gravity.CENTER);
        amountTv.setPadding(0, 10, 0, 4);
        root.addView(amountTv);

        TextView senderTv = new TextView(this);
        senderTv.setText("From: " + sender);
        senderTv.setTextColor(Color.parseColor("#FECACA"));
        senderTv.setTextSize(15f);
        senderTv.setGravity(Gravity.CENTER);
        senderTv.setPadding(0, 0, 0, 12);
        root.addView(senderTv);

        int maxScrollHeightPx = (int) (getResources().getDisplayMetrics().heightPixels * 0.30f);

        ScrollView bodyScrollView = new ScrollView(this) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                int clampedHeightSpec = MeasureSpec.makeMeasureSpec(maxScrollHeightPx, MeasureSpec.AT_MOST);
                super.onMeasure(widthMeasureSpec, clampedHeightSpec);
            }
        };
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        scrollParams.setMargins(0, 4, 0, 14);
        bodyScrollView.setLayoutParams(scrollParams);
        bodyScrollView.setFillViewport(false);

        TextView bodyBox = new TextView(this);
        bodyBox.setText(body);
        bodyBox.setTextColor(Color.WHITE);
        bodyBox.setTextSize(13.5f);
        bodyBox.setBackground(makeRoundedBox(Color.parseColor("#991B1B"), 20));
        bodyBox.setPadding(22, 16, 22, 16);
        bodyBox.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        bodyScrollView.addView(bodyBox);
        root.addView(bodyScrollView);

        Button stopBtn = new Button(this);
        stopBtn.setText("TAP TO CONFIRM & STOP ALARM");
        stopBtn.setTextColor(Color.parseColor("#7F1D1D"));
        stopBtn.setTextSize(16f);
        stopBtn.setTypeface(Typeface.DEFAULT_BOLD);
        stopBtn.setBackground(makeRoundedBox(Color.WHITE, 20));
        stopBtn.setPadding(24, 24, 24, 24);
        LinearLayout.LayoutParams btnParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnParams.setMargins(0, 4, 0, 12);
        stopBtn.setLayoutParams(btnParams);
        stopBtn.setOnClickListener(v -> stopAlarmAndClose());
        root.addView(stopBtn);

        int durMin = CreditIntelligenceEngine.getPrefs(this)
                .getInt(CreditIntelligenceEngine.KEY_ALARM_DURATION_MIN, 0);
        TextView durInfo = new TextView(this);
        durInfo.setText(durMin == 0
                ? "Ring Mode: Unlimited (Until Manually Stopped)"
                : "Ring Mode: Auto-stops after " + durMin + " Minutes");
        durInfo.setTextColor(Color.parseColor("#FDE68A"));
        durInfo.setTextSize(12.5f);
        durInfo.setGravity(Gravity.CENTER);
        durInfo.setPadding(0, 2, 0, 0);
        root.addView(durInfo);

        setContentView(root);
    }

    private void startCameraFlashBlinkIfEnabled() {
        boolean flashEnabled = CreditIntelligenceEngine.getPrefs(this)
                .getBoolean(MainActivity.KEY_FLASH_BLINK_ON, true);
        if (!flashEnabled) return;
        if (!getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)) {
            return;
        }

        try {
            cameraManager = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
            if (cameraManager != null) {
                for (String id : cameraManager.getCameraIdList()) {
                    CameraCharacteristics chars = cameraManager.getCameraCharacteristics(id);
                    Boolean hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                    Integer lensFacing = chars.get(CameraCharacteristics.LENS_FACING);
                    if (Boolean.TRUE.equals(hasFlash) && lensFacing != null
                            && lensFacing == CameraCharacteristics.LENS_FACING_BACK) {
                        backCameraId = id;
                        break;
                    }
                }

                if (backCameraId == null) {
                    for (String id : cameraManager.getCameraIdList()) {
                        CameraCharacteristics chars = cameraManager.getCameraCharacteristics(id);
                        Boolean hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE);
                        if (Boolean.TRUE.equals(hasFlash)) {
                            backCameraId = id;
                            break;
                        }
                    }
                }

                if (backCameraId != null) {
                    flashBlinkRunnable = new Runnable() {
                        @Override
                        public void run() {
                            if (!isAlarmActive) return;
                            try {
                                isTorchOn = !isTorchOn;
                                cameraManager.setTorchMode(backCameraId, isTorchOn);
                            } catch (Exception ignored) {
                            }
                            flashHandler.postDelayed(this, 250L);
                        }
                    };
                    flashHandler.post(flashBlinkRunnable);
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void stopCameraFlash() {
        if (flashBlinkRunnable != null) {
            flashHandler.removeCallbacks(flashBlinkRunnable);
        }
        try {
            if (cameraManager != null && backCameraId != null) {
                cameraManager.setTorchMode(backCameraId, false);
            }
        } catch (Exception ignored) {
        }
        isTorchOn = false;
    }

    private File findSavedAudioFile() {
        File[] existingFiles = getFilesDir().listFiles();
        if (existingFiles != null) {
            for (File f : existingFiles) {
                if (f.getName().startsWith("saved_alarm_") || (f.getName().endsWith(".mp3")
                        && f.length() > 512)) {
                    return f;
                }
            }
        }
        return null;
    }

    private void startLoudAlarmAndVibration() {
        try {
            AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            AudioAttributes alarmAttrs = new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build();

            if (am != null) {
                int maxVol = am.getStreamMaxVolume(AudioManager.STREAM_ALARM);
                am.setStreamVolume(AudioManager.STREAM_ALARM, maxVol, 0);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    AudioFocusRequest focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                            .setAudioAttributes(alarmAttrs)
                            .build();
                    am.requestAudioFocus(focusRequest);
                }
            }

            mediaPlayer = new MediaPlayer();
            mediaPlayer.setAudioAttributes(alarmAttrs);
            mediaPlayer.setWakeMode(getApplicationContext(), PowerManager.PARTIAL_WAKE_LOCK);

            boolean sourceSet = false;
            File savedFile = findSavedAudioFile();
            if (savedFile != null && savedFile.exists()) {
                try (FileInputStream fis = new FileInputStream(savedFile)) {
                    mediaPlayer.setDataSource(fis.getFD());
                    sourceSet = true;
                } catch (Exception ignored) {
                }
            }

            if (!sourceSet) {
                Uri savedUri = CreditIntelligenceEngine.getSelectedRingtoneUri(this);
                try {
                    mediaPlayer.setDataSource(this, savedUri);
                    sourceSet = true;
                } catch (Exception ignored) {
                }
            }

            if (!sourceSet) {
                Uri defAlarm = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
                if (defAlarm == null) defAlarm = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
                mediaPlayer.reset();
                mediaPlayer.setAudioAttributes(alarmAttrs);
                mediaPlayer.setDataSource(this, defAlarm);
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
        isAlarmActive = false;
        stopCameraFlash();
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
        if (wakeLock != null && wakeLock.isHeld()) {
            try {
                wakeLock.release();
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
