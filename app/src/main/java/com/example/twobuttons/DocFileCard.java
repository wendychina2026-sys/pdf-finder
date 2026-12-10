package com.example.twobuttons;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;

/**
 * THE uploaded-file card (New Case upload list + Document Library): category chip, size, open arrow,
 * type icon (PDF / Word / image), name, "Attached to", date and Open / Save / Replace / Share / Delete.
 * Header tap opens / closes the full details (same chevron as Tomorrow / Upcoming hearings).
 */
final class DocFileCard {

    /** One file inside a multi-file card: shown as a small row with its own Open and Details. */
    static final class Sub {
        String groupKey = "";   // consecutive image / Word rows with the same key collapse into one group row
        String name = "", meta = "";     // meta: what tells this file apart (type, size, dimensions, date)
        int kind;
        boolean notesFilled;
        Runnable open, details, edit, share, notes;
        Runnable add;               // PDF row: add page(s) to this PDF; image / Word row: add more files like it
        String addLabel = "Add";
        Runnable reset, remove, delete;     // per-file buttons: reset = mark the pages again, remove = wipe the marking
        boolean resetOff;           // single-page file: reset is greyed out and only explains why (reset marking / delete from this card); null = not shown
    }

    static final class Info {
        String name = "", fileName = "", category = "", matter = "", stage = "", size = "", date = "";
        String genCat = "";     // General card category Name (General Document Vault)
        String genSub = "";     // Card sub-category inside it
        Uri uri;
        int count = 1;          // files in this group
        String pagesLine = "";  // Document Vault: marked / unmarked / total pages
        String rangeLine = "";  // Document Vault: category -> page range summary
        final java.util.List<Sub> subs = new java.util.ArrayList<>();   // Document Vault: one small row per file when a card holds several files
        boolean hideFileName;   // New Case upload: no "File name" row in the details
        boolean hideMeta;       // Document Vault: type / size / date live in the info dialog instead
        String tag = "";        // small orange line under "Attached to" (e.g. marks pending); tagClick runs on tap
        Runnable tagClick;
        boolean notesFilled;    // Document Vault: the attached case has notes (icon is lit)
        String query = "";      // search: typed text, matches show bold red on the card
        String dragKey = "";    // identifies this card while a file row is dragged
        java.util.function.BiConsumer<Integer, Integer> reorder;          // (fromRow, toRow) after a drag-drop of a file row
        java.util.function.BiConsumer<View, android.view.DragEvent> dragMove;  // for edge auto-scroll
    }

    static final class Actions {
        Runnable open, save, edit, replace, share, delete, files, details, path, add, notes;
        Runnable reorder;       // several files on this card: "Reorder pages" icon after the add button
        Runnable viewPdf;       // several files on this card: "View as one PDF" button under the action row
    }

    static final int PDF_RED = 0xFFE5484D, WORD_BLUE = 0xFF3B82F6, IMG_GREEN = 0xFF22C55E;
    private static Uri pendingSave;

    private DocFileCard() { }

    static String ext(String n) {
        int dot = n.lastIndexOf('.');
        return dot > 0 && dot >= n.length() - 6 ? n.substring(dot + 1).toLowerCase(Locale.ROOT) : "";
    }

    static String stem(String n) {
        int dot = n.lastIndexOf('.');
        return dot > 0 && dot >= n.length() - 6 ? n.substring(0, dot) : n;
    }

    /** 0 pdf, 1 word, 2 image, 3 other. */
    static int kind(String name) {
        String e = ext(name);
        if (e.equals("pdf")) return 0;
        if (e.equals("doc") || e.equals("docx")) return 1;
        if (e.equals("jpg") || e.equals("jpeg") || e.equals("png") || e.equals("webp")) return 2;
        return 3;
    }

    static int kindIcon(int k) {
        return k == 1 ? R.drawable.ic_word : k == 2 ? R.drawable.ic_image : R.drawable.ic_pdf;
    }

    static int kindColor(android.content.Context c, int k) {
        return k == 0 ? PDF_RED : k == 1 ? WORD_BLUE : k == 2 ? IMG_GREEN : AppTheme.sub(c);
    }

    static String kindLabel(int k, String name) {
        return k == 0 ? "PDF" : k == 1 ? "Word" : k == 2 ? "Image"
                : ext(name).isEmpty() ? "File" : ext(name).toUpperCase(Locale.ROOT);
    }

