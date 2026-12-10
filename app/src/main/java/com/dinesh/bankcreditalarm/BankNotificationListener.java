package com.dinesh.bankcreditalarm;

import android.app.Notification;
import android.content.ComponentName;
import android.os.Build;
import android.os.Bundle;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;

public class BankNotificationListener extends NotificationListenerService {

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
            Bundle extras = sbn.getNotification().extras;
            if (extras == null) return;

            CharSequence titleCs = extras.getCharSequence(Notification.EXTRA_TITLE);
            CharSequence bigTitleCs = extras.getCharSequence(Notification.EXTRA_TITLE_BIG);
            CharSequence textCs = extras.getCharSequence(Notification.EXTRA_TEXT);
            CharSequence bigTextCs = extras.getCharSequence(Notification.EXTRA_BIG_TEXT);
            CharSequence subTextCs = extras.getCharSequence(Notification.EXTRA_SUB_TEXT);
            CharSequence[] textLines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES);

            String sender = !TextUtils.isEmpty(bigTitleCs)
                    ? bigTitleCs.toString().replace("\u200B", "").trim()
                    : (!TextUtils.isEmpty(titleCs)
                    ? titleCs.toString().replace("\u200B", "").trim()
                    : sbn.getPackageName());

            StringBuilder bodyBuilder = new StringBuilder();
            appendUnique(bodyBuilder, bigTextCs);
            appendUnique(bodyBuilder, textCs);
            appendUnique(bodyBuilder, subTextCs);

            if (textLines != null) {
                for (CharSequence line : textLines) {
                    appendUnique(bodyBuilder, line);
                }
            }

            String body = bodyBuilder.toString().replace("\u200B", "").trim();
            if (!TextUtils.isEmpty(body)) {
                AlarmGuardService.processIncomingMessage(this, sender, body, "Notification");
            }
        } catch (Exception ignored) {
        }
    }

    private void appendUnique(StringBuilder sb, CharSequence cs) {
        if (cs == null) return;
        String clean = cs.toString().replace("\u200B", "").trim();
        if (!clean.isEmpty() && sb.indexOf(clean) == -1) {
            if (sb.length() > 0) {
                sb.append(" ");
            }
            sb.append(clean);
        }
    }
}
