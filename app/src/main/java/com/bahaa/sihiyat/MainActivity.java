package com.bahaa.sihiyat;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.print.PdfSaver;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintManager;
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

        @JavascriptInterface public void pdf(String html, String name) {
            runOnUiThread(() -> makePdf(html, safeName(name)));
        }
    }

    private void makePdf(String html, String name) {
        Toast.makeText(this, "جاري تجهيز ملف PDF…", Toast.LENGTH_SHORT).show();
        pdfView = new WebView(this);
        pdfView.getSettings().setJavaScriptEnabled(false);
        pdfView.setWebViewClient(new WebViewClient() {
            boolean done = false;
            @Override public void onPageFinished(WebView v, String url) {
                if (done) return; done = true;
                v.postDelayed(() -> printIt(v, name), 400);
            }
        });
        pdfView.loadDataWithBaseURL("file:///android_asset/", html, "text/html", "UTF-8", null);
    }

    private void printIt(WebView v, String name) {
        final PrintDocumentAdapter adapter = v.createPrintDocumentAdapter(name);
        final PrintAttributes attrs = new PrintAttributes.Builder()
                .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
                .setResolution(new PrintAttributes.Resolution("pdf", "pdf", 600, 600))
                .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                .build();
        final File out = new File(shareDir(), name + ".pdf");
        try {
            PdfSaver.save(adapter, attrs, out, new PdfSaver.Done() {
                @Override public void ok(File f) { runOnUiThread(() -> share(f, "application/pdf")); }
                @Override public void fail(Throwable e) { runOnUiThread(() -> fallbackPrint(v, name)); }
            });
        } catch (Throwable e) {
            fallbackPrint(v, name);
        }
    }

    // If direct saving isn't allowed on this phone, open the system "Save as PDF" screen.
    private void fallbackPrint(WebView v, String name) {
        try {
            PrintManager pm = (PrintManager) getSystemService(Context.PRINT_SERVICE);
            pm.print(name, v.createPrintDocumentAdapter(name),
                    new PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build());
        } catch (Exception e) {
            Toast.makeText(this, "تعذر إنشاء PDF", Toast.LENGTH_LONG).show();
        }
    }
}