    private static int dp(android.content.Context c, int v) { return CaseViews.dp(c, v); }

    static LinearLayout build(Activity a, Info in, Actions act) {
        final int k = kind(in.name);
        final int kc = kindColor(a, k);
        final boolean dark = AppTheme.isDark(a);
        final int gold = dark ? 0xFFF0B03A : 0xFFB7791F;

        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(a, 12), dp(a, 10), dp(a, 12), dp(a, 10));
        card.setBackground(CaseViews.box(a, AppTheme.field(a), 14, AppTheme.fieldStroke(a), 1));

        LinearLayout top = new LinearLayout(a);
        top.setOrientation(LinearLayout.VERTICAL);
        card.addView(top);

        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        String cat = in.category.isEmpty() ? "DOCUMENT" : in.category.toUpperCase(Locale.ROOT);
        TextView chip = CaseViews.text(a, cat, 11, gold, true);
        chip.setText(Highlight.red(cat, in.query));
        chip.setSingleLine(true);
        chip.setEllipsize(android.text.TextUtils.TruncateAt.END);
        chip.setPadding(dp(a, 10), dp(a, 4), dp(a, 10), dp(a, 4));
        chip.setBackground(CaseViews.box(a, (gold & 0x00FFFFFF) | 0x22000000, 8, (gold & 0x00FFFFFF) | 0x66000000, 1));
        head.addView(chip, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        View sp = new View(a);
        head.addView(sp, new LinearLayout.LayoutParams(0, 1, 1f));
        String meta = kindLabel(k, in.name) + (in.count > 1 ? "  \u2022  " + in.count + " files" : "") + (in.size.isEmpty() ? "" : "  \u2022  " + in.size);
        TextView metaTv = CaseViews.text(a, meta, 12, AppTheme.sub(a), true);
        if (!in.hideMeta) head.addView(metaTv);
        final ImageView chev = CaseViews.icon(a, R.drawable.ic_expand_more, AppTheme.text(a), 22);
        LinearLayout.LayoutParams clp = (LinearLayout.LayoutParams) chev.getLayoutParams();
        clp.leftMargin = dp(a, 6);
        head.addView(chev, clp);
        top.addView(head);

        LinearLayout title = new LinearLayout(a);
        title.setOrientation(LinearLayout.HORIZONTAL);
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setPadding(0, dp(a, 6), 0, 0);
        title.addView(CaseViews.icon(a, kindIcon(k), kc, 20));
        TextView nm = CaseViews.text(a, stem(in.name), 14, AppTheme.text(a), true);
        nm.setText(Highlight.red(stem(in.name), in.query));
        nm.setSingleLine(true);
        nm.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        nm.setPadding(dp(a, 8), 0, 0, 0);
        title.addView(nm, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(title);

        LinearLayout att = new LinearLayout(a);
        att.setOrientation(LinearLayout.HORIZONTAL);
        att.setGravity(Gravity.CENTER_VERTICAL);
        att.setPadding(0, dp(a, 4), 0, 0);
        att.addView(CaseViews.text(a, "Attached to: ", 11, AppTheme.sub(a), true));
        String matter = in.matter.isEmpty() ? "This case" : in.matter;
        TextView mt = CaseViews.text(a, matter, 12, AppTheme.text(a), false);
        mt.setText(Highlight.red(matter, in.query));
        mt.setSingleLine(true);
        mt.setEllipsize(android.text.TextUtils.TruncateAt.END);
        att.addView(mt, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        if (!in.date.isEmpty() && !in.hideMeta) {
            TextView d = CaseViews.text(a, in.date, 11, AppTheme.sub(a), false);
            d.setPadding(dp(a, 8), 0, 0, 0);
            att.addView(d);
        }
        top.addView(att);

        if (!in.tag.isEmpty()) {
            TextView tg = CaseViews.text(a, in.tag, 12, IconPalette.pick(a, 0xFFE65100, 0xFFFFB74D), true);
            tg.setPadding(0, dp(a, 4), 0, dp(a, 2));
            if (in.tagClick != null) tg.setOnClickListener(v -> in.tagClick.run());
            top.addView(tg);
        }

        if (!in.pagesLine.isEmpty()) {
            TextView pl = CaseViews.text(a, in.pagesLine, 12, AppTheme.text(a), true);
            pl.setPadding(0, dp(a, 4), 0, 0);
            top.addView(pl);
        }
        // runs of 2+ rows with the same group key (same type, category, stage and matter) are ONE group row until expanded
        final int ns = in.subs.size();
        int[] runLen = new int[ns];
        for (int i0 = 0; i0 < ns; ) {
            String kk = in.subs.get(i0).groupKey;
            int j0 = i0 + 1;
            while (!kk.isEmpty() && j0 < ns && kk.equals(in.subs.get(j0).groupKey)) j0++;
            if (j0 - i0 >= 2) runLen[i0] = j0 - i0;
            i0 = j0;
        }
        LinearLayout curBox = null;
        int curEnd = -1;
        for (int subI = 0; subI < in.subs.size(); subI++) {
            final Sub sb = in.subs.get(subI);
            final int subIdx = subI;
            if (runLen[subI] > 0) {
                curEnd = subI + runLen[subI] - 1;
                final LinearLayout gbox = new LinearLayout(a);
                gbox.setOrientation(LinearLayout.VERTICAL);
                gbox.setVisibility(View.GONE);
                LinearLayout gh = new LinearLayout(a);
                gh.setOrientation(LinearLayout.HORIZONTAL);
                gh.setGravity(Gravity.CENTER_VERTICAL);
                gh.setPadding(dp(a, 8), dp(a, 6), dp(a, 6), dp(a, 6));
                gh.setBackground(CaseViews.box(a, AppTheme.field(a), 10, AppTheme.fieldStroke(a), 1));
                gh.addView(CaseViews.icon(a, kindIcon(sb.kind), kindColor(a, sb.kind), 16));
                LinearLayout gt = new LinearLayout(a);
                gt.setOrientation(LinearLayout.VERTICAL);
                gt.setPadding(dp(a, 8), 0, dp(a, 4), 0);
                String what = sb.kind == 2 ? "images" : (sb.kind == 0 ? "PDFs" : "files");
                gt.addView(CaseViews.text(a, runLen[subI] + " " + what + "  \u2022  tap to show each file", 12, AppTheme.text(a), true));
                if (!sb.meta.isEmpty()) gt.addView(CaseViews.text(a, sb.meta, 10, AppTheme.sub(a), false));
                gh.addView(gt, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                final Sub lastOfRun = in.subs.get(curEnd);
                if (lastOfRun.add != null) gh.addView(tinyBtn(a, R.drawable.ic_add_circle, AppTheme.accent(a), "Add more to this group", lastOfRun.add));
                final ImageView gchev = CaseViews.icon(a, R.drawable.ic_expand_more, AppTheme.text(a), 22);
                gh.addView(gchev);
                gh.setOnClickListener(v -> {
                    boolean open = gbox.getVisibility() == View.VISIBLE;
                    gbox.setVisibility(open ? View.GONE : View.VISIBLE);
                    gchev.setRotation(open ? 0f : 180f);
                });
                LinearLayout.LayoutParams ghp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                ghp.topMargin = dp(a, 4);
                top.addView(gh, ghp);
                top.addView(gbox, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
                curBox = gbox;
            }
            LinearLayout wrap = new LinearLayout(a);
            wrap.setOrientation(LinearLayout.VERTICAL);
            wrap.setTag("subrow");
            wrap.setBackground(CaseViews.box(a, AppTheme.field(a), 10, AppTheme.fieldStroke(a), 1));
            LinearLayout r = new LinearLayout(a);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(dp(a, 8), dp(a, 2), dp(a, 2), dp(a, 2));
            wrap.addView(r, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            r.addView(CaseViews.icon(a, kindIcon(sb.kind), kindColor(a, sb.kind), 16));
            LinearLayout txt = new LinearLayout(a);
            txt.setOrientation(LinearLayout.VERTICAL);
            txt.setPadding(dp(a, 8), 0, dp(a, 4), 0);
            TextView subName = CaseViews.text(a, sb.name, 12, AppTheme.text(a), true);
            subName.setText(Highlight.red(sb.name, in.query));
            txt.addView(subName);      // full name, wraps to more lines: never cut off
            if (!sb.meta.isEmpty()) {
                TextView subMeta = CaseViews.text(a, sb.meta, 10, AppTheme.sub(a), false);
                txt.addView(subMeta);
            }
            r.addView(txt, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            if (sb.open != null) {
                r.addView(tinyBtn(a, R.drawable.ic_eye, AppTheme.info(a), "Open", sb.open));
                r.setOnClickListener(v -> sb.open.run());
            }
            if (sb.notes != null) {
                View nb = tinyBtn(a, R.drawable.ic_sticky_note, notesColor(a, sb.notesFilled), "Notes", sb.notes);
                if (sb.notesFilled) blink(nb);
                r.addView(nb);
            }
            if (sb.edit != null) r.addView(tinyBtn(a, R.drawable.ic_edit, AppTheme.info(a), "Edit file name", sb.edit));
            if (sb.details != null) r.addView(tinyBtn(a, R.drawable.ic_info, AppTheme.sub(a), "File details", sb.details));
            if (sb.share != null) r.addView(tinyBtn(a, R.drawable.ic_share, AppTheme.sub(a), "Share this file", sb.share));
            if (sb.add != null || sb.reset != null || sb.remove != null || sb.delete != null) {
                LinearLayout r2 = new LinearLayout(a);
                r2.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
                r2.setPadding(dp(a, 8), 0, dp(a, 6), dp(a, 4));
                if (sb.add != null) r2.addView(chip(a, R.drawable.ic_add_circle, AppTheme.accent(a), sb.addLabel, sb.add));
                if (sb.reset != null) {
                    View rb = chip(a, R.drawable.ic_refresh, AppTheme.info(a), "Reset", sb.reset);
                    if (sb.resetOff) rb.setAlpha(0.4f);
                    r2.addView(rb);
                }
                if (sb.remove != null) r2.addView(chip(a, R.drawable.ic_close, 0xFFE65100, "Remove", sb.remove));
                if (sb.delete != null) r2.addView(chip(a, R.drawable.ic_delete, 0xFFF44336, "Delete", sb.delete));
                wrap.addView(r2, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            }
            if (in.reorder != null && in.subs.size() > 1) {
                final View.OnLongClickListener lp = vw -> {
                    android.content.ClipData cd = android.content.ClipData.newPlainText("sub", String.valueOf(subIdx));
                    return wrap.startDragAndDrop(cd, new View.DragShadowBuilder(wrap),
                            new Object[]{"sub", in.dragKey, subIdx}, 0);
                };
                wrap.setOnLongClickListener(lp);
                r.setOnLongClickListener(lp);
                for (int ci = 0; ci < r.getChildCount(); ci++) r.getChildAt(ci).setOnLongClickListener(lp);
                wrap.setOnDragListener((vw, ev) -> {
                    Object st = ev.getLocalState();
                    boolean mine = st instanceof Object[] && ((Object[]) st).length == 3
                            && "sub".equals(((Object[]) st)[0]) && in.dragKey.equals(((Object[]) st)[1]);
                    switch (ev.getAction()) {
                        case android.view.DragEvent.ACTION_DRAG_STARTED: return mine;
                        case android.view.DragEvent.ACTION_DRAG_ENTERED: vw.setAlpha(0.5f); return true;
                        case android.view.DragEvent.ACTION_DRAG_LOCATION:
                            if (in.dragMove != null) in.dragMove.accept(vw, ev);
                            return true;
                        case android.view.DragEvent.ACTION_DRAG_EXITED: vw.setAlpha(1f); return true;
                        case android.view.DragEvent.ACTION_DROP:
                            vw.setAlpha(1f);
                            if (mine) {
                                int from = (Integer) ((Object[]) st)[2];
                                if (from != subIdx) in.reorder.accept(from, subIdx);
                            }
                            return true;
                        case android.view.DragEvent.ACTION_DRAG_ENDED: vw.setAlpha(1f); return true;
                        default: return false;
                    }
                });
            }
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            slp.topMargin = dp(a, 4);
            if (curBox != null && subI <= curEnd) curBox.addView(wrap, slp); else top.addView(wrap, slp);
            if (subI == curEnd) curBox = null;
        }
        if (!in.rangeLine.isEmpty()) {
            TextView rl = CaseViews.text(a, in.rangeLine, 11, AppTheme.sub(a), false);
            rl.setText(Highlight.red(in.rangeLine, in.query));
            rl.setMaxLines(2);
            rl.setEllipsize(android.text.TextUtils.TruncateAt.END);
            rl.setPadding(0, dp(a, 2), 0, 0);
            top.addView(rl);
        }

        // full details, hidden until the arrow is tapped
        final LinearLayout details = new LinearLayout(a);
        details.setOrientation(LinearLayout.VERTICAL);
        details.setVisibility(View.GONE);
        details.setPadding(0, dp(a, 6), 0, 0);
        // category, size, type and date already show on the card: only what is not visible
        if (in.subs.isEmpty() && !in.hideFileName) detail(a, details, "File name", in.fileName.isEmpty() ? in.name : in.fileName, in.query);
        detail(a, details, "Stage", in.stage, in.query);
        detail(a, details, "Card category", in.genCat, in.query);
        detail(a, details, "Card sub-category", in.genSub, in.query);
        card.addView(details);
        if (Highlight.has(in.stage, in.query) || Highlight.has(in.genCat, in.query) || Highlight.has(in.genSub, in.query)) {
            details.setVisibility(View.VISIBLE);    // matched text lives in here: show it
            chev.setRotation(180f);
        }

        top.setOnClickListener(v -> {
            boolean open = details.getVisibility() != View.VISIBLE;
            details.setVisibility(open ? View.VISIBLE : View.GONE);
            chev.animate().rotation(open ? 180f : 0f).setDuration(180).start();
        });

        View line = new View(a);
        line.setBackgroundColor(AppTheme.cardStroke(a));
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1);
        llp.topMargin = dp(a, 8);
        card.addView(line, llp);

        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int info = AppTheme.info(a), green = AppTheme.topics(a);
        if (act.open != null) row.addView(labelBtn(a, R.drawable.ic_eye, info, "Open", act.open), wlp(a, 0));
        if (act.details != null) row.addView(labelBtn(a, R.drawable.ic_notes, gold, "Details", act.details), wlp(a, 8));
        if (act.save != null) row.addView(labelBtn(a, R.drawable.ic_download, green, "Save", act.save), wlp(a, 8));
        if (act.path != null) row.addView(circleBtn(a, R.drawable.ic_info, info, "Show file path", act.path), ilp(a));
        if (act.notes != null) {
            View nb = iconBtn(a, R.drawable.ic_sticky_note, notesColor(a, in.notesFilled), "Notes", act.notes);
            if (in.notesFilled) blink(nb);
            row.addView(nb, ilp(a));
        }
        if (act.edit != null) row.addView(iconBtn(a, R.drawable.ic_edit, info, "Edit document", act.edit), ilp(a));
        if (act.add != null) row.addView(iconBtn(a, R.drawable.ic_add_circle, gold, "Add another image / PDF to this card", act.add), ilp(a));
        if (act.reorder != null) row.addView(iconBtn(a, R.drawable.ic_reorder_pages, info, "Reorder pages", act.reorder), ilp(a));
        if (act.files != null) row.addView(iconBtn(a, R.drawable.ic_image, gold, "Manage files (add / replace / delete / reorder)", act.files), ilp(a));
        else if (act.replace != null) row.addView(iconBtn(a, R.drawable.ic_replace, gold, "Replace file", act.replace), ilp(a));
        if (act.share != null) row.addView(iconBtn(a, R.drawable.ic_share, AppTheme.sub(a), "Share file", act.share), ilp(a));
        if (act.delete != null) row.addView(iconBtn(a, R.drawable.ic_delete, RoundEdit.RED, "Delete file", act.delete), ilp(a));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rlp.topMargin = dp(a, 8);
        card.addView(row, rlp);
        if (act.viewPdf != null) {
            LinearLayout vb = (LinearLayout) labelBtn(a, R.drawable.ic_pdf, PDF_RED, "View as one PDF", act.viewPdf);
            LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, dp(a, 36));
            vlp.topMargin = dp(a, 8);
            card.addView(vb, vlp);
        }
        return card;
    }

    /** Pulses a view (fade out / in, forever) while it is on screen; stops when it is removed. */
    private static void blink(final View v) {
        final android.animation.ObjectAnimator an = android.animation.ObjectAnimator.ofFloat(v, View.ALPHA, 1f, 0.2f);
        an.setDuration(650);
        an.setRepeatMode(android.animation.ValueAnimator.REVERSE);
        an.setRepeatCount(android.animation.ValueAnimator.INFINITE);
        v.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View x) { if (!an.isStarted()) an.start(); }
            @Override public void onViewDetachedFromWindow(View x) { an.cancel(); x.setAlpha(1f); }
        });
    }

    /** Orange when there are notes, grey when empty. */
    private static int notesColor(Activity a, boolean filled) {
        return filled ? IconPalette.pick(a, 0xFFE65100, 0xFFFFB74D) : AppTheme.sub(a);
    }

    private static void detail(Activity a, LinearLayout box, String label, String value, String q) {
        if (value == null || value.isEmpty()) return;
        LinearLayout r = new LinearLayout(a);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setPadding(0, dp(a, 3), 0, dp(a, 3));
        TextView l = CaseViews.text(a, label, 12, AppTheme.sub(a), true);
        r.addView(l, new LinearLayout.LayoutParams(dp(a, 84), LinearLayout.LayoutParams.WRAP_CONTENT));
        TextView vt = CaseViews.text(a, value, 13, AppTheme.text(a), false);
        vt.setText(Highlight.red(value, q));
        r.addView(vt, LegalUi.weight());
        box.addView(r);
    }

    private static LinearLayout.LayoutParams wlp(Activity a, int left) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(a, 32), 1f);
        lp.leftMargin = dp(a, left);
        return lp;
    }

