package com.dinesh.bankcreditalarm;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.Uri;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class CreditIntelligenceEngine {

    private static final String PREF_NAME = "BankCreditAlarmPrefs";

    // Keys
    public static final String KEY_MASTER_ON = "master_on";
    public static final String KEY_MODE_24_7 = "mode_24_7";
    public static final String KEY_MODE_SCHEDULE = "mode_schedule";
    public static final String KEY_SCHED_START = "sched_start";
    public static final String KEY_SCHED_END = "sched_end";
    public static final String KEY_MIN_AMOUNT = "min_amount";
    public static final String KEY_MAX_AMOUNT = "max_amount";
    public static final String KEY_SAMPLE_PATTERN = "sample_pattern";
    public static final String KEY_RINGTONE_URI = "ringtone_uri";
    public static final String KEY_RINGTONE_NAME = "ringtone_name";
    public static final String KEY_ALARM_DURATION_MIN = "alarm_duration_min"; // 5, 10, 15, or 0 for Unlimited
    public static final String KEY_SCAN_LOGS = "scan_logs_json";
    public static final String KEY_LAST_PROCESSED_ID = "last_processed_sms_id";
    public static final String KEY_LAST_ALERT_HASH = "last_alert_hash";
    public static final String KEY_LAST_ALERT_TIME = "last_alert_time";
    public static final String KEY_SYSTEM_ERROR = "system_error_msg";

    public static SharedPreferences getPrefs(Context ctx) {
        return ctx.getApplicationContext().getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE);
    }

    public static class ScanLogItem {
        public String id;
        public String sender;
        public String body;
        public String timestamp;
        public boolean matched;
        public String reason;
        public String highlightToken;
        public double detectedAmount;
    }

    public static class EvaluationResult {
        public boolean matched;
        public double amount;
        public String reason;
        public String highlightToken;

        public EvaluationResult(boolean matched, double amount, String reason, String highlightToken) {
            this.matched = matched;
            this.amount = amount;
            this.reason = reason;
            this.highlightToken = highlightToken;
        }
    }

    // Check if schedule / mode allows alarming right now using live Calendar
    public static String checkActiveScheduleStatus(Context ctx) {
        SharedPreferences p = getPrefs(ctx);
        if (!p.getBoolean(KEY_MASTER_ON, false)) {
            return "Master Power Switch is OFF";
        }
        boolean is247 = p.getBoolean(KEY_MODE_24_7, true);
        boolean isSched = p.getBoolean(KEY_MODE_SCHEDULE, false);

        if (is247) {
            return "ACTIVE";
        }
        if (isSched) {
            long start = p.getLong(KEY_SCHED_START, 0L);
            long end = p.getLong(KEY_SCHED_END, 0L);
            if (start == 0L || end == 0L) {
                return "Schedule Mode ON, but Start/End Date & Time not set";
            }
            if (end < start) {
                return "Invalid Schedule: End time is earlier than Start time";
            }
            long now = Calendar.getInstance().getTimeInMillis();
            if (now < start) {
                return "Outside Schedule Window (Starts at " + formatDateTime(start) + ")";
            }
            if (now > end) {
                return "Outside Schedule Window (Ended at " + formatDateTime(end) + ")";
            }
            return "ACTIVE";
        }
        return "Both 24/7 Mode and Schedule Mode are OFF";
    }

    public static String formatDateTime(long millis) {
        if (millis <= 0L) return "Not Set (0)";
        SimpleDateFormat sdf = new SimpleDateFormat("dd MMM yyyy, hh:mm a", Locale.ENGLISH);
        return sdf.format(new Date(millis));
    }

    // Core AI-Grade Intent & Financial Context Parser
    public static EvaluationResult evaluateMessage(Context ctx, String sender, String rawBody) {
        if (rawBody == null || rawBody.trim().isEmpty()) {
            return new EvaluationResult(false, 0, "Empty message body", "");
        }

        String body = rawBody.trim();
        // Normalize punctuation while keeping decimal dots and structure
        String lower = body.toLowerCase(Locale.ENGLISH);
        String cleanForWords = lower.replaceAll("[,;/\\-_|()\\[\\]:]+", " ").replaceAll("\\s+", " ").trim();

        // 1. Anti-Promotional / Loan / Offer Trap Check
        String[] promoKeywords = {
                "pre-approved", "pre approved", "eligible for", "loan up to", "apply now",
                "reward points", "voucher", "cashback up to", "win ", "congratulations",
                "special offer", "limited period", "click here", "kyc update", "expire"
        };
        for (String promo : promoKeywords) {
            if (cleanForWords.contains(promo)) {
                return new EvaluationResult(false, 0, "Promotional / Offer / Spam trap detected ('" + promo + "')", promo);
            }
        }

        // 2. Failed / Reversed / Hold / Pending Trap Check
        String[] failedKeywords = {
                "failed", "unsuccessful", "reversed", "declined", "bounced",
                "cancelled", "canceled", "on hold", "lien", "pending", "rejected"
        };
        for (String fail : failedKeywords) {
            if (cleanForWords.contains(fail)) {
                return new EvaluationResult(false, 0, "Transaction did not succeed ('" + fail + "')", fail);
            }
        }

        // 3. Strict Debit / Outflow Detection (Must reject if money went OUT)
        String[] debitKeywords = {
                "debited", "debit of", "withdrawn", "withdrawal", "paid to", "sent to",
                "spent", "purchase", "transferred to", "autopay", "emi deducted", "deducted"
        };
        for (String debit : debitKeywords) {
            if (cleanForWords.contains(debit)) {
                return new EvaluationResult(false, 0, "Debit / Outflow transaction detected ('" + debit + "')", debit);
            }
        }

        // 4. Positive Credit Intent Verification
        String[] creditKeywords = {
                "credited", "credit", "received", "deposited", "added to your",
                "transfer of", "neft cr", "imps cr", "rtgs cr", "upi cr"
        };
        String matchedIntentWord = null;
        for (String cred : creditKeywords) {
            if (cleanForWords.contains(cred)) {
                matchedIntentWord = cred;
                break;
            }
        }
        if (matchedIntentWord == null) {
            return new EvaluationResult(false, 0, "No valid credit/deposit intent found", "");
        }

        // 5. Intelligent Currency Proximity & Avl Bal Exclusion Extractor
        // Strip out Available Balance clauses first so Avl Bal is NEVER mistaken as credited amount
        String withoutAvlBal = lower.replaceAll(
                "(?i)(avl\\.?\\s*bal(?:ance)?|available\\s*bal(?:ance)?|clear\\s*bal(?:ance)?|total\\s*bal(?:ance)?|closing\\s*bal(?:ance)?|bal\\s*is|bal:)\\s*(rs\\.?|inr|₹)?\\s*[0-9,]+(\\.[0-9]{1,2})?",
                " [BAL_IGNORED] "
        );

        // Also strip out Reference / UTR / Account / Card numbers
        String withoutRefs = withoutAvlBal.replaceAll(
                "(?i)(ref\\s*no\\.?|utr|txn\\s*id|a/c|ac\\s*no|account|card|xx+|\\*\\*+)\\s*[:\\-]?\\s*[a-z0-9x*]+",
                " [REF_IGNORED] "
        );

        // Extract candidate currency amounts (with Rs/INR/₹ or adjacent to credit keywords)
        Double extractedAmount = extractPrimaryCreditAmount(withoutRefs);
        if (extractedAmount == null || extractedAmount <= 0) {
            return new EvaluationResult(false, 0, "Could not isolate a valid credited amount (Avl Bal / Ref numbers excluded)", matchedIntentWord);
        }

        // 6. Mandatory Min - Max Amount Range Verification
        SharedPreferences prefs = getPrefs(ctx);
        double minAmt = Double.parseDouble(prefs.getString(KEY_MIN_AMOUNT, "20000"));
        double maxAmt = Double.parseDouble(prefs.getString(KEY_MAX_AMOUNT, "100000"));

        if (extractedAmount < minAmt) {
            return new EvaluationResult(false, extractedAmount,
                    String.format(Locale.ENGLISH, "Amount ₹%.2f is BELOW minimum limit (₹%.0f)", extractedAmount, minAmt),
                    String.format(Locale.ENGLISH, "₹%.2f", extractedAmount));
        }
        if (extractedAmount > maxAmt) {
            return new EvaluationResult(false, extractedAmount,
                    String.format(Locale.ENGLISH, "Amount ₹%.2f exceeds maximum limit (₹%.0f)", extractedAmount, maxAmt),
                    String.format(Locale.ENGLISH, "₹%.2f", extractedAmount));
        }

        // 7. Optional Sample Context Verification (Matches bank/credit structure without rigid copy-paste)
        String sample = prefs.getString(KEY_SAMPLE_PATTERN, "").trim();
        String sampleNote = "General Bank/UPI Credit";
        if (!sample.isEmpty()) {
            boolean hasAccountRef = cleanForWords.contains("a c") || cleanForWords.contains("account")
                    || cleanForWords.contains("credited") || cleanForWords.contains("upi")
                    || cleanForWords.contains("neft") || cleanForWords.contains("imps");
            if (!hasAccountRef) {
                return new EvaluationResult(false, extractedAmount,
                        "Does not match banking/account credit structure", matchedIntentWord);
            }
            sampleNote = "Matches Bank/Sample Credit Intent";
        }

        // 8. Active Mode / Schedule Window Verification
        String scheduleStatus = checkActiveScheduleStatus(ctx);
        if (!"ACTIVE".equals(scheduleStatus)) {
            return new EvaluationResult(false, extractedAmount,
                    "Valid Credit ₹" + String.format(Locale.ENGLISH, "%.2f", extractedAmount) + ", but blocked: " + scheduleStatus,
                    matchedIntentWord);
        }

        String successReason = String.format(Locale.ENGLISH,
                "MATCHED: ₹%.2f credited ('%s' | %s | Limit ₹%.0f–₹%.0f)",
                extractedAmount, matchedIntentWord, sampleNote, minAmt, maxAmt);
        String token = String.format(Locale.ENGLISH, "₹%.2f (%s)", extractedAmount, matchedIntentWord);
        return new EvaluationResult(true, extractedAmount, successReason, token);
    }

    private static Double extractPrimaryCreditAmount(String sanitizedText) {
        // Priority 1: Explicit currency prefix (Rs. 25,000.00 / INR 25000 / ₹25,000)
        Pattern currencyPrefix = Pattern.compile("(?i)(?:rs\\.?|inr|₹)\\s*([0-9]{1,3}(?:,[0-9]{2,3})*(?:\\.[0-9]{1,2})?|[0-9]+(?:\\.[0-9]{1,2})?)");
        Matcher m1 = currencyPrefix.matcher(sanitizedText);
        if (m1.find()) {
            return parseCleanNumber(m1.group(1));
        }

        // Priority 2: Amount directly followed by "/-" or "credited" or preceded by "credited by / transfer of / received"
        Pattern contextAmount = Pattern.compile("(?i)(?:credited\\s+(?:by|with)?|transfer\\s+of|received|deposited)\\s*(?:rs\\.?|inr|₹)?\\s*([0-9]{1,3}(?:,[0-9]{2,3})*(?:\\.[0-9]{1,2})?|[0-9]+(?:\\.[0-9]{1,2})?)");
        Matcher m2 = contextAmount.matcher(sanitizedText);
        if (m2.find()) {
            return parseCleanNumber(m2.group(1));
        }

        // Priority 3: Number with "/-" suffix (e.g., 25,000/-)
        Pattern slashDash = Pattern.compile("([0-9]{1,3}(?:,[0-9]{2,3})*(?:\\.[0-9]{1,2})?|[0-9]+(?:\\.[0-9]{1,2})?)\\s*/-");
        Matcher m3 = slashDash.matcher(sanitizedText);
        if (m3.find()) {
            return parseCleanNumber(m3.group(1));
        }

        return null;
    }

    private static Double parseCleanNumber(String rawNum) {
        if (rawNum == null) return null;
        try {
            String cleaned = rawNum.replace(",", "").trim();
            return Double.parseDouble(cleaned);
        } catch (Exception e) {
            return null;
        }
    }

    // Deduplication check so SMS Broadcast + Inbox Observer + Notification Listener never double-trigger
    public static synchronized boolean isDuplicateAndMark(Context ctx, String sender, String body) {
        SharedPreferences p = getPrefs(ctx);
        String normalized = (sender == null ? "" : sender.trim()) + "|" + body.replaceAll("\\s+", " ").trim();
        int hash = normalized.hashCode();
        int lastHash = p.getInt(KEY_LAST_ALERT_HASH, 0);
        long lastTime = p.getLong(KEY_LAST_ALERT_TIME, 0L);
        long now = System.currentTimeMillis();

        if (hash == lastHash && (now - lastTime) < 15000L) {
            return true;
        }
        p.edit().putInt(KEY_LAST_ALERT_HASH, hash).putLong(KEY_LAST_ALERT_TIME, now).apply();
        return false;
    }

    // Save Scan Log (Keeps up to 50 latest items)
    public static synchronized void addScanLog(Context ctx, String sender, String body, EvaluationResult res) {
        try {
            SharedPreferences p = getPrefs(ctx);
            JSONArray arr = new JSONArray(p.getString(KEY_SCAN_LOGS, "[]"));
            JSONObject obj = new JSONObject();
            obj.put("id", String.valueOf(System.currentTimeMillis()) + "_" + (int) (Math.random() * 1000));
            obj.put("sender", TextUtils.isEmpty(sender) ? "Unknown Sender" : sender);
            obj.put("body", body);
            obj.put("timestamp", formatDateTime(System.currentTimeMillis()));
            obj.put("matched", res.matched);
            obj.put("reason", res.reason);
            obj.put("highlightToken", res.highlightToken == null ? "" : res.highlightToken);
            obj.put("detectedAmount", res.amount);

            JSONArray updated = new JSONArray();
            updated.put(obj);
            for (int i = 0; i < Math.min(arr.length(), 49); i++) {
                updated.put(arr.getJSONObject(i));
            }
            p.edit().putString(KEY_SCAN_LOGS, updated.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    public static synchronized List<ScanLogItem> getScanLogs(Context ctx) {
        List<ScanLogItem> list = new ArrayList<>();
        try {
            SharedPreferences p = getPrefs(ctx);
            JSONArray arr = new JSONArray(p.getString(KEY_SCAN_LOGS, "[]"));
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                ScanLogItem item = new ScanLogItem();
                item.id = o.optString("id");
                item.sender = o.optString("sender");
                item.body = o.optString("body");
                item.timestamp = o.optString("timestamp");
                item.matched = o.optBoolean("matched");
                item.reason = o.optString("reason");
                item.highlightToken = o.optString("highlightToken");
                item.detectedAmount = o.optDouble("detectedAmount", 0);
                list.add(item);
            }
        } catch (Exception ignored) {
        }
        return list;
    }

    public static synchronized void deleteSingleLog(Context ctx, String id) {
        try {
            SharedPreferences p = getPrefs(ctx);
            JSONArray arr = new JSONArray(p.getString(KEY_SCAN_LOGS, "[]"));
            JSONArray updated = new JSONArray();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                if (!id.equals(o.optString("id"))) {
                    updated.put(o);
                }
            }
            p.edit().putString(KEY_SCAN_LOGS, updated.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    public static synchronized void clearAllLogs(Context ctx) {
        getPrefs(ctx).edit().putString(KEY_SCAN_LOGS, "[]").apply();
    }

    public static void setSystemError(Context ctx, String err) {
        getPrefs(ctx).edit().putString(KEY_SYSTEM_ERROR, err == null ? "" : err).apply();
    }

    public static String getSystemError(Context ctx) {
        return getPrefs(ctx).getString(KEY_SYSTEM_ERROR, "");
    }

    public static Uri getSelectedRingtoneUri(Context ctx) {
        String s = getPrefs(ctx).getString(KEY_RINGTONE_URI, "");
        if (TextUtils.isEmpty(s)) {
            return android.provider.Settings.System.DEFAULT_ALARM_ALERT_URI;
        }
        return Uri.parse(s);
    }
}
