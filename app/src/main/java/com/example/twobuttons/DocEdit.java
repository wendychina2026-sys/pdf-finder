package com.example.twobuttons;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.widget.EditText;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * The "Edit document" box (Document name, Category, Stage, Attach to matter) shared by the Document Vault
 * cards and the Category marker viewer. The real file and its name on disk are never touched.
 */
final class DocEdit {
    private DocEdit() {}

    /** The uploaded-document record behind this file, or null for a plain marked PDF. */
    /** Category (e.g. MCD) chosen in the share sheet for a shared PDF that has no card yet. */
    static String pendingGenCat(Context a, String path) {
        return a.getSharedPreferences("pdf_gen_cat", Context.MODE_PRIVATE).getString(path, "");
    }

    /** Sub-category chosen in the share sheet for a shared file that has no card yet. */
    static String pendingGenSub(Context a, String path) {
        return a.getSharedPreferences("pdf_gen_sub", Context.MODE_PRIVATE).getString(path, "");
    }

    static LegalStore.Doc docFor(Activity a, String path) {
        try {
            String uri = PhotoFlow.uri(a, new File(path)).toString();
            for (LegalStore.Doc d : new LegalStore(a).docs()) {
                if (uri.equals(d.uri) || d.more.contains(uri)) return d;
            }
        } catch (Exception ignored) { }
        return null;
    }

    /** Matter shown to the user: never empty, never "[]". */
    static String matterOf(Activity a, String path) {
        String m = a.getSharedPreferences("pdf_matters", Context.MODE_PRIVATE).getString(path, "");
        if (m.isEmpty()) {
            LegalStore.Doc d = docFor(a, path);
            if (d != null) m = d.caseName;
        }
        m = m == null ? "" : m.trim();
        if (m.isEmpty() || m.equals("[]") || m.equals(MatterPicker.VAULT)) return "General Document Vault";
        return m;
    }


