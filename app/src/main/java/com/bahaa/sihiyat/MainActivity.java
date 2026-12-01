package com.bahaa.sihiyat;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.content.ContentValues;
import android.os.Build;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.Settings;
import org.json.JSONObject;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

public class MainActivity extends Activity {
    private WebView web;
    private WebView pdfView; // kept alive while printing
    private ValueCallback<Uri[]> fileCb;
    private static final int PICK = 77;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        web = new WebView(this);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setTextZoom(100);
        web.addJavascriptInterface(new Bridge(), "Android");
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if ("file".equals(u.getScheme())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) {}
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                try { startActivityForResult(Intent.createChooser(i, "اختر ملف النسخة"), PICK); }
                catch (Exception e) { fileCb = null; return false; }
                return true;
            }
        });
        web.loadUrl("file:///android_asset/index.html");
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        if (req == PICK && fileCb != null) {
            Uri[] r = null;
            if (res == RESULT_OK && data != null && data.getData() != null) r = new Uri[]{data.getData()};
            fileCb.onReceiveValue(r);
            fileCb = null;
            return;
        }
        super.onActivityResult(req, res, data);
    }

    @Override public void onBackPressed() {
        web.evaluateJavascript("window.goBack ? goBack() : false", v -> {
            if (!"true".equals(v)) MainActivity.super.onBackPressed();
        });
    }

    // ---------- storage ----------
    private File dataFile() { return new File(getFilesDir(), "data.json"); }

    private static String readFile(File f) throws Exception {
        try (FileInputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
            return o.toString("UTF-8");
        }
    }

    private static void writeFile(File f, String s) throws Exception {
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(s.getBytes(StandardCharsets.UTF_8));
            out.getFD().sync();
        }
    }

    private File shareDir() {
        File d = new File(getCacheDir(), "share");
        d.mkdirs();
        return d;
    }

    private void share(File f, String mime) {
        Uri u = FileProvider.getUriForFile(this, "com.bahaa.sihiyat.files", f);
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType(mime);
        i.putExtra(Intent.EXTRA_STREAM, u);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(i, "إرسال / حفظ الملف"));
    }

    private static String safeName(String n) {
        String s = n.replaceAll("[\\\\/:*?\"<>|\\n\\r]", "_").trim();
        return s.isEmpty() ? "بهاء_للصحيات" : s;
    }

    class Bridge {
        @JavascriptInterface public String load() {
            try {
                File f = dataFile();
                if (f.exists()) return readFile(f);
                File bak = new File(getFilesDir(), "data.bak");
                if (bak.exists()) return readFile(bak);
            } catch (Exception ignored) {}
            return "";
        }

        @JavascriptInterface public boolean save(String json) {
            try {
                File f = dataFile();
                File tmp = new File(getFilesDir(), "data.tmp");
                writeFile(tmp, json);
                if (f.exists()) {
                    File bak = new File(getFilesDir(), "data.bak");
                    bak.delete();
                    f.renameTo(bak);
                }
                return tmp.renameTo(f);
            } catch (Exception e) { return false; }
        }

        @JavascriptInterface public void toast(String m) {
            runOnUiThread(() -> Toast.makeText(MainActivity.this, m, Toast.LENGTH_SHORT).show());
        }

        @JavascriptInterface public void shareText(String text, String name) {
            runOnUiThread(() -> {
                try {
                    File f = new File(shareDir(), safeName(name));
                    writeFile(f, text);
                    share(f, "application/json");
                } catch (Exception e) { toast("تعذر حفظ النسخة"); }
            });
        }

        @JavascriptInterface public void pdf(String json, String name) {
            new Thread(() -> makePdf(json, safeName(name))).start();
        }

        @JavascriptInterface public void exit() { runOnUiThread(() -> finishAndRemoveTask()); }

        @JavascriptInterface public int versionCode() {
            try { return (int) getPackageManager().getPackageInfo(getPackageName(), 0).getLongVersionCode(); }
            catch (Exception e) { return 0; }
        }

        @JavascriptInterface public void checkUpdate() {
            new Thread(() -> {
                String res;
                try {
                    HttpURLConnection con = (HttpURLConnection) new URL(
                            "https://api.github.com/repos/p2p37mx/bahaa-sihiyat/releases/latest").openConnection();
                    con.setRequestProperty("Accept", "application/vnd.github+json");
                    con.setConnectTimeout(15000); con.setReadTimeout(15000);
                    int code = con.getResponseCode();
                    if (code != 200) throw new Exception("HTTP " + code);
                    ByteArrayOutputStream o = new ByteArrayOutputStream();
                    try (InputStream in = con.getInputStream()) {
                        byte[] b = new byte[8192]; int n; while ((n = in.read(b)) > 0) o.write(b, 0, n);
                    }
                    JSONObject j = new JSONObject(o.toString("UTF-8"));
                    String tag = j.optString("tag_name").replaceAll("[^0-9]", "");
                    String url = "";
                    long size = 0;
                    org.json.JSONArray as = j.optJSONArray("assets");
                    if (as != null) for (int i = 0; i < as.length(); i++) {
                        JSONObject a = as.getJSONObject(i);
                        if (a.optString("name").endsWith(".apk")) { url = a.optString("browser_download_url"); size = a.optLong("size"); break; }
                    }
                    JSONObject r = new JSONObject();
                    r.put("ok", true); r.put("latest", tag.isEmpty() ? 0 : Integer.parseInt(tag));
                    r.put("url", url); r.put("size", size); r.put("current", versionCode());
                    res = r.toString();
                } catch (Exception e) {
                    res = "{\"ok\":false}";
                }
                js("onUpdateInfo(" + res + ")");
            }).start();
        }

        @JavascriptInterface public void downloadUpdate(String url) {
            if (!getPackageManager().canRequestPackageInstalls()) {
                runOnUiThread(() -> {
                    Toast.makeText(MainActivity.this, "فعّل السماح بتثبيت التطبيقات، ثم ارجع واضغط تحديث", Toast.LENGTH_LONG).show();
                    try { startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName()))); }
                    catch (Exception ignored) {}
                });
                js("onUpdateFail('perm')");
                return;
            }
            new Thread(() -> {
                try {
                    File apk = new File(shareDir(), "BahaaSihiyat-update.apk");
                    HttpURLConnection con = (HttpURLConnection) new URL(url).openConnection();
                    con.setInstanceFollowRedirects(true);
                    con.setConnectTimeout(20000); con.setReadTimeout(30000);
                    int code = con.getResponseCode();
                    if (code != 200) throw new Exception("HTTP " + code);
                    long total = con.getContentLengthLong();
                    long done = 0, lastT = 0;
                    try (InputStream in = con.getInputStream(); FileOutputStream out = new FileOutputStream(apk)) {
                        byte[] b = new byte[16384]; int n;
                        while ((n = in.read(b)) > 0) {
                            out.write(b, 0, n); done += n;
                            long now = System.currentTimeMillis();
                            if (now - lastT > 150) { lastT = now; js("onUpdateProgress(" + done + "," + total + ")"); }
                        }
                    }
                    js("onUpdateProgress(" + done + "," + (total > 0 ? total : done) + ")");
                    runOnUiThread(() -> install(apk));
                    js("onUpdateDone()");
                } catch (Exception e) {
                    js("onUpdateFail('net')");
                }
            }).start();
        }
    }

    private void js(String code) {
        runOnUiThread(() -> web.evaluateJavascript("try{" + code + "}catch(e){}", null));
    }

    private void install(File apk) {
        Uri u = FileProvider.getUriForFile(this, "com.bahaa.sihiyat.files", apk);
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(u, "application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        try { startActivity(i); } catch (Exception e) { Toast.makeText(this, "تعذر فتح المثبّت", Toast.LENGTH_LONG).show(); }
    }

    private void makePdf(String json, String name) {
        try {
            File out = new File(shareDir(), name + ".pdf");
            PdfMaker.build(json, out);
            boolean saved = saveToDownloads(out);
            runOnUiThread(() -> {
                Toast.makeText(this, saved ? "تم حفظ PDF في مجلد التنزيلات ✓" : "تم تجهيز PDF ✓", Toast.LENGTH_SHORT).show();
                share(out, "application/pdf");
            });
        } catch (Throwable e) {
            runOnUiThread(() -> Toast.makeText(this, "تعذر إنشاء PDF: " + e.getMessage(), Toast.LENGTH_LONG).show());
        }
    }

    private boolean saveToDownloads(File f) {
        if (Build.VERSION.SDK_INT < 29) return false;
        try {
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, f.getName());
            v.put(MediaStore.MediaColumns.MIME_TYPE, "application/pdf");
            v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/بهاء للصحيات");
            Uri u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
            if (u == null) return false;
            try (OutputStream o = getContentResolver().openOutputStream(u); FileInputStream in = new FileInputStream(f)) {
                byte[] b = new byte[8192]; int n; while ((n = in.read(b)) > 0) o.write(b, 0, n);
            }
            return true;
        } catch (Exception e) { return false; }
    }
}
