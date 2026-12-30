package app.kharcha;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** Shows the Kharcha web page from inside the app and lets it read the SMS inbox and payment notifications. */
public class MainActivity extends Activity {
    // Reserved by Google for pages packed inside an app; nothing is fetched from the internet.
    private static final String HOST = "appassets.androidplatform.net";
    private static final String HOME = "https://" + HOST + "/index.html";
    private static final int ASK_SMS = 1;
    private static final int PICK_FILE = 2;
    private static final int SAVE_FILE = 3;

    private WebView web;
    private ValueCallback<Uri[]> picking;
    private String saving;
    private boolean loaded;
    private boolean away; // a file picker or settings page we opened ourselves is in front
    private volatile String mood;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        web = new WebView(this);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setTextZoom(100);

        web.setWebViewClient(new Pages());
        web.setWebChromeClient(new Files());
        web.addJavascriptInterface(new Bridge(), "KharchaAndroid");
        web.loadUrl(HOME);
    }

    @Override
    protected void onResume() {
        super.onResume();
        away = false;
        web.onResume();
        Notices.wake(this);
        if (loaded) js("resume()");
    }

    @Override
    protected void onPause() {
        web.onPause();
        super.onPause();
    }

    /** Changes the home screen icon only once the app is out of sight, because some phones close the app when it changes. */
    @Override
    protected void onStop() {
        super.onStop();
        if (mood != null && !away && picking == null && saving == null && !isChangingConfigurations()) showIcon(mood);
    }

    private void showIcon(String wanted) {
        String[] all = {"Happy", "Calm", "Worried"};
        String on = "worried".equals(wanted) ? "Worried" : "calm".equals(wanted) ? "Calm" : "Happy";
        if (isOn(on)) return;
        switchIcon(on, true); // turn the new one on first, so there is always an icon
        for (String name : all) if (!name.equals(on)) switchIcon(name, false);
    }

    private ComponentName icon(String name) {
        return new ComponentName(this, "app.kharcha.Icon" + name);
    }

    private boolean isOn(String name) {
        int state = getPackageManager().getComponentEnabledSetting(icon(name));
        if (state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT) return "Happy".equals(name);
        return state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
    }

    private void switchIcon(String name, boolean on) {
        getPackageManager().setComponentEnabledSetting(icon(name),
                on ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED : PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP);
    }

    @Override
    protected void onDestroy() {
        web.destroy();
        super.onDestroy();
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        web.evaluateJavascript("!!(window.kharcha&&kharcha.back())", handled -> {
            if (!"true".equals(handled)) moveTaskToBack(true);
        });
    }

    private void js(String call) {
        web.evaluateJavascript("window.kharcha&&kharcha." + call, null);
    }

    private boolean canReadSms() {
        return checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code == ASK_SMS) js("permission(" + canReadSms() + ")");
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        Uri uri = result == RESULT_OK && data != null ? data.getData() : null;
        if (code == PICK_FILE && picking != null) {
            picking.onReceiveValue(uri == null ? null : new Uri[]{uri});
            picking = null;
        } else if (code == SAVE_FILE) {
            boolean ok = false;
            if (uri != null && saving != null) {
                try (OutputStream out = getContentResolver().openOutputStream(uri)) {
                    if (out != null) {
                        out.write(saving.getBytes(StandardCharsets.UTF_8));
                        ok = true;
                    }
                } catch (IOException e) {
                    ok = false;
                }
            }
            saving = null;
            js("saved(" + ok + ")");
        }
    }

    /** What the page may ask the phone to do. */
    private class Bridge {
        @JavascriptInterface
        public String smsStatus() {
            return canReadSms() ? "granted" : "denied";
        }

        @JavascriptInterface
        public void askSms() {
            runOnUiThread(() -> requestPermissions(new String[]{Manifest.permission.READ_SMS}, ASK_SMS));
        }

        @JavascriptInterface
        public void openSettings() {
            runOnUiThread(() -> {
                away = true;
                startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", getPackageName(), null)));
            });
        }

        @JavascriptInterface
        public String noteStatus() {
            return Notices.allowed(MainActivity.this) ? "granted" : "denied";
        }

        /** Opens the phone's own page for notification access; only the user can switch it on. */
        @JavascriptInterface
        public void askNotes() {
            runOnUiThread(() -> {
                away = true;
                if (Build.VERSION.SDK_INT >= 30) {
                    try {
                        startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                                        Notices.self(MainActivity.this).flattenToString()));
                        return;
                    } catch (RuntimeException e) {
                        // this phone has no page for a single app: open the full list instead
                    }
                }
                try {
                    startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
                } catch (RuntimeException e) {
                    away = false;
                }
            });
        }

        @JavascriptInterface
        public void setNotes(boolean on) {
            Notices.turn(MainActivity.this, on);
        }

        @JavascriptInterface
        public String readNotes() {
            return Notices.waiting(MainActivity.this);
        }

        @JavascriptInterface
        public void doneNotes(String last) {
            Notices.done(MainActivity.this, Long.parseLong(last));
        }

        /** happy, calm or worried: which pot the home screen icon should show. */
        @JavascriptInterface
        public void setMood(String name) {
            mood = name;
        }

        /** Inbox messages newer than the given time, oldest first. */
        @JavascriptInterface
        public String readSms(String since) {
            JSONArray list = new JSONArray();
            if (!canReadSms()) return list.toString();
            String[] columns = {"address", "body", "date"};
            try (Cursor c = getContentResolver().query(
                    Uri.parse("content://sms/inbox"), columns, "date > ?", new String[]{since}, "date ASC")) {
                while (c != null && c.moveToNext()) {
                    JSONObject m = new JSONObject();
                    m.put("from", c.isNull(0) ? "" : c.getString(0));
                    m.put("body", c.isNull(1) ? "" : c.getString(1));
                    m.put("date", c.getLong(2));
                    list.put(m);
                }
            } catch (JSONException | RuntimeException e) {
                return "[]";
            }
            return list.toString();
        }

        @JavascriptInterface
        public void saveFile(String name, String text) {
            runOnUiThread(() -> {
                saving = text;
                Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE)
                        .setType(name.endsWith(".csv") ? "text/csv" : "application/json")
                        .putExtra(Intent.EXTRA_TITLE, name);
                try {
                    startActivityForResult(i, SAVE_FILE);
                } catch (ActivityNotFoundException e) {
                    saving = null;
                    js("saved(false)");
                }
            });
        }
    }

    /** Serves the page from the app's own files and blocks everything else. */
    private class Pages extends WebViewClient {
        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            Uri u = request.getUrl();
            String scheme = u.getScheme();
            if ("data".equals(scheme) || "blob".equals(scheme)) return null;
            String path = null;
            if (HOST.equals(u.getHost()) && u.getPath() != null) path = u.getPath().substring(1);
            else if ("fonts.googleapis.com".equals(u.getHost())) path = "fonts.css";
            if (path != null) {
                try {
                    return reply(200, "OK", type(path), getAssets().open(path));
                } catch (IOException e) {
                    // not packed in the app: answered as empty below
                }
            }
            return reply(404, "Not found", "text/plain", new ByteArrayInputStream(new byte[0]));
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            return !HOST.equals(request.getUrl().getHost());
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            loaded = true;
        }

        private WebResourceResponse reply(int code, String reason, String type, InputStream body) {
            WebResourceResponse r = new WebResourceResponse(type, type.startsWith("text/") ? "utf-8" : null, body);
            r.setStatusCodeAndReasonPhrase(code, reason);
            return r;
        }

        private String type(String path) {
            if (path.endsWith(".html")) return "text/html";
            if (path.endsWith(".css")) return "text/css";
            if (path.endsWith(".png")) return "image/png";
            if (path.endsWith(".ttf")) return "font/ttf";
            if (path.endsWith(".webmanifest")) return "application/manifest+json";
            return "application/octet-stream";
        }
    }

    /** Lets "Restore from a file" open the phone's file picker. */
    private class Files extends WebChromeClient {
        @Override
        public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
            if (picking != null) picking.onReceiveValue(null);
            picking = callback;
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
            try {
                startActivityForResult(i, PICK_FILE);
            } catch (ActivityNotFoundException e) {
                picking = null;
                return false;
            }
            return true;
        }
    }
}