    /** Optional per-page / per-file Stage dropdown (same Stage list as everywhere). val[0] holds the pick; "" = follow the file's stage. */
    static TextView stageDropdown(final Activity a, LinearLayout parent, final String[] val) {
        final StageStore stages = new StageStore(a);
        final TextView[] tv = new TextView[1];
        final String hint = "Select stage (optional)";
        final Runnable refresh = () -> FieldStyle.setDropdownValue(tv[0], val[0], hint);
        tv[0] = FieldStyle.dropdown(a, parent, hint, v ->
                PickerDialogs.stageSheet(a, "Stage", () -> stages.list(), val[0],
                        s -> { val[0] = s; refresh.run(); },
                        s -> stages.add(s),
                        (old, neu) -> {
                            stages.rename(old, neu);
                            if (old.equals(val[0])) val[0] = neu;
                            refresh.run();
                        },
                        gone -> {
                            stages.delete(gone);
                            if (gone.equals(val[0])) val[0] = "";
                            refresh.run();
                        },
                        (i, j) -> stages.swap(i, j)),
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        refresh.run();
        TextView clear = CaseViews.text(a, "Use the document's stage", 12, AppTheme.sub(a), true);
        clear.setPadding(0, CaseViews.dp(a, 4), 0, 0);
        clear.setOnClickListener(v -> { val[0] = ""; refresh.run(); });
        parent.addView(clear);
        return tv[0];
    }

    /** Marker only: one row per page range, each with its own category. Reopening shows the current ranges. */
    static final class Ranges {
        private static final class Row { android.widget.EditText pg; String cat = ""; String[] stage = {""}; View card; boolean auto; }
        private boolean syncing;
        private TextView addLink;               // "+ Add another range": only useful while pages are left over
        private final Activity a;
        private final LinearLayout box;
        private final java.util.List<Row> rows = new ArrayList<>();
        private final int pc;

        Ranges(Activity a, LinearLayout form, Map<Integer, String> marks, Map<Integer, String> stages, int pc) {
            this.a = a;
            this.pc = pc;
            LegalUi.label(a, form, "Pages and categories");
            box = new LinearLayout(a);
            box.setOrientation(LinearLayout.VERTICAL);
            form.addView(box);
            if (marks.isEmpty()) {
                addRow(pc > 1 ? "1-" + pc : "1", "", "");          // default: the whole PDF, just pick a category
            } else {
                // pages sharing BOTH category and stage form one range
                java.util.Map<String, java.util.List<Integer>> by = new java.util.LinkedHashMap<>();
                for (Integer p : new java.util.TreeSet<>(marks.keySet())) {
                    String st = stages == null || stages.get(p) == null ? "" : stages.get(p);
                    String key = marks.get(p) + "\u0001" + st;
                    if (!by.containsKey(key)) by.put(key, new ArrayList<Integer>());
                    by.get(key).add(p);
                }
                for (Map.Entry<String, java.util.List<Integer>> e : by.entrySet()) {
                    String[] kv = e.getKey().split("\u0001", -1);
                    addRow(format(e.getValue()), kv[0], kv.length > 1 ? kv[1] : "");
                }
            }
            syncRest();
            TextView add = CaseViews.text(a, "+ Add another range", 13, IconPalette.pick(a, 0xFF1A237E, 0xFFFFD54F), true);
            addLink = add;
            add.setPadding(0, CaseViews.dp(a, 8), 0, CaseViews.dp(a, 2));
            add.setOnClickListener(v -> addRow("", "", ""));
            form.addView(add);
            TextView note = CaseViews.text(a, "Each range gets its own category and (optionally) its own stage. Pages left out stay unmarked. "
                    + "Example: 1-3 Petition, 4-6 Evidence.", 11, AppTheme.sub(a), false);
            note.setPadding(0, CaseViews.dp(a, 2), 0, CaseViews.dp(a, 2));
            form.addView(note);
            syncRest();
        }

        /** Pages no range covers yet get a range of their own (category still to pick), kept in step while typing. */
        private void syncRest() {
            if (syncing || pc < 2) return;
            syncing = true;
            boolean left = false;
            try {
                boolean[] cov = new boolean[pc];
                Row auto = null;
                for (Row r : rows) {
                    if (r.auto) { auto = r; continue; }
                    for (int p : parse(r.pg.getText().toString())) cov[p] = true;
                }
                java.util.List<Integer> rest = new ArrayList<>();
                for (int p = 0; p < pc; p++) if (!cov[p]) rest.add(p);
                left = !rest.isEmpty();
                if (!rest.isEmpty()) {
                    String t = format(rest);
                    if (auto == null) {
                        Row n = addRow(t, "", "");
                        n.auto = true;
                    } else if (!auto.pg.getText().toString().equals(t)) {
                        auto.pg.setText(t);
                    }
                } else if (auto != null) {
                    if (auto.cat.trim().isEmpty()) { rows.remove(auto); box.removeView(auto.card); }
                    else auto.auto = false;
                }
                if (addLink != null) addLink.setVisibility(left ? View.VISIBLE : View.GONE);   // all pages marked: nothing to add
            } finally {
                syncing = false;
            }
        }

        private Row addRow(String pages, String cat, String stage) {
            final Row r = new Row();
            r.cat = cat;
            r.stage[0] = stage == null ? "" : stage;
            LinearLayout card = new LinearLayout(a);
            card.setOrientation(LinearLayout.VERTICAL);
            int pad = CaseViews.dp(a, 8);
            card.setPadding(pad, pad, pad, pad);
            card.setBackground(CaseViews.box(a, 0x00000000, 10, AppTheme.sub(a) & 0x55FFFFFF, 1));
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            cl.bottomMargin = CaseViews.dp(a, 6);
            r.pg = LegalUi.text(a, card, "Pages (1 to " + pc + ", e.g. 1-3, 5)", pages);
            r.pg.addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence c, int s, int b, int n) { }
                @Override public void onTextChanged(CharSequence c, int s, int b, int n) { }
                @Override public void afterTextChanged(android.text.Editable e) {
                    if (syncing) return;
                    r.auto = false;                 // typed by the user: it is a normal range now
                    syncRest();
                }
            });
            LegalUi.label(a, card, "Category");
            final TextView[] tv = new TextView[1];
            tv[0] = FieldStyle.dropdown(a, card, "Select category", v ->
                    CategoryPicker.pick(a, r.cat, s -> {
                        r.cat = s;
                        r.auto = false;             // category chosen: the range is the user's now
                        FieldStyle.setDropdownValue(tv[0], s, "Select category");
                        syncRest();
                    }), new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            FieldStyle.setDropdownValue(tv[0], cat, "Select category");
            LegalUi.label(a, card, "Stage of these pages");
            stageDropdown(a, card, r.stage);
            TextView rm = CaseViews.text(a, "Remove range", 12, 0xFFD32F2F, true);
            rm.setPadding(0, CaseViews.dp(a, 6), 0, 0);
            rm.setOnClickListener(v -> {
                if (rows.size() <= 1) {
                    android.widget.Toast.makeText(a, "At least one range is needed", android.widget.Toast.LENGTH_SHORT).show();
                    return;
                }
                rows.remove(r);
                box.removeView(r.card);
                syncRest();
            });
            card.addView(rm);
            r.card = card;
            rows.add(r);
            box.addView(card, cl);
            return r;
        }

