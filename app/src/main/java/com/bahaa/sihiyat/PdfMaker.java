package com.bahaa.sihiyat;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextDirectionHeuristics;
import android.text.TextPaint;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;

/** Draws the statement directly into a PDF (A4) — no WebView / printing involved. */
public class PdfMaker {
    static final int W = 595, H = 842, M = 34;
    static final int BRAND = Color.rgb(10, 79, 125), MUTED = Color.rgb(107, 122, 136),
            LINE = Color.rgb(213, 222, 231), HEAD_BG = Color.rgb(234, 243, 250),
            TH_BG = Color.rgb(246, 249, 252), RED = Color.rgb(198, 40, 40), GREEN = Color.rgb(27, 127, 59),
            TEXT = Color.rgb(22, 33, 43);

    private final PdfDocument doc = new PdfDocument();
    private PdfDocument.Page page;
    private Canvas c;
    private float y;
    private int pageNo = 0;
    private final String shop, sub, date;
    private final Paint line = new Paint(), fill = new Paint();

    PdfMaker(String shop, String sub, String date) {
        this.shop = shop; this.sub = sub; this.date = date;
        line.setColor(LINE); line.setStrokeWidth(0.8f); line.setStyle(Paint.Style.STROKE); line.setAntiAlias(true);
        fill.setStyle(Paint.Style.FILL); fill.setAntiAlias(true);
    }

    static int color(String s) {
        if ("red".equals(s)) return RED;
        if ("green".equals(s)) return GREEN;
        if ("muted".equals(s)) return MUTED;
        return TEXT;
    }

    /** align: 0 = right (start in Arabic), 1 = left, 2 = center */
    static StaticLayout layout(String t, float size, boolean bold, int col, int width, int align) {
        TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        p.setTextSize(size); p.setColor(col);
        p.setTypeface(Typeface.create(Typeface.DEFAULT, bold ? Typeface.BOLD : Typeface.NORMAL));
        Layout.Alignment a = align == 0 ? Layout.Alignment.ALIGN_NORMAL
                : align == 1 ? Layout.Alignment.ALIGN_OPPOSITE : Layout.Alignment.ALIGN_CENTER;
        if (t == null) t = "";
        return StaticLayout.Builder.obtain(t, 0, t.length(), p, Math.max(width, 10))
                .setAlignment(a).setTextDirection(TextDirectionHeuristics.RTL)
                .setLineSpacing(1.5f, 1f).setIncludePad(false).build();
    }

    void draw(StaticLayout l, float x, float yy) {
        c.save(); c.translate(x, yy); l.draw(c); c.restore();
    }

    void newPage() {
        if (page != null) finishPage();
        pageNo++;
        page = doc.startPage(new PdfDocument.PageInfo.Builder(W, H, pageNo).create());
        c = page.getCanvas();
        y = M;
        int full = W - 2 * M;
        StaticLayout t = layout(shop, 22, true, BRAND, full, 0);
        draw(t, M, y);
        StaticLayout d = layout("تاريخ النسخة: " + date, 10, false, MUTED, full, 1);
        draw(d, M, y + 8);
        y += t.getHeight() + 2;
        StaticLayout s = layout(sub, 11, false, MUTED, full, 0);
        draw(s, M, y);
        y += s.getHeight() + 8;
        fill.setColor(Color.rgb(14, 107, 168));
        c.drawRect(M, y, W - M, y + 2.5f, fill);
        y += 14;
    }

    void finishPage() {
        StaticLayout f = layout(shop + "  —  صفحة " + pageNo, 9, false, MUTED, W - 2 * M, 2);
        draw(f, M, H - M + 8);
        doc.finishPage(page);
        page = null;
    }

    boolean fits(float h) { return y + h <= H - M - 6; }

    // ---- table helpers ----
    // cols: widths from right to left; aligns per col
    float rowHeight(String[] cells, int[] w, float size) {
        float h = 0;
        for (int i = 0; i < cells.length; i++)
            h = Math.max(h, layout(cells[i], size, false, TEXT, w[i] - 12, 0).getHeight());
        return h + 12;
    }

    void row(String[] cells, int[] w, int[] align, int[] cols, boolean[] bold, float size, Integer bg) {
        float h = 0;
        StaticLayout[] ls = new StaticLayout[cells.length];
        for (int i = 0; i < cells.length; i++) {
            ls[i] = layout(cells[i], size, bold != null && bold[i], cols == null ? TEXT : cols[i], w[i] - 12, align[i]);
            h = Math.max(h, ls[i].getHeight());
        }
        h += 12;
        if (bg != null) { fill.setColor(bg); c.drawRect(M, y, W - M, y + h, fill); }
        float x = W - M;
        for (int i = 0; i < cells.length; i++) {
            x -= w[i];
            draw(ls[i], x + 6, y + 6);
        }
        c.drawLine(M, y + h, W - M, y + h, line);
        y += h;
    }

