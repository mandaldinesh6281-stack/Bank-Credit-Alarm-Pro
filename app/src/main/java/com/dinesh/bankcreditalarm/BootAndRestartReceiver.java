package com.dinesh.bankcreditalarm;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import androidx.core.content.ContextCompat;

public class BootAndRestartReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();

        if ("com.dinesh.bankcreditalarm.SNOOZE_TRIGGER".equals(action)) {
            if (CreditIntelligenceEngine.getPrefs(context).getBoolean(CreditIntelligenceEngine.KEY_MASTER_ON, false)) {
                Intent alarmIntent = new Intent(context, AlarmActivity.class);
                alarmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                alarmIntent.putExtra("amount", intent.getDoubleExtra("amount", 0));
                alarmIntent.putExtra("sender", intent.getStringExtra("sender"));
                alarmIntent.putExtra("body", intent.getStringExtra("body"));
                context.startActivity(alarmIntent);
            }
            return;
        }

        // Auto-start after Reboot / Power Off-On / Task Clear ONLY if Master Power Switch is ON
        if (CreditIntelligenceEngine.getPrefs(context).getBoolean(CreditIntelligenceEngine.KEY_MASTER_ON, false)) {
            Intent svc = new Intent(context, AlarmGuardService.class);
            ContextCompat.startForegroundService(context, svc);
        }
    }
}