        /** "1-3, 6" for 0-based pages. */
        static String format(java.util.List<Integer> pages) {
            StringBuilder sb = new StringBuilder();
            int i = 0;
            while (i < pages.size()) {
                int j = i;
                while (j + 1 < pages.size() && pages.get(j + 1) == pages.get(j) + 1) j++;
                if (sb.length() > 0) sb.append(", ");
                sb.append(pages.get(i) + 1);
                if (j > i) sb.append('-').append(pages.get(j) + 1);
                i = j + 1;
            }
            return sb.toString();
        }

        private java.util.List<Integer> parse(String txt) {
            java.util.TreeSet<Integer> out = new java.util.TreeSet<>();
            for (String part : txt.split("[,;\\s]+")) {
                if (part.isEmpty()) continue;
                try {
                    int x, y, dash = part.indexOf('-');
                    if (dash > 0) {
                        x = Integer.parseInt(part.substring(0, dash).trim());
                        y = Integer.parseInt(part.substring(dash + 1).trim());
                    } else {
                        x = y = Integer.parseInt(part.trim());
                    }
                    if (x > y) { int t = x; x = y; y = t; }
                    for (int p = Math.max(1, x); p <= Math.min(pc, y); p++) out.add(p - 1);
                } catch (NumberFormatException ignored) { }
            }
            return new ArrayList<>(out);
        }

        /** null when fine, else the message to show. */
        String validate() {
            for (int i = 0; i < rows.size(); i++) {
                Row r = rows.get(i);
                if (parse(r.pg.getText().toString()).isEmpty()) return "Range " + (i + 1) + ": enter pages like 1-3, 5";
                if (r.cat.trim().isEmpty()) return "Range " + (i + 1) + ": select a category";
            }
            return null;
        }