    void customer(JSONObject o) throws Exception {
        int full = W - 2 * M;
        int[] w = {26, full - 26 - 72 - 100, 72, 100};
        int[] al = {2, 0, 2, 1};
        String[] th = {"#", "الفقرة", "التاريخ", "المبلغ (د.ع)"};
        JSONArray rows = o.getJSONArray("rows");
        JSONArray tots = o.getJSONArray("totals");

        // keep header + first row together
        float need = 34 + rowHeight(th, w, 10) + (rows.length() > 0 ? rowHeight(cells(rows.getJSONObject(0)), w, 11) : 0);
        if (!fits(need)) newPage();

        fill.setColor(HEAD_BG);
        float top = y;
        c.drawRoundRect(new RectF(M, y, W - M, y + 30), 6, 6, fill);
        draw(layout(o.optString("name"), 15, true, TEXT, full - 20, 0), M + 10, y + 6);
        String ln = o.optString("listNo");
        if (!ln.isEmpty()) draw(layout("رقم القائمة: " + ln, 10, false, MUTED, full - 20, 1), M + 10, y + 9);
        y += 32;
        row(th, w, al, new int[]{MUTED, MUTED, MUTED, MUTED}, null, 10, TH_BG);

        for (int i = 0; i < rows.length(); i++) {
            JSONObject r = rows.getJSONObject(i);
            String[] cl = cells(r);
            if (!fits(rowHeight(cl, w, 11))) { newPage(); row(th, w, al, new int[]{MUTED, MUTED, MUTED, MUTED}, null, 10, TH_BG); }
            int col = color(r.optString("color"));
            row(cl, w, al, new int[]{TEXT, TEXT, MUTED, col}, new boolean[]{false, false, false, true}, 11, null);
        }
        for (int i = 0; i < tots.length(); i++) {
            JSONObject t = tots.getJSONObject(i);
            String[] cl = {"", t.optString("label"), "", t.optString("value")};
            if (!fits(24)) newPage();
            row(cl, w, al, new int[]{TEXT, TEXT, TEXT, color(t.optString("color"))},
                    new boolean[]{true, true, true, true}, 11.5f, Color.rgb(250, 252, 254));
        }
        y += 16;
    }

    static String[] cells(JSONObject r) {
        return new String[]{r.optString("n"), r.optString("d"), r.optString("date"), r.optString("a")};
    }

    void summary(JSONObject o) throws Exception {
        int full = W - 2 * M;
        int[] w = {24, full - 24 - 62 - 3 * 82, 62, 82, 82, 82};
        int[] al = {2, 0, 2, 1, 1, 1};
        String[] th = {"#", "الاسم", "رقم القائمة", "المجموع", "المسدد", "المتبقي"};
        int[] mc = {MUTED, MUTED, MUTED, MUTED, MUTED, MUTED};
        row(th, w, al, mc, null, 10, TH_BG);
        JSONArray rows = o.getJSONArray("rows");
        for (int i = 0; i < rows.length(); i++) {
            JSONArray r = rows.getJSONArray(i);
            String[] cl = new String[6];
            for (int k = 0; k < 6; k++) cl[k] = r.optString(k);
            boolean last = i == rows.length() - 1 && o.optBoolean("lastIsTotal");
            if (!fits(rowHeight(cl, w, 10.5f))) { newPage(); row(th, w, al, mc, null, 10, TH_BG); }
            boolean owe = !"✓".equals(cl[5]);
            row(cl, w, al, new int[]{TEXT, TEXT, TEXT, TEXT, GREEN, owe ? RED : GREEN},
                    new boolean[]{last, last || false, last, true, true, true}, 10.5f,
                    last ? Color.rgb(250, 252, 254) : null);
        }
        y += 22;
    }

    static File build(String json, File out) throws Exception {
        JSONObject root = new JSONObject(json);
        PdfMaker m = new PdfMaker(root.optString("shop"), root.optString("sub"), root.optString("date"));
        m.newPage();
        JSONArray blocks = root.getJSONArray("blocks");
        for (int i = 0; i < blocks.length(); i++) {
            JSONObject b = blocks.getJSONObject(i);
            if ("summary".equals(b.optString("type"))) m.summary(b);
            else m.customer(b);
        }
        m.finishPage();
        try (FileOutputStream fo = new FileOutputStream(out)) { m.doc.writeTo(fo); }
        m.doc.close();
        return out;
    }
}