    private static LinearLayout.LayoutParams ilp(Activity a) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(a, 32), dp(a, 32));
        lp.leftMargin = dp(a, 8);
        return lp;
    }

    private static View labelBtn(Activity a, int icon, int color, String label, Runnable click) {
        LinearLayout b = new LinearLayout(a);
        b.setOrientation(LinearLayout.HORIZONTAL);
        b.setGravity(Gravity.CENTER);
        b.setBackground(CaseViews.box(a, (color & 0x00FFFFFF) | 0x1A000000, 10, (color & 0x00FFFFFF) | 0x66000000, 1));
        b.addView(CaseViews.icon(a, icon, color, 14));
        TextView t = CaseViews.text(a, label, 12, color, true);
        t.setSingleLine(true);
        t.setPadding(dp(a, 5), 0, 0, 0);
        b.addView(t);
        b.setOnClickListener(v -> click.run());
        return b;
    }

    private static View circleBtn(Activity a, int icon, int color, String desc, Runnable click) {
        LinearLayout b = new LinearLayout(a);
        b.setGravity(Gravity.CENTER);
        b.setBackground(CaseViews.box(a, (color & 0x00FFFFFF) | 0x1A000000, 16, (color & 0x00FFFFFF) | 0x66000000, 1));
        b.addView(CaseViews.icon(a, icon, color, 16));
        b.setContentDescription(desc);
        b.setOnClickListener(v -> click.run());
        return b;
    }

    /** Small icon + label button under a file row (Reset marking / Delete). */
    private static View chip(Activity a, int icon, int color, String label, Runnable click) {
        LinearLayout b = new LinearLayout(a);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setPadding(dp(a, 8), dp(a, 4), dp(a, 8), dp(a, 4));
        b.addView(CaseViews.icon(a, icon, color, 14));
        TextView t = CaseViews.text(a, label, 11, color, true);
        t.setPadding(dp(a, 4), 0, 0, 0);
        b.addView(t);
        b.setContentDescription(label);
        b.setOnClickListener(v -> click.run());
        return b;
    }

    private static View tinyBtn(Activity a, int icon, int color, String desc, Runnable click) {
        LinearLayout b = new LinearLayout(a);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(a, 6), dp(a, 6), dp(a, 6), dp(a, 6));
        b.addView(CaseViews.icon(a, icon, color, 16));
        b.setContentDescription(desc);
        b.setOnClickListener(v -> click.run());
        return b;
    }

    private static View iconBtn(Activity a, int icon, int color, String desc, Runnable click) {
        LinearLayout b = new LinearLayout(a);
        b.setGravity(Gravity.CENTER);
        b.setBackground(CaseViews.box(a, (color & 0x00FFFFFF) | 0x1A000000, 10, 0, 0));
        ImageView i = CaseViews.icon(a, icon, color, 16);
        b.addView(i);
        b.setContentDescription(desc);
        b.setOnClickListener(v -> click.run());
        return b;
    }

    // ---------- shared file actions ----------

    static String mime(Activity a, Uri u, String name) {
        String t = u == null ? null : a.getContentResolver().getType(u);
        if (t != null) return t;
        switch (kind(name)) {
            case 0: return "application/pdf";
            case 1: return "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
            case 2: return "image/*";
            default: return "*/*";
        }
    }

    static void open(Activity a, Uri u, String name) {
        if (u == null) { Toast.makeText(a, "File not stored on this device", Toast.LENGTH_SHORT).show(); return; }
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(u, mime(a, u, name));
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            a.startActivity(i);
        } catch (Exception e) {
            Toast.makeText(a, "No app found to open this file", Toast.LENGTH_SHORT).show();
        }
    }

    static void share(Activity a, Uri u, String name) {
        if (u == null) { Toast.makeText(a, "File not stored on this device", Toast.LENGTH_SHORT).show(); return; }
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType(mime(a, u, name));
        i.putExtra(Intent.EXTRA_STREAM, u);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            a.startActivity(Intent.createChooser(i, "Share file"));
        } catch (Exception e) {
            Toast.makeText(a, "Cannot share this file", Toast.LENGTH_SHORT).show();
        }
    }

    static void shareAll(Activity a, java.util.List<Uri> us) {
        Intent i = new Intent(Intent.ACTION_SEND_MULTIPLE);
        i.setType("*/*");
        i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, new java.util.ArrayList<>(us));
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            a.startActivity(Intent.createChooser(i, "Share files"));
        } catch (Exception e) {
            Toast.makeText(a, "Cannot share these files", Toast.LENGTH_SHORT).show();
        }
    }

    /** "View as one PDF": all files of a card (images and PDFs, in saved order) joined into one PDF and opened. */
    static void viewAsOnePdf(final Activity a, final java.util.List<Uri> files, final String title) {
        viewAsOnePdf(a, files, title, null);
    }

    /** marks (file uri -> page -> category): marked pages show a category banner in the one PDF. */
    static void viewAsOnePdf(final Activity a, final java.util.List<Uri> files, final String title,
                             final java.util.Map<String, java.util.Map<Integer, String>> marks) {
        if (files == null || files.isEmpty()) {
            Toast.makeText(a, "File not stored on this device", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(a, "Making one PDF\u2026", Toast.LENGTH_SHORT).show();
        final java.util.List<Uri> copy = new java.util.ArrayList<>(files);
        new Thread(() -> {
            final int[] skipped = new int[1];
            File out = null;
            try {
                out = PdfTools.mergeToPdf(a, copy, title, skipped, marks);
            } catch (Throwable e) {
                out = null;
            }
            final File res = out;
            a.runOnUiThread(() -> {
                if (a.isFinishing()) return;
                if (res == null) {
                    Toast.makeText(a, "Could not make one PDF from these files", Toast.LENGTH_LONG).show();
                    return;
                }
                if (skipped[0] > 0) {
                    Toast.makeText(a, skipped[0] + (skipped[0] == 1 ? " Word / other file" : " Word / other files")
                            + " left out (cannot be made into PDF pages)", Toast.LENGTH_LONG).show();
                }
                open(a, PhotoFlow.uri(a, res), res.getName());
            });
        }).start();
    }

    /** Ask where to save a copy; call finishSave from onActivityResult(req). */
    static void startSave(Activity a, int req, Uri u, String name) {
        if (u == null) { Toast.makeText(a, "File not stored on this device", Toast.LENGTH_SHORT).show(); return; }
        pendingSave = u;
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(mime(a, u, name).equals("image/*") ? "image/jpeg" : mime(a, u, name));
        i.putExtra(Intent.EXTRA_TITLE, name);
        try {
            a.startActivityForResult(i, req);
        } catch (Exception e) {
            Toast.makeText(a, "No file manager available", Toast.LENGTH_SHORT).show();
        }
    }

    static void finishSave(Activity a, int res, Intent data) {
        Uri src = pendingSave;
        pendingSave = null;
        if (res != Activity.RESULT_OK || data == null || data.getData() == null || src == null) return;
        try (InputStream in = a.getContentResolver().openInputStream(src);
             OutputStream out = a.getContentResolver().openOutputStream(data.getData())) {
            byte[] buf = new byte[16384];
            int n;
            while (in != null && out != null && (n = in.read(buf)) > 0) out.write(buf, 0, n);
            Toast.makeText(a, "Saved", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(a, "Could not save file", Toast.LENGTH_LONG).show();
        }
    }
}
