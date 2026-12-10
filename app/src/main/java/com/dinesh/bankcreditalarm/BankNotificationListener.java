package com.dinesh.bankcreditalarm;

import android.app.Notification;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;

public class BankNotificationListener extends NotificationListenerService {

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                requestRebind(new ComponentName(this, BankNotificationListener.class));
            }
        } catch (Exception ignored) {
        }
        return START_STICKY;
    }

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
    }

    @Override
    public void onListenerDisconnected() {
        super.onListenerDisconnected();
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                requestRebind(new ComponentName(this, BankNotificationListener.class));
            }
        } catch (Exception ignored) {
        }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null || sbn.getNotification() == null) return;

        if (getPackageName().equals(sbn.getPackageName())) {
            return;
        }

        if (!CreditIntelligenceEngine.getPrefs(this).getBoolean(CreditIntelligenceEngine.KEY_MASTER_ON, false)) {
            return;
        }

        try {
            Notification notif = sbn.getNotification();
            Bundle extras = notif.extras;

            CharSequence titleCs = extras != null ? extras.getCharSequence(Notification.EXTRA_TITLE) : null;
            CharSequence bigTitleCs = extras != null ? extras.getCharSequence(Notification.EXTRA_TITLE_BIG) : null;
            CharSequence textCs = extras != null ? extras.getCharSequence(Notification.EXTRA_TEXT) : null;
            CharSequence bigTextCs = extras != null ? extras.getCharSequence(Notification.EXTRA_BIG_TEXT) : null;
            CharSequence subTextCs = extras != null ? extras.getCharSequence(Notification.EXTRA_SUB_TEXT) : null;
            CharSequence infoTextCs = extras != null ? extras.getCharSequence(Notification.EXTRA_INFO_TEXT) : null;
            CharSequence summaryTextCs = extras != null ? extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT) : null;
            CharSequence[] textLines = extras != null ? extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES) : null;
            CharSequence tickerCs = notif.tickerText;

            String sender = !TextUtils.isEmpty(bigTitleCs)
                    ? cleanText(bigTitleCs)
                    : (!TextUtils.isEmpty(titleCs)
                    ? cleanText(titleCs)
                    : sbn.getPackageName());

            StringBuilder bodyBuilder = new StringBuilder();
            appendUnique(bodyBuilder, bigTextCs);
            appendUnique(bodyBuilder, textCs);
            appendUnique(bodyBuilder, subTextCs);
            appendUnique(bodyBuilder, infoTextCs);
            appendUnique(bodyBuilder, summaryTextCs);

            if (textLines != null) {
                for (CharSequence line : textLines) {
                    appendUnique(bodyBuilder, line);
                }
            }

            if (bodyBuilder.length() == 0) {
                appendUnique(bodyBuilder, tickerCs);
            }

            String body = cleanText(bodyBuilder.toString());
            if (!TextUtils.isEmpty(body)) {
                AlarmGuardService.processIncomingMessage(this, sender, body, "Notification");
            }
        } catch (Exception e) {
            CreditIntelligenceEngine.setSystemError(this, "Notification Listener Error: " + e.getMessage());
        }
    }

    private String cleanText(CharSequence cs) {
        if (cs == null) return "";
        return cs.toString().replace("\u200B", "").trim();
    }

    private void appendUnique(StringBuilder sb, CharSequence cs) {
        String clean = cleanText(cs);
        if (!clean.isEmpty() && sb.indexOf(clean) == -1) {
            if (sb.length() > 0) {
                sb.append(" ");
            }
            sb.append(clean);
        }
    }
}
