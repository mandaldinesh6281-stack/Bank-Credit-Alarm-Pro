package com.dinesh.bankcreditalarm;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.telephony.SmsMessage;

public class SmsBroadcastReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !"android.provider.Telephony.SMS_RECEIVED".equals(intent.getAction())) {
            return;
        }
        if (!CreditIntelligenceEngine.getPrefs(context).getBoolean(CreditIntelligenceEngine.KEY_MASTER_ON, false)) {
            return;
        }

        Bundle bundle = intent.getExtras();
        if (bundle == null) return;

        try {
            Object[] pdus = (Object[]) bundle.get("pdus");
            String format = bundle.getString("format");
            if (pdus == null || pdus.length == 0) return;

            StringBuilder fullBody = new StringBuilder();
            String sender = "Unknown";
            for (Object pdu : pdus) {
                SmsMessage msg = SmsMessage.createFromPdu((byte[]) pdu, format);
                if (msg != null) {
                    if (msg.getOriginatingAddress() != null) {
                        sender = msg.getOriginatingAddress();
                    }
                    if (msg.getMessageBody() != null) {
                        fullBody.append(msg.getMessageBody());
                    }
                }
            }
            AlarmGuardService.processIncomingMessage(context, sender, fullBody.toString(), "SMS Broadcast");
        } catch (Exception e) {
            CreditIntelligenceEngine.setSystemError(context, "SMS Broadcast read issue: " + e.getMessage());
        }
    }
}
