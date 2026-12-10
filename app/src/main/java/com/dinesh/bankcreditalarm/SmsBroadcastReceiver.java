package com.dinesh.bankcreditalarm;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.telephony.SmsMessage;

public class SmsBroadcastReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;
        if (!"android.provider.Telephony.SMS_RECEIVED".equals(intent.getAction())) {
            return;
        }

        if (!CreditIntelligenceEngine.getPrefs(context).getBoolean(CreditIntelligenceEngine.KEY_MASTER_ON, false)) {
            return;
        }

        Bundle bundle = intent.getExtras();
        if (bundle == null) return;

        final PendingResult pendingResult = goAsync();

        try {
            Object[] pdus = (Object[]) bundle.get("pdus");
            String format = bundle.getString("format");
            if (pdus == null || pdus.length == 0) {
                pendingResult.finish();
                return;
            }

            StringBuilder fullBody = new StringBuilder();
            String sender = "Unknown";

            for (Object pdu : pdus) {
                SmsMessage msg;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    msg = SmsMessage.createFromPdu((byte[]) pdu, format);
                } else {
                    msg = SmsMessage.createFromPdu((byte[]) pdu);
                }

                if (msg != null) {
                    String addr = msg.getOriginatingAddress();
                    if (addr != null && !addr.trim().isEmpty()) {
                        sender = addr.trim();
                    }
                    String bodyPart = msg.getMessageBody();
                    if (bodyPart != null) {
                        fullBody.append(bodyPart);
                    }
                }
            }

            String finalBody = fullBody.toString().replace("\u200B", "").trim();
            if (!finalBody.isEmpty()) {
                AlarmGuardService.processIncomingMessage(context, sender, finalBody, "SMS");
            }
        } catch (Exception e) {
            CreditIntelligenceEngine.setSystemError(context, "SMS Broadcast Error: " + e.getMessage());
        } finally {
            try {
                pendingResult.finish();
            } catch (Exception ignored) {
            }
        }
    }
}
