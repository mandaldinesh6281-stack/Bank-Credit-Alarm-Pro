package com.dinesh.bankcreditalarm;

import android.app.Notification;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;

public class BankNotificationListener extends NotificationListenerService {
    @Override
    public void onNotificationPosted(StatusBarNotification sbn) {
        if (sbn == null || sbn.getNotification() == null) return;
        if (getPackageName().equals(sbn.getPackageName())) return;
        if (!CreditIntelligenceEngine.getPrefs(this).getBoolean(CreditIntelligenceEngine.KEY_MASTER_ON, false)) {
            return;
        }

        try {
            Bundle extras = sbn.getNotification().extras;
            if (extras == null) return;

            CharSequence titleCs = extras.getCharSequence(Notification.EXTRA_TITLE);
            CharSequence textCs = extras.getCharSequence(Notification.EXTRA_TEXT);
            CharSequence bigTextCs = extras.getCharSequence(Notification.EXTRA_BIG_TEXT);

            String sender = titleCs != null ? titleCs.toString() : sbn.getPackageName();
            String body = !TextUtils.isEmpty(bigTextCs) ? bigTextCs.toString()
                    : (textCs != null ? textCs.toString() : "");

            if (!TextUtils.isEmpty(body)) {
                AlarmGuardService.processIncomingMessage(this, sender, body, "Notification");
            }
        } catch (Exception ignored) {
        }
    }
}
