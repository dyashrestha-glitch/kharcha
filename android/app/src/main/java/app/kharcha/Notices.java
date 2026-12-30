package app.kharcha;

import android.app.Notification;
import android.content.ComponentName;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.provider.Settings;
import android.provider.Telephony;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.regex.Pattern;

/**
 * Keeps notifications that look like a payment until Kharcha is next opened.
 * Chats, emails, SMS and anything without an amount of money are never kept.
 */
public class Notices extends NotificationListenerService {
    private static final String STORE = "notices";
    private static final int MOST = 300;
    private static final Pattern MONEY = Pattern.compile(
            "(npr|nrs|\\brs|inr|usd|\u0930\u0941|\u0930\u0942|\u0930\u0941\u092a\u0948\u092f\u093e\u0901)\\.?\\s*:?\\s*\\d|\\d\\s*(npr|nrs|rs\\b|rupees)", Pattern.CASE_INSENSITIVE);
    private static final Pattern MOVED = Pattern.compile(
            "debit|credit|withdr|deduct|deposit|paid|payment|received|sent|transfer|purchase|spent|refund|loaded|added|top ?-?up|recharge|transaction|txn",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern CODE = Pattern.compile(
            "(\\botp\\b|one[- ]?time|verification code|passcode)[^.]{0,40}\\d{4,8}|\\d{4,8}[^.]{0,30}(\\botp\\b|verification code|passcode)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern DONE = Pattern.compile("debited|credited|withdrawn|deducted|you have (successfully )?(paid|sent|received)", Pattern.CASE_INSENSITIVE);

    private static volatile boolean connected;

    @Override
    public void onListenerConnected() {
        connected = true;
        try {
            StatusBarNotification[] showing = getActiveNotifications();
            if (showing != null) for (StatusBarNotification n : showing) onNotificationPosted(n);
        } catch (RuntimeException e) {
            // the phone was not ready; new notifications still arrive below
        }
    }

    @Override
    public void onListenerDisconnected() {
        connected = false;
    }

    @Override
    public void onNotificationPosted(StatusBarNotification n) {
        try {
            keep(n);
        } catch (RuntimeException e) {
            // one odd notification must not stop the rest
        }
    }

    private void keep(StatusBarNotification s) {
        SharedPreferences store = store(this);
        long from = store.getLong("from", 0);
        if (from == 0 || s == null || s.isOngoing()) return;
        String app = s.getPackageName();
        if (app.equals(getPackageName()) || app.equals(Telephony.Sms.getDefaultSmsPackage(this))) return;

        Notification n = s.getNotification();
        if ((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0) return;
        Bundle x = n.extras;
        String style = x.getString(Notification.EXTRA_TEMPLATE, "");
        if (style.contains("MessagingStyle") || Notification.CATEGORY_MESSAGE.equals(n.category) && x.containsKey(Notification.EXTRA_MESSAGES)
                || Notification.CATEGORY_EMAIL.equals(n.category) || Notification.CATEGORY_SOCIAL.equals(n.category)) return;

        // the time inside a notification is set by its app and can be missing or wrong; the phone's own is not
        long posted = s.getPostTime();
        if (posted < from) return;
        long when = Math.abs(n.when - posted) < 86400000L ? n.when : posted;
        String title = text(x, Notification.EXTRA_TITLE);
        String body = text(x, Notification.EXTRA_BIG_TEXT);
        String small = text(x, Notification.EXTRA_TEXT);
        if (body.isEmpty()) body = small;
        else if (!small.isEmpty() && !MONEY.matcher(title + " " + body).find()) body = small + ". " + body;
        String all = title.isEmpty() || body.startsWith(title) ? body : title + ". " + body;
        if (!MONEY.matcher(all).find() || !MOVED.matcher(all).find()
                || CODE.matcher(all).find() && !DONE.matcher(all).find()) return;
        add(store, app, name(app), all, when);
    }

    private static String text(Bundle x, String key) {
        CharSequence c = x.getCharSequence(key);
        return c == null ? "" : c.toString().trim();
    }

    private String name(String app) {
        PackageManager p = getPackageManager();
        try {
            return p.getApplicationLabel(p.getApplicationInfo(app, 0)).toString();
        } catch (PackageManager.NameNotFoundException e) {
            return app;
        }
    }

    private static SharedPreferences store(Context c) {
        return c.getSharedPreferences(STORE, Context.MODE_PRIVATE);
    }

    private static JSONArray list(SharedPreferences store) {
        try {
            return new JSONArray(store.getString("list", "[]"));
        } catch (JSONException e) {
            return new JSONArray();
        }
    }

    private static synchronized void add(SharedPreferences store, String app, String from, String body, long when) {
        // apps often post the same notification again; the same words at the same moment are one payment
        String mark = app + "|" + when + "|" + body.hashCode();
        String seen = store.getString("seen", "");
        if (seen.contains(mark + "\n")) return;
        seen += mark + "\n";
        if (seen.length() > 20000) seen = seen.substring(seen.indexOf('\n', 10000) + 1);

        JSONArray old = list(store);
        JSONArray now = new JSONArray();
        long id = store.getLong("id", 0) + 1;
        try {
            for (int i = Math.max(0, old.length() - MOST + 1); i < old.length(); i++) now.put(old.get(i));
            JSONObject m = new JSONObject();
            m.put("n", id);
            m.put("app", app);
            m.put("from", from);
            m.put("body", body);
            m.put("date", when);
            now.put(m);
        } catch (JSONException e) {
            return;
        }
        store.edit().putString("list", now.toString()).putString("seen", seen).putLong("id", id).apply();
    }

    /** Everything waiting to be read by the page, oldest first. */
    static synchronized String waiting(Context c) {
        return list(store(c)).toString();
    }

    /** Forgets what the page has finished reading. */
    static synchronized void done(Context c, long last) {
        SharedPreferences store = store(c);
        JSONArray old = list(store);
        JSONArray left = new JSONArray();
        for (int i = 0; i < old.length(); i++) {
            JSONObject m = old.optJSONObject(i);
            if (m != null && m.optLong("n") > last) left.put(m);
        }
        store.edit().putString("list", left.toString()).apply();
    }

    /** Starts keeping payments from this moment, or stops and forgets everything kept so far. */
    static synchronized void turn(Context c, boolean on) {
        SharedPreferences store = store(c);
        if (!on) store.edit().remove("from").remove("list").remove("seen").apply();
        else if (store.getLong("from", 0) == 0) store.edit().putLong("from", System.currentTimeMillis()).apply();
    }

    static ComponentName self(Context c) {
        return new ComponentName(c, Notices.class);
    }

    static boolean allowed(Context c) {
        String on = Settings.Secure.getString(c.getContentResolver(), "enabled_notification_listeners");
        if (on == null) return false;
        for (String one : on.split(":")) if (self(c).equals(ComponentName.unflattenFromString(one))) return true;
        return false;
    }

    /** Asks the phone to reconnect if it can. If a phone's battery saver stopped it, switching access off and on is the cure. */
    static void wake(Context c) {
        if (!connected && allowed(c)) requestRebind(self(c));
    }
}