        /** Replaces every page mark of the file by these ranges (a later range wins an overlap). Returns the document category. */
        String apply(String path, MarkStore store) {
            store.clear(path);                      // also clears the page stages
            Set<String> used = new TreeSet<>();
            for (Row r : rows) {
                String c = r.cat.trim();
                for (int p : parse(r.pg.getText().toString())) {
                    store.set(path, p, c);
                    store.setStage(path, p, r.stage[0]);   // a later range wins an overlap, stage included
                }
            }
            for (String c : store.all(path).values()) used.add(c);
            return used.size() == 1 ? used.iterator().next() : "Multiple";
        }
    }
    /** Page count of a PDF (0 when it cannot be read). */
    static int pageCount(File f) {
        try (android.os.ParcelFileDescriptor pfd = android.os.ParcelFileDescriptor.open(f, android.os.ParcelFileDescriptor.MODE_READ_ONLY);
             android.graphics.pdf.PdfRenderer r = new android.graphics.pdf.PdfRenderer(pfd)) {
            return r.getPageCount();
        } catch (Exception e) {
            return 0;
        }
    }

    /** "General Card Category Name" in the Edit box: shown for General Document Vault cards. A change asks first. */
    static final class GenCatField {
        private static final String HINT = "Select category (e.g. MCD)";
        private final LinearLayout box;
        private final TextView tv;
        private String value;
        private Runnable afterPick;

        /** Runs after a category was chosen (or the same one kept): used to move on to the next field. */
        void onPicked(Runnable r) { afterPick = r; }
        /** Opens the category list as if the field was tapped. */
        void open() { ((View) tv.getTag()).performClick(); }
        boolean isShown() { return box.getVisibility() == View.VISIBLE; }

        GenCatField(final Activity a, LinearLayout form, String current) {
            value = current == null ? "" : current.trim();
            box = new LinearLayout(a);
            box.setOrientation(LinearLayout.VERTICAL);
            LegalUi.label(a, box, "General Card Category Name");
            final GeneralCatStore gs = new GeneralCatStore(a);
            tv = FieldStyle.dropdown(a, box, HINT, v ->
                    PickerDialogs.stageSheet(a, "General card category", () -> gs.list(), value,
                            pick -> {
                                if (pick.equals(value)) { if (afterPick != null) box.post(afterPick); return; }
                                String msg = value.isEmpty()
                                        ? "Put this card under \"" + pick + "\"?"
                                        : "Move this card from \"" + value + "\" to \"" + pick + "\"?";
                                PickerDialogs.confirm(a, "Change card category?", msg, "Change", () -> {
                                    value = pick;
                                    refresh();
                                    if (afterPick != null) box.post(afterPick);
                                });
                            },
                            added -> gs.add(added),
                            (oldN, newN) -> {
                                gs.rename(oldN, newN);
                                if (oldN.equals(value)) { value = newN; refresh(); }
                            },
                            gone -> gs.delete(gone),
                            (i, j) -> gs.swap(i, j)),
                    new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            form.addView(box);
            refresh();
        }

        private void refresh() { FieldStyle.setDropdownValue(tv, value, HINT); }
        String value() { return value; }
        void setShown(boolean on) { box.setVisibility(on ? View.VISIBLE : View.GONE); }
    }

    /** "Card Sub-category" in the Edit box: the optional sub-category inside the card's General card category. */
    static final class GenSubField {
        private static final String HINT = "Select sub-category (optional)";
        private final LinearLayout box;
        private final TextView tv;
        private final TextView clear;
        private final GenCatField cat;
        private String value;
        private String valueCat;

        GenSubField(final Activity a, LinearLayout form, final GenCatField cat, String current) {
            this.cat = cat;
            value = current == null ? "" : current.trim();
            valueCat = cat.value();
            box = new LinearLayout(a);
            box.setOrientation(LinearLayout.VERTICAL);
            LegalUi.label(a, box, "Card Sub-category");
            final GenSubCatStore ss = new GenSubCatStore(a);
            tv = FieldStyle.dropdown(a, box, HINT, v -> {
                final String c = cat.value();
                if (c.isEmpty()) {
                    android.widget.Toast.makeText(a, "Choose the card category first", android.widget.Toast.LENGTH_SHORT).show();
                    return;
                }
                PickerDialogs.stageSheet(a, "Card sub-category", () -> ss.list(c), value(),
                        pick -> { value = pick; valueCat = c; refresh(); },
                        added -> ss.add(c, added),
                        (oldN, newN) -> {
                            ss.rename(c, oldN, newN);
                            if (oldN.equals(value) && c.equalsIgnoreCase(valueCat)) { value = newN; refresh(); }
                        },
                        gone -> ss.delete(c, gone),
                        (i, j) -> ss.swap(c, i, j));
            }, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            clear = CaseViews.text(a, "Clear sub-category", 13, AppTheme.accent(a), false);
            clear.setPadding(0, CaseViews.dp(a, 8), 0, 0);
            clear.setOnClickListener(v -> { value = ""; refresh(); });
            box.addView(clear);
            form.addView(box);
            refresh();
        }

        private void refresh() {
            FieldStyle.setDropdownValue(tv, value(), HINT);
            clear.setVisibility(value().isEmpty() ? View.GONE : View.VISIBLE);
        }

        /** The chosen sub-category, only while the card is still under the category it was chosen in. */
        String value() { return valueCat.equalsIgnoreCase(cat.value()) ? value : ""; }
        void setShown(boolean on) { box.setVisibility(on ? View.VISIBLE : View.GONE); }
    }

    /** Edit box of a card that holds several files: name / stage / matter once, then each file with its OWN category (PDF: page ranges). */
    static void showGroup(final Activity a, final java.util.List<String> paths, final Runnable after) {
        final MarkStore store = new MarkStore(a);
        final LegalStore ls = new LegalStore(a);
        final String head = paths.get(0);
        final LegalStore.Doc cur = docFor(a, head);
        if (cur == null) { DocEdit.show(a, head, after); return; }
        final SharedPreferences mp = a.getSharedPreferences("pdf_matters", Context.MODE_PRIVATE);
        final String ext = DocFileCard.ext(new File(head).getName()).isEmpty() ? "" : "." + DocFileCard.ext(new File(head).getName());
        LinearLayout form = LegalUi.form(a);
        final EditText name = LegalUi.text(a, form, "Document name / caption",
                DocFileCard.stem(cur.name.isEmpty() ? new File(head).getName() : cur.name));
        final GenCatField gcf = new GenCatField(a, form, cur.genCat);       // second field: General card category
        final GenSubField gsf = new GenSubField(a, form, gcf, cur.genSub);  // third field: its sub-category
        final java.util.List<Ranges> rrs = new ArrayList<>();
        final java.util.List<CategoryPicker> cps = new ArrayList<>();
        final java.util.List<String[]> imgStage = new ArrayList<>();     // per image / Word file: its own stage ("" = the document's)
        for (int i = 0; i < paths.size(); i++) {
            String p = paths.get(i);
            File f = new File(p);
            String cap = FileCaption.get(a, p);
            TextView h = CaseViews.text(a, "File " + (i + 1) + ":  " + (cap.isEmpty() ? f.getName() : cap), 13, AppTheme.text(a), true);
            h.setPadding(0, CaseViews.dp(a, 14), 0, CaseViews.dp(a, 2));
            form.addView(h);
            Map<Integer, String> mk = store.all(p);
            if (f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".pdf")) {
                rrs.add(new Ranges(a, form, mk, store.stages(p), pageCount(f)));
                cps.add(null);
                imgStage.add(null);
            } else {
                rrs.add(null);
                cps.add(new CategoryPicker(a, form, mk.isEmpty() ? "" : new TreeSet<>(mk.values()).iterator().next()));
                String[] st = {store.stages(p).get(0) == null ? "" : store.stages(p).get(0)};
                LegalUi.label(a, form, "Stage of this file");
                stageDropdown(a, form, st);
                imgStage.add(st);
            }
        }
        final MatterPicker mpk = new MatterPicker(a, form, matterOf(a, head), cur.stage, false);
        gcf.setShown(mpk.isGeneral());
        gsf.setShown(mpk.isGeneral());
        mpk.onMatterChange(() -> { gcf.setShown(mpk.isGeneral()); gsf.setShown(mpk.isGeneral()); });
        LegalUi.formDialog(a, "Edit document", form, () -> {
            if (!LegalUi.need(a, name, "Document name")) return false;
            for (Ranges r : rrs) {
                if (r == null) continue;
                String err = r.validate();
                if (err != null) {
                    android.widget.Toast.makeText(a, err, android.widget.Toast.LENGTH_SHORT).show();
                    return false;
                }
            }
            Set<String> used = new TreeSet<>();
            for (int i = 0; i < paths.size(); i++) {
                String p = paths.get(i);
                if (rrs.get(i) != null) {
                    rrs.get(i).apply(p, store);
                } else {
                    String neu = cps.get(i).get().trim();
                    if (neu.isEmpty()) neu = "Other";
                    java.util.List<Integer> pg = new ArrayList<>(store.all(p).keySet());
                    if (pg.isEmpty()) pg.add(0);
                    for (Integer x : pg) {
                        store.set(p, x, neu);
                        store.setStage(p, x, imgStage.get(i)[0]);
                    }
                }
                used.addAll(store.all(p).values());
            }
            String newName = LegalUi.str(name);
            cur.name = DocFileCard.ext(newName).isEmpty() ? newName + ext : newName;
            cur.caseName = mpk.matter();
            cur.stage = mpk.stage();
            cur.genCat = mpk.isGeneral() ? gcf.value() : "";
            cur.genSub = mpk.isGeneral() ? gsf.value() : "";
            cur.category = used.size() == 1 ? used.iterator().next() : "Multiple";
            ls.saveDoc(cur);
            String m = mpk.matter();
            for (String p : paths) mp.edit().putString(p, m.equals("General Document Vault") ? MatterPicker.VAULT : m).apply();
            if (after != null) after.run();
            return true;
        }, null);
    }

    static void show(final Activity a, final String path, final Runnable after) {
        show(a, path, after, null);
    }

    /** movedTo gets the file's new path when saving moved it into the app's Documents folder. */
    static void show(final Activity a, final String path, final Runnable after, final java.util.function.Consumer<String> movedTo) {
        final File f = new File(path);
        final MarkStore store = new MarkStore(a);
        final Map<Integer, String> marks = store.all(path);
        final LegalStore ls = new LegalStore(a);
        final LegalStore.Doc cur = docFor(a, path);
        final String ext = DocFileCard.ext(f.getName()).isEmpty() ? "" : "." + DocFileCard.ext(f.getName());
        final SharedPreferences mp = a.getSharedPreferences("pdf_matters", Context.MODE_PRIVATE);
        final String savedMatter = matterOf(a, path).equals("General Document Vault")
                && a.getSharedPreferences("pdf_new_case", Context.MODE_PRIVATE).getBoolean(path, false)
                ? MatterPicker.CREATE_NEW      // shared with "New case": marker starts on a NEW case
                : matterOf(a, path);

        LinearLayout form = LegalUi.form(a);
        String shown = cur == null || cur.name.isEmpty() ? f.getName() : cur.name;
        final EditText name = LegalUi.text(a, form, "Document name / caption", DocFileCard.stem(shown));
        final GenCatField gcf = new GenCatField(a, form, cur == null || cur.genCat == null || cur.genCat.isEmpty()
                ? pendingGenCat(a, path) : cur.genCat);   // second field: General card category
        final GenSubField gsf = new GenSubField(a, form, gcf, cur == null || cur.genCat == null || cur.genCat.isEmpty()
                ? pendingGenSub(a, path) : cur.genSub);   // third field: its sub-category

        final boolean pdf = f.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".pdf");
        // an unmarked image / Word file is one page: its first mark goes on page 0
        final java.util.List<Integer> pages = new ArrayList<>(marks.keySet());
        if (pages.isEmpty() && !pdf) pages.add(0);

        final Set<String> cats = new TreeSet<>(marks.values());
        final CategoryPicker cp;
        final Ranges rr;
        final String[] multiNew = {null};      // several categories: one category picked here is set on ALL marked pages
        if (pdf && (a instanceof MarkActivity || pageCount(f) > 1)) {
            // multi-page PDF (marker, Vault, upload box): page ranges, each with its own category and stage
            cp = null;
            rr = new Ranges(a, form, marks, store.stages(path), pageCount(f));
        } else if (cats.size() <= 1) {
            rr = null;
            cp = new CategoryPicker(a, form, cats.isEmpty() ? "" : cats.iterator().next());
        } else {
            cp = null;
            rr = null;
            final String multiLabel = "Multiple (" + cats.size() + " categories)";
            LegalUi.label(a, form, "Category");
            final TextView[] mtv = new TextView[1];
            mtv[0] = FieldStyle.dropdown(a, form, multiLabel, v ->
                    CategoryPicker.pick(a, multiNew[0] == null ? "" : multiNew[0], s -> {
                        multiNew[0] = s;
                        FieldStyle.setDropdownValue(mtv[0], s + "  (all " + marks.size() + " marked pages)", multiLabel);
                    }), new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            FieldStyle.setDropdownValue(mtv[0], multiLabel, multiLabel);
            TextView note = CaseViews.text(a, "Tap to give every marked page ONE category. Leave it as is to keep "
                    + "the different page categories (single pages are changed in the viewer / Show details).",
                    11, AppTheme.sub(a), false);
            note.setPadding(0, CaseViews.dp(a, 4), 0, CaseViews.dp(a, 2));
            form.addView(note);
        }
        final MatterPicker mpk = new MatterPicker(a, form, savedMatter, cur == null ? "" : cur.stage, pdf);
        gcf.setShown(mpk.isGeneral());
        gsf.setShown(mpk.isGeneral());
        mpk.onMatterChange(() -> { gcf.setShown(mpk.isGeneral()); gsf.setShown(mpk.isGeneral()); });

        LegalUi.formDialog(a, "Edit document", form, () -> {
            if (!LegalUi.need(a, name, "Document name")) return false;
            if (rr != null) {
                String err = rr.validate();
                if (err != null) {
                    android.widget.Toast.makeText(a, err, android.widget.Toast.LENGTH_SHORT).show();
                    return false;
                }
            }
            if (marks.isEmpty() && !pdf && cp != null && cp.get().trim().isEmpty()) {
                android.widget.Toast.makeText(a, "Select a category", android.widget.Toast.LENGTH_SHORT).show();
                return false;
            }
            a.getSharedPreferences("pdf_new_case", Context.MODE_PRIVATE).edit().remove(path).apply();
            if (mpk.isCreateNew()) {
                // attach this file to a NEW case: same route as the marker's old "Create new case"
                if (rr != null) {
                    rr.apply(path, store);
                } else if (cp != null) {
                    String neu = cp.get();
                    for (Integer pg : pages) store.set(path, pg, neu);
                } else if (multiNew[0] != null) {
                    for (Integer pg : pages) store.set(path, pg, multiNew[0]);
                }
                android.content.Intent nc = new android.content.Intent(a, NewCaseActivity.class);
                nc.putExtra(NewCaseActivity.EXTRA_UPLOAD_PDF, path);
                nc.putExtra(NewCaseActivity.EXTRA_UPLOAD_MATTER, MatterPicker.CREATE_NEW);
                // details already filled here travel along: the upload box fills itself, only the case details are left
                nc.putExtra(NewCaseActivity.EXTRA_UPLOAD_NAME, LegalUi.str(name));
                nc.putExtra(NewCaseActivity.EXTRA_UPLOAD_STAGE, mpk.stage());
                a.startActivity(nc);
                if (a instanceof MarkActivity) a.finish();      // no stale marker behind the New Case popup
                else if (after != null) after.run();
                return true;
            }
            LegalStore.Doc d = cur;
            String newName = LegalUi.str(name);
            String stored = DocFileCard.ext(newName).isEmpty() ? newName + ext : newName;
            // a file that is not in the app's Documents folder yet is moved in now; its page marks follow
            String curPath = path;
            File ff = f;
            // always: a file still sitting at its original place (also when the Vault record already exists) goes into the app folder
            File moved = DataFolder.moveIntoDocuments(a, f);
            boolean moveFailed = moved == null;
            if (moved != null && !moved.getAbsolutePath().equals(path)) {
                store.move(a, path, moved.getAbsolutePath());
                curPath = moved.getAbsolutePath();
                ff = moved;
                if (d != null) {              // the Vault record pointed at the old place: point it at the new file
                    try {
                        String oldUri = PhotoFlow.uri(a, f).toString();
                        String newUri = PhotoFlow.uri(a, moved).toString();
                        if (oldUri.equals(d.uri)) d.uri = newUri;
                        int ix = d.more.indexOf(oldUri);
                        if (ix >= 0) d.more.set(ix, newUri);
                        if (d.more.isEmpty()) d.fileName = moved.getName();
                    } catch (Exception ignored) { }
                }
            }
            if (d == null) {
                // a plain marked PDF has no document record yet: create one so name and stage can be kept
                d = new LegalStore.Doc();
                d.date = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(new java.util.Date());
                d.size = android.text.format.Formatter.formatShortFileSize(a, ff.length());
                d.fileName = ff.getName();
                try { d.uri = PhotoFlow.uri(a, ff).toString(); } catch (Exception ignored) { }
            }
            d.name = stored;
            d.caseName = mpk.matter();
            d.stage = mpk.stage();
            d.genCat = mpk.isGeneral() ? gcf.value() : "";
            d.genSub = mpk.isGeneral() ? gsf.value() : "";
            // a PDF with no page marked yet: the chosen category is put on EVERY page, no range asked
            java.util.List<Integer> targets = pages;
            if (pdf && targets.isEmpty()) {
                targets = new ArrayList<>();
                int pc = pageCount(ff);
                for (int pg = 0; pg < pc; pg++) targets.add(pg);
            }
            if (rr != null) {
                d.category = rr.apply(curPath, store);
            } else if (cp != null) {
                String neu = cp.get().trim();
                if (neu.isEmpty()) neu = "Other";
                d.category = neu;
                for (Integer pg : targets) store.set(curPath, pg, neu);
            } else if (multiNew[0] != null) {
                d.category = multiNew[0];
                for (Integer pg : targets) store.set(curPath, pg, multiNew[0]);
            } else {
                d.category = "Multiple";      // pages keep their different categories
            }
            final String origin = DataFolder.originalOf(a, ff);
            ls.saveDoc(d);
            a.getSharedPreferences("pdf_gen_cat", Context.MODE_PRIVATE).edit().remove(path).remove(curPath).apply();
            a.getSharedPreferences("pdf_gen_sub", Context.MODE_PRIVATE).edit().remove(path).remove(curPath).apply();
            String m = mpk.matter();
            mp.edit().putString(curPath, m.equals("General Document Vault") ? MatterPicker.VAULT : m).apply();
            if (!curPath.equals(path) && movedTo != null) movedTo.accept(curPath);
            if (moveFailed) {
                android.widget.Toast.makeText(a, "Saved, but the file could not be moved into the app folder.\nStays at: "
                        + f.getAbsolutePath(), android.widget.Toast.LENGTH_LONG).show();
            } else {
                boolean moved2 = !curPath.equals(path);
                String from = moved2 ? path : DataFolder.originOf(a, ff);
                boolean left = !origin.isEmpty() && new File(origin).isFile() && !new File(origin).equals(ff);
                StringBuilder tb = new StringBuilder("Saved to Vault.");
                if (!from.isEmpty() && !from.equals(ff.getAbsolutePath())) tb.append("\nFrom: ").append(from);
                tb.append("\nTo: ").append(ff.getAbsolutePath());
                if (left) tb.append("\nOriginal could not be deleted: ").append(origin);
                android.widget.Toast.makeText(a, tb.toString(), android.widget.Toast.LENGTH_LONG).show();
            }
            if (after != null) after.run();
            return true;
        }, null);
    }
}
