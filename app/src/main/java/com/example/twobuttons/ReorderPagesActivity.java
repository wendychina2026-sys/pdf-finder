package com.example.twobuttons;

import android.app.Activity;
import android.content.ClipData;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.pdf.PdfRenderer;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.util.LruCache;
import android.view.DragEvent;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.widget.FrameLayout;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.GridLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * "Reorder pages": every file of one Document Vault card as a numbered thumbnail, two per row.
 * Press and hold a page, drag it to another page's place, let go: the card keeps the new order at once.
 */
public class ReorderPagesActivity extends Activity {
    static final String EXTRA_PATHS = "reorder_paths";
    static final String EXTRA_TITLE = "reorder_title";

    private static final int BAR = 0xFF1B1B1F, BODY = 0xFF2A2A2E, THUMB_W = 360;

    private final List<String> paths = new ArrayList<>();
    private GridLayout grid;
    private ScrollView scroll;
    private boolean changed;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ExecutorService loader = Executors.newFixedThreadPool(2);
    private final LruCache<String, Bitmap> thumbs = new LruCache<String, Bitmap>(32 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ArrayList<String> in = getIntent().getStringArrayListExtra(EXTRA_PATHS);
        if (in != null) paths.addAll(in);
        String title = getIntent().getStringExtra(EXTRA_TITLE);
        getWindow().setStatusBarColor(BAR);
        getWindow().setNavigationBarColor(BODY);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BODY);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(BAR);
        bar.setPadding(CaseViews.dp(this, 16), CaseViews.dp(this, 14), CaseViews.dp(this, 16), CaseViews.dp(this, 14));
        ImageView back = CaseViews.icon(this, R.drawable.ic_arrow_back, Color.WHITE, 24);
        back.setOnClickListener(v -> finish());
        bar.addView(back, new LinearLayout.LayoutParams(CaseViews.dp(this, 32), CaseViews.dp(this, 32)));
        LinearLayout tx = new LinearLayout(this);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.setPadding(CaseViews.dp(this, 16), 0, 0, 0);
        TextView t1 = CaseViews.text(this, "Reorder pages", 20, Color.WHITE, true);
        t1.setSingleLine(true);
        tx.addView(t1);
        if (title != null && !title.isEmpty()) {
            TextView t2 = CaseViews.text(this, title, 13, 0xFFB0B3BA, false);
            t2.setSingleLine(true);
            t2.setEllipsize(android.text.TextUtils.TruncateAt.END);
            tx.addView(t2);
        }
        bar.addView(tx, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        root.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView hint = CaseViews.text(this, "Press and hold a page, then drag it onto another page to swap them. Tap a page to view it.", 13, 0xFFB0B3BA, false);
        hint.setPadding(CaseViews.dp(this, 16), CaseViews.dp(this, 10), CaseViews.dp(this, 16), CaseViews.dp(this, 2));
        root.addView(hint);

        scroll = new ScrollView(this);
        grid = new GridLayout(this);
        grid.setColumnCount(2);
        grid.setPadding(CaseViews.dp(this, 8), CaseViews.dp(this, 4), CaseViews.dp(this, 8), CaseViews.dp(this, 24));
        scroll.addView(grid, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        buildGrid();
    }

    @Override
    public void finish() {
        setResult(changed ? RESULT_OK : RESULT_CANCELED);
        super.finish();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        loader.shutdownNow();
    }

    private void buildGrid() {
        grid.removeAllViews();
        int w = getResources().getDisplayMetrics().widthPixels;
        int margin = CaseViews.dp(this, 8);
        int tileW = (w - CaseViews.dp(this, 16) - margin * 4) / 2;
        int tileH = (int) (tileW * 1.42f);
        for (int i = 0; i < paths.size(); i++) {
            final int idx = i;
            final String p = paths.get(i);
            final LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            cell.setPadding(CaseViews.dp(this, 4), CaseViews.dp(this, 4), CaseViews.dp(this, 4), CaseViews.dp(this, 4));
            final ImageView iv = new ImageView(this);
            iv.setBackgroundColor(Color.WHITE);
            iv.setTag(p);
            cell.addView(iv, new LinearLayout.LayoutParams(tileW - CaseViews.dp(this, 8), tileH));
            TextView num = CaseViews.text(this, String.format(java.util.Locale.US, "%02d", i + 1), 22, Color.WHITE, false);
            num.setGravity(Gravity.CENTER);
            num.setPadding(0, CaseViews.dp(this, 10), 0, CaseViews.dp(this, 8));
            cell.addView(num);
            loadThumb(p, iv);

            cell.setOnClickListener(v -> openViewer(idx));
            cell.setOnLongClickListener(v -> {
                v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                ClipData cd = ClipData.newPlainText("page", p);
                return v.startDragAndDrop(cd, new View.DragShadowBuilder(iv), Integer.valueOf(idx), 0);
            });
            cell.setOnDragListener((vw, ev) -> {
                Object st = ev.getLocalState();
                if (!(st instanceof Integer)) return false;
                final int from = (Integer) st;
                switch (ev.getAction()) {
                    case DragEvent.ACTION_DRAG_STARTED:
                        if (from == idx) vw.setAlpha(0.35f);
                        return true;
                    case DragEvent.ACTION_DRAG_ENTERED:
                        if (from != idx) vw.setBackgroundColor(0x553DDC97);
                        return true;
                    case DragEvent.ACTION_DRAG_LOCATION:
                        autoScroll(vw, ev);
                        return true;
                    case DragEvent.ACTION_DRAG_EXITED:
                        vw.setBackgroundColor(Color.TRANSPARENT);
                        return true;
                    case DragEvent.ACTION_DROP:
                        vw.setBackgroundColor(Color.TRANSPARENT);
                        if (from != idx) ui.post(() -> moveTo(from, idx));
                        return true;
                    case DragEvent.ACTION_DRAG_ENDED:
                        vw.setAlpha(1f);
                        vw.setBackgroundColor(Color.TRANSPARENT);
                        return true;
                    default:
                        return false;
                }
            });
            GridLayout.LayoutParams lp = new GridLayout.LayoutParams();
            lp.width = tileW;
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            lp.setMargins(margin, margin, margin, margin);
            grid.addView(cell, lp);
        }
    }

    /** Full-screen view of the pages in their CURRENT order: swipe, or use the arrows, to go back and forth. */
    private void openViewer(final int start) {
        if (paths.isEmpty()) return;
        final android.app.Dialog dlg = new android.app.Dialog(this, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        final int[] cur = {Math.max(0, Math.min(start, paths.size() - 1))};
        final int[] token = {0};

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        final PageViewer pv = new PageViewer(this);
        root.addView(pv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setBackgroundColor(0x99000000);
        top.setPadding(CaseViews.dp(this, 16), CaseViews.dp(this, 12), CaseViews.dp(this, 16), CaseViews.dp(this, 12));
        TextView close = CaseViews.text(this, "\u2715", 22, Color.WHITE, true);
        close.setPadding(0, 0, CaseViews.dp(this, 20), 0);
        close.setOnClickListener(v -> dlg.dismiss());
        top.addView(close);
        final TextView count = CaseViews.text(this, "", 20, Color.WHITE, true);
        top.addView(count, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView open = CaseViews.text(this, "Open in app", 15, 0xFF8AB4F8, true);
        open.setOnClickListener(v -> openFile(paths.get(cur[0])));
        top.addView(open);
        root.addView(top, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));

        final TextView prev = CaseViews.text(this, "\u2039", 44, Color.WHITE, false);
        final TextView next = CaseViews.text(this, "\u203A", 44, Color.WHITE, false);
        for (TextView a : new TextView[]{prev, next}) {
            a.setGravity(Gravity.CENTER);
            a.setBackgroundColor(0x55000000);
            a.setPadding(CaseViews.dp(this, 10), 0, CaseViews.dp(this, 10), CaseViews.dp(this, 4));
        }
        root.addView(prev, new FrameLayout.LayoutParams(CaseViews.dp(this, 44), CaseViews.dp(this, 72),
                Gravity.START | Gravity.CENTER_VERTICAL));
        root.addView(next, new FrameLayout.LayoutParams(CaseViews.dp(this, 44), CaseViews.dp(this, 72),
                Gravity.END | Gravity.CENTER_VERTICAL));

        final Runnable show = new Runnable() {
            @Override public void run() {
                final int i = cur[0];
                final String p = paths.get(i);
                final int my = ++token[0];
                count.setText(String.format(java.util.Locale.US, "%02d / %02d", i + 1, paths.size()));
                prev.setVisibility(i > 0 ? View.VISIBLE : View.INVISIBLE);
                next.setVisibility(i < paths.size() - 1 ? View.VISIBLE : View.INVISIBLE);
                pv.reset();
                Bitmap small = thumbs.get(p);
                if (small != null) pv.setBitmap(small);
                else pv.setPlaceholder(DocFileCard.kindIcon(DocFileCard.kind(new File(p).getName())));
                try {
                    loader.execute(() -> {
                        final Bitmap big = makeThumb(p, 1600);
                        if (big == null) return;
                        ui.post(() -> { if (my == token[0] && dlg.isShowing()) pv.setBitmap(big); });
                    });
                } catch (Exception ignored) { }
            }
        };
        PageViewer.Nav nav = dir -> {
            int n = cur[0] + dir;
            if (n < 0 || n >= paths.size()) return;
            cur[0] = n;
            show.run();
        };
        pv.nav = nav;
        prev.setOnClickListener(v -> nav.go(-1));
        next.setOnClickListener(v -> nav.go(1));

        dlg.setContentView(root);
        dlg.show();
        show.run();
    }

    /** One page, shown large: pinch or double-tap to zoom, drag to pan, swipe sideways to change page. */
    private static final class PageViewer extends FrameLayout {
        interface Nav { void go(int dir); }

        final ImageView img;
        Nav nav;
        private final ScaleGestureDetector sgd;
        private final GestureDetector gd;
        private float scale = 1f, tx, ty;

        PageViewer(android.content.Context c) {
            super(c);
            img = new ImageView(c);
            img.setScaleType(ImageView.ScaleType.FIT_CENTER);
            addView(img, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            sgd = new ScaleGestureDetector(c, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
                @Override public boolean onScale(ScaleGestureDetector d) {
                    scale = Math.max(1f, Math.min(5f, scale * d.getScaleFactor()));
                    apply();
                    return true;
                }
            });
            gd = new GestureDetector(c, new GestureDetector.SimpleOnGestureListener() {
                @Override public boolean onDown(MotionEvent e) { return true; }
                @Override public boolean onScroll(MotionEvent a, MotionEvent b, float dx, float dy) {
                    if (scale > 1.01f) { tx -= dx; ty -= dy; apply(); }
                    return true;
                }
                @Override public boolean onFling(MotionEvent a, MotionEvent b, float vx, float vy) {
                    if (scale <= 1.01f && nav != null && Math.abs(vx) > Math.abs(vy) && Math.abs(vx) > 700f)
                        nav.go(vx < 0 ? 1 : -1);
                    return true;
                }
                @Override public boolean onDoubleTap(MotionEvent e) {
                    scale = scale > 1.01f ? 1f : 2.5f;
                    tx = 0; ty = 0;
                    apply();
                    return true;
                }
            });
        }

        void reset() { scale = 1f; tx = 0f; ty = 0f; apply(); }

        void setBitmap(Bitmap b) {
            img.clearColorFilter();
            img.setScaleType(ImageView.ScaleType.FIT_CENTER);
            img.setImageBitmap(b);
        }

        void setPlaceholder(int res) {
            img.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            img.setImageResource(res);
            img.setColorFilter(0xFF9AA0A6);
        }

        private void apply() {
            float mx = (scale - 1f) * getWidth() / 2f, my = (scale - 1f) * getHeight() / 2f;
            tx = Math.max(-mx, Math.min(mx, tx));
            ty = Math.max(-my, Math.min(my, ty));
            if (scale <= 1f) { tx = 0f; ty = 0f; }
            img.setScaleX(scale);
            img.setScaleY(scale);
            img.setTranslationX(tx);
            img.setTranslationY(ty);
        }

        @Override public boolean onTouchEvent(MotionEvent e) {
            sgd.onTouchEvent(e);
            if (!sgd.isInProgress() && e.getPointerCount() == 1) gd.onTouchEvent(e);
            return true;
        }
    }

    /** Opens the file in the phone's own viewer (the "Open in app" link of the full-screen view). */
    private void openFile(String p) {
        try {
            int k = DocFileCard.kind(new File(p).getName());
            String mime = k == 0 ? "application/pdf" : k == 2 ? "image/*"
                    : "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            android.content.Intent in = new android.content.Intent(android.content.Intent.ACTION_VIEW);
            in.setDataAndType(PhotoFlow.uri(this, new File(p)), mime);
            in.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(in);
        } catch (Exception e) {
            Toast.makeText(this, "No app found to open this file", Toast.LENGTH_SHORT).show();
        }
    }

    /** The two pages change places and nothing else moves; the card saves it right away. */
    private void moveTo(int from, int to) {
        if (from < 0 || to < 0 || from >= paths.size() || to >= paths.size() || from == to) return;
        if (!DocMove.swap(this, paths.get(from), paths.get(to))) {
            Toast.makeText(this, "Could not swap these pages", Toast.LENGTH_SHORT).show();
            return;
        }
        java.util.Collections.swap(paths, from, to);
        changed = true;
        buildGrid();
    }

    private void autoScroll(View v, DragEvent ev) {
        int[] sv = new int[2], vv = new int[2];
        scroll.getLocationOnScreen(sv);
        v.getLocationOnScreen(vv);
        float y = vv[1] + ev.getY();
        int edge = CaseViews.dp(this, 90), step = CaseViews.dp(this, 36);
        if (y < sv[1] + edge) scroll.smoothScrollBy(0, -step);
        else if (y > sv[1] + scroll.getHeight() - edge) scroll.smoothScrollBy(0, step);
    }

    // ---------- thumbnails (loaded off the UI thread) ----------

    private void loadThumb(final String p, final ImageView iv) {
        Bitmap cached = thumbs.get(p);
        if (cached != null) {
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            iv.setImageBitmap(cached);
            return;
        }
        iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        iv.setImageResource(DocFileCard.kindIcon(DocFileCard.kind(new File(p).getName())));
        iv.setColorFilter(0xFF9AA0A6);
        try {
            loader.execute(() -> {
                final Bitmap t = makeThumb(p, THUMB_W);
                if (t == null) return;
                thumbs.put(p, t);
                ui.post(() -> {
                    if (p.equals(iv.getTag())) {
                        iv.clearColorFilter();
                        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
                        iv.setImageBitmap(t);
                    }
                });
            });
        } catch (Exception ignored) { }
    }

    private static Bitmap makeThumb(String path, int w) {
        try {
            int k = DocFileCard.kind(new File(path).getName());
            if (k == 0) return pdfThumb(path, w);
            if (k == 2) return imageThumb(path, w);
        } catch (Throwable ignored) { }
        return null;
    }

    private static Bitmap pdfThumb(String path, int w) throws Exception {
        try (ParcelFileDescriptor pfd = ParcelFileDescriptor.open(new File(path), ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer r = new PdfRenderer(pfd)) {
            if (r.getPageCount() == 0) return null;
            try (PdfRenderer.Page pg = r.openPage(0)) {
                int h = Math.max(1, (int) ((long) w * pg.getHeight() / Math.max(1, pg.getWidth())));
                Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
                bm.eraseColor(Color.WHITE);
                pg.render(bm, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                return bm;
            }
        }
    }

    private static Bitmap imageThumb(String path, int w) {
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(path, o);
        int s = 1;
        while (o.outWidth / (s * 2) >= w && o.outHeight / (s * 2) >= w) s *= 2;
        BitmapFactory.Options d = new BitmapFactory.Options();
        d.inSampleSize = s;
        d.inPreferredConfig = Bitmap.Config.RGB_565;
        Bitmap bm = BitmapFactory.decodeFile(path, d);
        if (bm == null) return null;
        try {
            int ori = new android.media.ExifInterface(path).getAttributeInt(
                    android.media.ExifInterface.TAG_ORIENTATION, android.media.ExifInterface.ORIENTATION_NORMAL);
            int deg = ori == android.media.ExifInterface.ORIENTATION_ROTATE_90 ? 90
                    : ori == android.media.ExifInterface.ORIENTATION_ROTATE_180 ? 180
                    : ori == android.media.ExifInterface.ORIENTATION_ROTATE_270 ? 270 : 0;
            if (deg != 0) {
                Matrix m = new Matrix();
                m.postRotate(deg);
                bm = Bitmap.createBitmap(bm, 0, 0, bm.getWidth(), bm.getHeight(), m, true);
            }
        } catch (Throwable ignored) { }
        return bm;
    }
}
