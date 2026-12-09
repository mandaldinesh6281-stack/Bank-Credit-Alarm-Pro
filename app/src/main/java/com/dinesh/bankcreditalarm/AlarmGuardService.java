package com.dinesh.bankcreditalarm;

import android.Manifest;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;

public class AlarmGuardService extends Service {

    private static final String CHANNEL_ID = "BankCreditGuardChannel";
    private static final int NOTIF_ID = 1001;
    private ContentObserver smsObserver;
    private Handler heartbeatHandler;
    private Runnable heartbeatRunnable;

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        startForeground(NOTIF_ID, buildPersistentNotification());
        registerSmsInboxObserver();
        startHeartbeatMonitor();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!CreditIntelligenceEngine.getPrefs(this).getBoolean(CreditIntelligenceEngine.KEY_MASTER_ON, false)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        startForeground(NOTIF_ID, buildPersistentNotification());
        scanLatestInboxSms();
        return START_STICKY;
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        // Guard against "Clear All" from Recent Apps when Master Switch is ON
        if (CreditIntelligenceEngine.getPrefs(this).getBoolean(CreditIntelligenceEngine.KEY_MASTER_ON, false)) {
            scheduleImmediateRestart();
        }
        super.onTaskRemoved(rootIntent);
    }

    @Override
    public void onDestroy() {
        if (smsObserver != null) {
            try {
                getContentResolver().unregisterContentObserver(smsObserver);
            } catch (Exception ignored) {
            }
        }
        if (heartbeatHandler != null && heartbeatRunnable != null) {
            heartbeatHandler.removeCallbacks(heartbeatRunnable);
        }
        if (CreditIntelligenceEngine.getPrefs(this).getBoolean(CreditIntelligenceEngine.KEY_MASTER_ON, false)) {
            scheduleImmediateRestart();
        }
        super.onDestroy();
    }

    private void scheduleImmediateRestart() {
        try {
            Intent restartIntent = new Intent(this, BootAndRestartReceiver.class);
            restartIntent.setAction("com.dinesh.bankcreditalarm.RESTART_SERVICE");
            PendingIntent pi = PendingIntent.getBroadcast(
                    this, 202, restartIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
            );
            AlarmManager am = (AlarmManager) getSystemService(ALARM_SERVICE);
            if (am != null) {
                am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP,
                        SystemClock.elapsedRealtime() + 1000L, pi);
            }
        } catch (Exception ignored) {
        }
    }

    private void registerSmsInboxObserver() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
            CreditIntelligenceEngine.setSystemError(this, "READ_SMS permission missing. Direct Inbox Scanner cannot read messages.");
            return;
        }
        smsObserver = new ContentObserver(new Handler(Looper.getMainLooper())) {
            @Override
            public void onChange(boolean selfChange) {
                super.onChange(selfChange);
                scanLatestInboxSms();
            }
        };
        try {
            getContentResolver().registerContentObserver(Uri.parse("content://sms"), true, smsObserver);
        } catch (Exception e) {
            CreditIntelligenceEngine.setSystemError(this, "Inbox observer error: " + e.getMessage());
        }
    }

    private void startHeartbeatMonitor() {
        heartbeatHandler = new Handler(Looper.getMainLooper());
        heartbeatRunnable = new Runnable() {
            @Override
            public void run() {
                if (CreditIntelligenceEngine.getPrefs(AlarmGuardService.this)
                        .getBoolean(CreditIntelligenceEngine.KEY_MASTER_ON, false)) {
                    scanLatestInboxSms();
                    heartbeatHandler.postDelayed(this, 8000L);
                }
            }
        };
        heartbeatHandler.postDelayed(heartbeatRunnable, 8000L);
    }

    private void scanLatestInboxSms() {
        if (!CreditIntelligenceEngine.getPrefs(this).getBoolean(CreditIntelligenceEngine.KEY_MASTER_ON, false)) {
            return;
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
            return;
        }
        Cursor cursor = null;
        try {
            cursor = getContentResolver().query(
                    Uri.parse("content://sms/inbox"),
                    new String[]{"_id", "address", "body", "date"},
                    null, null, "date DESC LIMIT 1"
            );
            if (cursor != null && cursor.moveToFirst()) {
                long id = cursor.getLong(0);
                String address = cursor.getString(1);
                String body = cursor.getString(2);
                long date = cursor.getLong(3);

                long lastId = CreditIntelligenceEngine.getPrefs(this)
                        .getLong(CreditIntelligenceEngine.KEY_LAST_PROCESSED_ID, -1L);
                if (lastId == -1L) {
                    CreditIntelligenceEngine.getPrefs(this).edit()
                            .putLong(CreditIntelligenceEngine.KEY_LAST_PROCESSED_ID, id).apply();
                    return;
                }
                if (id > lastId && (System.currentTimeMillis() - date) < 120000L) {
                    CreditIntelligenceEngine.getPrefs(this).edit()
                            .putLong(CreditIntelligenceEngine.KEY_LAST_PROCESSED_ID, id).apply();
                    processIncomingMessage(this, address, body, "Direct Inbox");
                }
            }
        } catch (Exception e) {
            CreditIntelligenceEngine.setSystemError(this, "Failed reading SMS database: " + e.getMessage());
        } finally {
            if (cursor != null) cursor.close();
        }
    }

    public static void processIncomingMessage(Context ctx, String sender, String body, String source) {
        if (body == null || body.trim().isEmpty()) return;
        if (!CreditIntelligenceEngine.getPrefs(ctx).getBoolean(CreditIntelligenceEngine.KEY_MASTER_ON, false)) {
            return;
        }

        // Prevent duplicate processing across Broadcast, Inbox & Notification
        if (CreditIntelligenceEngine.isDuplicateAndMark(ctx, sender, body)) {
            return;
        }

        CreditIntelligenceEngine.EvaluationResult res =
                CreditIntelligenceEngine.evaluateMessage(ctx, sender, body);

        CreditIntelligenceEngine.addScanLog(ctx, sender + " [" + source + "]", body, res);

        Intent uiRefresh = new Intent("com.dinesh.bankcreditalarm.REFRESH_LOGS");
        uiRefresh.setPackage(ctx.getPackageName());
        ctx.sendBroadcast(uiRefresh);

        if (res.matched) {
            triggerFullScreenAlarm(ctx, res.amount, sender, body);
        }
    }

    public static void triggerFullScreenAlarm(Context ctx, double amount, String sender, String body) {
        Intent alarmIntent = new Intent(ctx, AlarmActivity.class);
        alarmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        alarmIntent.putExtra("amount", amount);
        alarmIntent.putExtra("sender", sender);
        alarmIntent.putExtra("body", body);

        try {
            ctx.startActivity(alarmIntent);
        } catch (Exception ignored) {
        }

        // High-priority full-screen notification backup for locked screens
        NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null) {
            String alertChannel = "BankCreditAlarmTrigger";
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel ch = new NotificationChannel(
                        alertChannel, "Bank Credit Alert", NotificationManager.IMPORTANCE_HIGH);
                ch.setBypassDnd(true);
                nm.createNotificationChannel(ch);
            }
            PendingIntent fullPi = PendingIntent.getActivity(
                    ctx, 999, alarmIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

            Notification notif = new NotificationCompat.Builder(ctx, alertChannel)
                    .setSmallIcon(R.drawable.ic_app_logo)
                    .setContentTitle("CREDIT ALERT: ₹" + String.format("%.2f", amount))
                    .setContentText("From: " + sender)
                    .setPriority(NotificationCompat.PRIORITY_MAX)
                    .setCategory(NotificationCompat.CATEGORY_ALARM)
                    .setFullScreenIntent(fullPi, true)
                    .setAutoCancel(true)
                    .build();
            nm.notify(999, notif);
        }
    }

    private Notification buildPersistentNotification() {
        Intent openIntent = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(
                this, 0, openIntent, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        return new NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_app_logo)
                .setContentTitle("Bank Credit Guard is ACTIVE")
                .setContentText("Monitoring SMS & notifications in real time")
                .setOngoing(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setContentIntent(pi)
                .build();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "Background Protection Service", NotificationManager.IMPORTANCE_LOW);
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) {
                manager.createNotificationChannel(channel);
            }
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
