package com.example.twobuttons;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.pdf.PdfRenderer;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

public class MarkedFilesActivity extends BaseActivity {

    @Override
    protected int navIndex() { return pickMode ? -1 : 2; }

    static class Item {
        final String path;
        final Map<Integer, String> marks;
        int total = -1;
        String size = "", date = "";
        String refName = "", stage = "";    // the name the user gave the document when uploading it
        LegalStore.Doc doc;                 // the uploaded-document record behind this file (null for plain marked PDFs)
        boolean grouped;                    // one of several files on a single card
        String label = "";                  // the name shown for this file inside a multi-file card
        final List<Item> extras = new ArrayList<>();   // further files of the same document group: shown on this ONE card

        Item(String path, Map<Integer, String> marks) {
            this.path = path;
            this.marks = marks;
        }
    }

    private final List<Item> all = new ArrayList<>();
    private final List<Item> items = new ArrayList<>();
    private final List<Object> rows = new ArrayList<>();   // what the list shows: a GeneralGroup header, then its cards when open, then case cards
    private final java.util.Set<String> pickOpen = new java.util.HashSet<>();   // pick mode: categories start closed, state not saved
    private boolean generalOpen;                          // General Document Vault group expanded?
    private BaseAdapter adapter;

    /** The single main card that holds every document attached to the General Document Vault. */
    static class GeneralGroup {
        final List<Item> members = new ArrayList<>();
        boolean open;
    }

    /** Small heading inside the open General Document Vault card: the "General card category Name" (e.g. MCD). */
    static class CatHeader {
        final String name;
        final int count;
        final boolean open;
        final boolean sub;      // a sub-category heading inside a category
        final String key;       // what is remembered as open / closed
        final List<Item> cards; // every card under this heading (for "View all as one PDF")
        CatHeader(String name, int count, boolean open) { this(name, count, open, false, name, null); }
        CatHeader(String name, int count, boolean open, List<Item> cards) { this(name, count, open, false, name, cards); }
        CatHeader(String name, int count, boolean open, boolean sub, String key, List<Item> cards) {
            this.name = name; this.count = count; this.open = open; this.sub = sub; this.key = key; this.cards = cards;
        }
    }

    /** One main card per case (matter): holds every document attached to that case, same look as the General Document Vault card. */
    static class CaseGroup {
        final String matter;
        final List<Item> members = new ArrayList<>();
        boolean open;
        CaseGroup(String matter) { this.matter = matter; }
    }

    private GeneralGroup curGroup;          // the General Document Vault card in the list (null = none)
    private int generalEnd = -1;            // index of the last row that belongs to it
    private FrameLayout pinHolder;          // copy of its header, pinned on top while its cards scroll
    private boolean pinShown;
    private boolean pinStale;               // rows were rebuilt: pin header must be rebuilt, but without hiding the pin
    private ListView listView;
    private TextView status;
    private EditText search;
    private TextView filterBadge;
    private final java.util.Map<String, java.util.Set<String>> facetSel = new java.util.LinkedHashMap<>();   // facet -> ticked values (empty = no filter)
    private MarkStore store;
    private boolean pickMode;                 // opened from a shared file: choose the card the file joins
    private String pickedDocId = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        pickMode = getIntent().getBooleanExtra("pick_doc", false);
        setTitle(pickMode ? "Select document" : "Document Vault");
        store = new MarkStore(this);
        generalOpen = getSharedPreferences("vault_ui", MODE_PRIVATE).getBoolean("general_open", false);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(16, 16, 16, 16);

        search = new RoundEdit(this);
        FieldStyle.hint(search, "Search file name, path or category");
        search.setSingleLine(true);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { applyFilter(); }
        });

        status = new TextView(this);
        status.setPadding(0, 8, 0, 12);

        adapter = new ItemAdapter();
        ListView list = new ListView(this);
        listView = list;
        list.setAdapter(adapter);
        list.setDivider(null);
        list.setDividerHeight(0);
        list.setOnItemClickListener((parent, view, pos, id) -> {
            if (pickMode || pos >= rows.size() || !(rows.get(pos) instanceof Item)) return;
            openMarker(((Item) rows.get(pos)).path, null, null);
        });

        Button addCase = LegalUi.outlineButton(this, "+  Add Case");
        addCase.setOnClickListener(v -> startActivity(new Intent(this, NewCaseActivity.class)));
        LinearLayout.LayoutParams addLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        addLp.bottomMargin = CaseViews.dp(this, 8);
        if (!pickMode) root.addView(addCase, addLp);
        FrameLayout searchRow = new FrameLayout(this);
        searchRow.addView(search, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        search.setPadding(search.getPaddingLeft(), search.getPaddingTop(), CaseViews.dp(this, 52), search.getPaddingBottom());
        FrameLayout filterBtn = new FrameLayout(this);
        filterBtn.setContentDescription("Filter");
        ImageView fi = CaseViews.iconPlain(this, R.drawable.ic_sliders, AppTheme.accent(this), 24);
        filterBtn.addView(fi, new FrameLayout.LayoutParams(CaseViews.dp(this, 24), CaseViews.dp(this, 24), Gravity.CENTER));
        filterBadge = new TextView(this);
        filterBadge.setTextSize(9);
        filterBadge.setTextColor(Color.WHITE);
        filterBadge.setGravity(Gravity.CENTER);
        filterBadge.setTypeface(null, Typeface.BOLD);
        filterBadge.setBackground(CaseViews.box(this, 0xFFD32F2F, 8, 0xFFD32F2F, 0));
        filterBadge.setVisibility(View.GONE);
        FrameLayout.LayoutParams badgeLp = new FrameLayout.LayoutParams(CaseViews.dp(this, 16), CaseViews.dp(this, 16), Gravity.TOP | Gravity.END);
        badgeLp.topMargin = CaseViews.dp(this, 2);
        badgeLp.rightMargin = CaseViews.dp(this, 2);
        filterBtn.addView(filterBadge, badgeLp);
        filterBtn.setOnClickListener(v -> showFilterDialog());
        FrameLayout.LayoutParams btnLp = new FrameLayout.LayoutParams(CaseViews.dp(this, 48), CaseViews.dp(this, 48), Gravity.END | Gravity.CENTER_VERTICAL);
        btnLp.rightMargin = CaseViews.dp(this, 2);
        searchRow.addView(filterBtn, btnLp);
        root.addView(searchRow, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        root.addView(status, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        FrameLayout listFrame = new FrameLayout(this);
        listFrame.addView(list, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        pinHolder = new FrameLayout(this);
        pinHolder.setBackgroundColor(AppTheme.bg(this));
        pinHolder.setVisibility(View.GONE);
        listFrame.addView(pinHolder, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.TOP));
        list.setOnScrollListener(new android.widget.AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(android.widget.AbsListView v, int st) { }
            @Override public void onScroll(android.widget.AbsListView v, int first, int vis, int total) { updatePin(); }
        });
        root.addView(listFrame, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        list.setClipToPadding(false);
        list.setPadding(0, 0, 0, CaseViews.dp(this, pickMode ? 8 : 84));   // keep the last rows clear of the + button

        TextView fab = new TextView(this);
        fab.setText("+");
        fab.setTextSize(30);
        fab.setTextColor(0xFFFFFFFF);
        fab.setGravity(Gravity.CENTER);
        fab.setBackground(CaseViews.box(this, AppTheme.accent(this), 30, 0, 0));
        fab.setContentDescription("Add case");
        fab.setOnClickListener(v -> startActivity(new Intent(this, NewCaseActivity.class)));

        FrameLayout frame = new FrameLayout(this);
        frame.addView(root, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        FrameLayout.LayoutParams fl = new FrameLayout.LayoutParams(
                CaseViews.dp(this, 60), CaseViews.dp(this, 60), Gravity.BOTTOM | Gravity.END);
        fl.setMargins(0, 0, CaseViews.dp(this, 20), CaseViews.dp(this, 24));
        if (!pickMode) frame.addView(fab, fl);
        if (pickMode) {
            // Confirm / Cancel replace the tab bar until the choice is made
            LinearLayout bar = new LinearLayout(this);
            bar.setOrientation(LinearLayout.HORIZONTAL);
            bar.setPadding(CaseViews.dp(this, 12), CaseViews.dp(this, 8), CaseViews.dp(this, 12), CaseViews.dp(this, 10));
            Button cancel = LegalUi.outlineButton(this, "Cancel");
            cancel.setOnClickListener(v -> { setResult(RESULT_CANCELED); finish(); });
            Button ok = new Button(this);
            ok.setText("Confirm");
            ok.setAllCaps(false);
            ok.setTextColor(0xFFFFFFFF);
            ok.setBackground(CaseViews.box(this, AppTheme.accent(this), 12, 0, 0));
            ok.setOnClickListener(v -> {
                if (pickedDocId.isEmpty()) {
                    android.widget.Toast.makeText(this, "Select a document first", android.widget.Toast.LENGTH_SHORT).show();
                    return;
                }
                setResult(RESULT_OK, new Intent().putExtra("doc_id", pickedDocId));
                finish();
            });
            LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            bl.rightMargin = CaseViews.dp(this, 6);
            LinearLayout.LayoutParams bl2 = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            bl2.leftMargin = CaseViews.dp(this, 6);
            bar.addView(cancel, bl);
            bar.addView(ok, bl2);
            root.addView(bar, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        }
        setContentView(frame);
    }

    @Override
    protected void onResume() {
        super.onResume();
        reload();
    }

    private void reload() {
        pendingCats = getSharedPreferences("pdf_gen_cat", MODE_PRIVATE);
        pendingSubs = getSharedPreferences("pdf_gen_sub", MODE_PRIVATE);
        // File.exists() per marked PDF is disk work; keep it off the UI thread so the tab opens instantly.
        new Thread(() -> {
            final List<Item> loaded = readAll();
            runOnUiThread(() -> {
                if (isFinishing()) return;
                all.clear();
                all.addAll(loaded);
                applyFilter();
            });
        }).start();
    }

    private void loadAll() {
        all.clear();
        all.addAll(readAll());
    }

    private List<Item> readAll() {
        List<Item> out = new ArrayList<>();
        Map<String, Map<Integer, String>> everything = store.everything();
        List<String> paths = new ArrayList<>();
        for (String p : everything.keySet()) {
            Map<Integer, String> m = everything.get(p);
            if (new File(p).exists() && m != null && !m.isEmpty()) paths.add(p);
        }
        Collections.sort(paths, (a, b) ->
                new File(a).getName().compareToIgnoreCase(new File(b).getName()));
        java.text.DateFormat df = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM);
        // uploaded documents: the stored file's URI -> the document record (it holds the reference name)
        Map<String, LegalStore.Doc> byUri = new java.util.HashMap<>();
        for (LegalStore.Doc d : new LegalStore(this).docs()) {
            if (!d.uri.isEmpty() && !byUri.containsKey(d.uri)) byUri.put(d.uri, d);
            for (String u : d.more) if (!byUri.containsKey(u)) byUri.put(u, d);
        }
        for (String p : paths) {
            Item n = new Item(p, everything.get(p));
            File f = new File(p);
            n.total = totalPages(p);
            try {
                LegalStore.Doc d = byUri.get(PhotoFlow.uri(this, f).toString());
                if (d != null) { n.refName = d.name; n.stage = d.stage; n.doc = d; }
            } catch (Exception ignored) { }
            n.size = android.text.format.Formatter.formatShortFileSize(this, f.length());
            n.date = df.format(new java.util.Date(f.lastModified()));
            out.add(n);
        }
        // files saved together in one document (Add to an existing document) are ONE card, not one card per file
        Map<String, Item> lead = new java.util.HashMap<>();
        List<Item> merged = new ArrayList<>();
        for (Item n : out) {
            if (n.doc == null || n.doc.more.isEmpty()) { merged.add(n); continue; }
            Item head = lead.get(n.doc.id);
            if (head == null) { lead.put(n.doc.id, n); merged.add(n); continue; }
            boolean nIsFirst = false;
            try { nIsFirst = PhotoFlow.uri(this, new File(n.path)).toString().equals(n.doc.uri); } catch (Exception ignored) { }
            if (nIsFirst) {                       // the document's own first file leads its card
                n.extras.add(head);
                n.extras.addAll(head.extras);
                head.extras.clear();
                lead.put(n.doc.id, n);
                merged.set(merged.indexOf(head), n);
            } else {
                head.extras.add(n);
            }
        }
        for (Item h : merged) {
            if (h.extras.isEmpty()) continue;
            h.grouped = true;
            for (Item x : h.extras) x.grouped = true;
        }
        // files inside one card follow the document's own order (drag-drop changes it)
        for (int mi = 0; mi < merged.size(); mi++) {
            Item h = merged.get(mi);
            if (h.extras.isEmpty() || h.doc == null) continue;
            final List<String> docOrder = new ArrayList<>();
            docOrder.add(h.doc.uri);
            docOrder.addAll(h.doc.more);
            List<Item> grp = new ArrayList<>();
            grp.add(h);
            grp.addAll(h.extras);
            Collections.sort(grp, (x, y) -> {
                int a = docOrder.indexOf(uriOf(x)), b = docOrder.indexOf(uriOf(y));
                if (a < 0) a = Integer.MAX_VALUE;
                if (b < 0) b = Integer.MAX_VALUE;
                return a == b ? 0 : (a < b ? -1 : 1);
            });
            for (Item x : grp) x.extras.clear();
            Item head = grp.get(0);
            head.extras.addAll(grp.subList(1, grp.size()));
            merged.set(mi, head);
        }
        // cards follow the order the user dragged them into; new cards keep the name order after those
        final List<String> saved = savedOrder();
        if (!saved.isEmpty()) {
            Collections.sort(merged, (x, y) -> {
                int a = saved.indexOf(orderKey(x)), b = saved.indexOf(orderKey(y));
                if (a < 0) a = Integer.MAX_VALUE;
                if (b < 0) b = Integer.MAX_VALUE;
                return a == b ? 0 : (a < b ? -1 : 1);
            });
        }
        return merged;
    }

    private String uriOf(Item x) {
        try { return PhotoFlow.uri(this, new File(x.path)).toString(); } catch (Exception e) { return ""; }
    }

    private static String orderKey(Item it) {
        return it.doc != null ? "doc:" + it.doc.id : it.path;
    }

    private List<String> savedOrder() {
        String s = getSharedPreferences("vault_order", MODE_PRIVATE).getString("order", "");
        return s.isEmpty() ? new ArrayList<String>() : new ArrayList<>(java.util.Arrays.asList(s.split("\n")));
    }

    /** Drag-drop of a whole card: it takes the place of the card it was dropped on, and the order is kept. */
    private void moveCard(String fromKey, String toKey) {
        List<String> keys = new ArrayList<>();
        for (Item x : all) keys.add(orderKey(x));
        int i = keys.indexOf(fromKey), j = keys.indexOf(toKey);
        if (i < 0 || j < 0 || i == j) return;
        keys.add(j, keys.remove(i));
        getSharedPreferences("vault_order", MODE_PRIVATE).edit().putString("order", TextUtils.join("\n", keys)).apply();
        Item moved = all.remove(i);
        all.add(j, moved);
        applyFilter();
    }

    /** While dragging near the top / bottom edge of the list, scroll it. */
    private void autoScroll(View v, android.view.DragEvent ev) {
        if (listView == null) return;
        int[] lv = new int[2], vv = new int[2];
        listView.getLocationOnScreen(lv);
        v.getLocationOnScreen(vv);
        float y = vv[1] + ev.getY();
        int edge = CaseViews.dp(this, 70), step = CaseViews.dp(this, 30);
        if (y < lv[1] + edge) listView.smoothScrollBy(-step, 0);
        else if (y > lv[1] + listView.getHeight() - edge) listView.smoothScrollBy(step, 0);
    }

    private boolean startCardDrag(View root, Item it) {
        android.content.ClipData cd = android.content.ClipData.newPlainText("card", it.path);
        return root.startDragAndDrop(cd, new View.DragShadowBuilder(root), new Object[]{"card", orderKey(it)}, 0);
    }

    private void applyFilter() {
        String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        items.clear();
        for (Item it : all) {
            if (pickMode && it.doc == null) continue;          // only saved documents can take the shared file
            if (pickMode && getIntent().getBooleanExtra("pick_general_only", false) && !isGeneral(it)) continue;
            if (!passesFacets(it, facetSel)) continue;
            if (q.isEmpty() || matches(it, q)) items.add(it);
        }
        int nf = activeFacetCount();
        if (filterBadge != null) { filterBadge.setText(String.valueOf(nf)); filterBadge.setVisibility(nf > 0 ? View.VISIBLE : View.GONE); }
        status.setText((pickMode ? "Select the document the shared file(s) join  \u2022  " : "") + items.size() + " marked files" + (q.isEmpty() ? "" : "  \u2022  filtered by \"" + q + "\"") + (nf > 0 ? "  \u2022  " + nf + " filter" + (nf == 1 ? "" : "s") : ""));
        buildRows(q);
        adapter.notifyDataSetChanged();
    }

    /** True when the card is attached to no case, i.e. it belongs to the General Document Vault. */
    private boolean isGeneral(Item it) {
        String m = getSharedPreferences("pdf_matters", MODE_PRIVATE).getString(it.path, "");
        return m.isEmpty() || m.equals("[]") || m.equals(MatterPicker.VAULT) || m.equals("General Document Vault");
    }

    private static android.content.SharedPreferences pendingCats;     // path -> category chosen in the share sheet
    private static android.content.SharedPreferences pendingSubs;     // path -> sub-category chosen in the share sheet

    private static String genSubOf(Item it) {
        String c = it.doc != null && it.doc.genSub != null ? it.doc.genSub.trim() : "";
        if (c.isEmpty() && it.doc == null && pendingSubs != null) c = pendingSubs.getString(it.path, "").trim();
        return c;
    }

    private static String genCatOf(Item it) {
        String c = it.doc != null && it.doc.genCat != null ? it.doc.genCat.trim() : "";
        if (c.isEmpty() && it.doc == null && pendingCats != null) c = pendingCats.getString(it.path, "").trim();
        return c;
    }

    /** One General Document Vault card (with arrow) on top; its cards show only when it is open.
     *  Inside it, cards sit under their "General card category Name" (MCD, ...). Case cards follow as before. */
    private void buildRows(String q) {
        rows.clear();
        curGroup = null;
        generalEnd = -1;
        GeneralGroup g = new GeneralGroup();
        List<Item> others = new ArrayList<>();
        for (Item it : items) { if (isGeneral(it)) g.members.add(it); else others.add(it); }
        // searching or choosing a document must show the matching cards, so the group opens by itself then
        g.open = generalOpen || !q.isEmpty() || pickMode;
        if (!g.members.isEmpty()) {
            curGroup = g;
            rows.add(g);
            if (g.open) {
                boolean anyCat = false;
                for (Item m : g.members) if (!genCatOf(m).isEmpty()) anyCat = true;
                if (!anyCat) {
                    rows.addAll(g.members);
                } else {
                    // categories follow the order the user dragged them into (saved list), new ones after, A-Z
                    final List<String> ord = catOrder(g.members);
                    java.util.TreeMap<String, List<Item>> by = new java.util.TreeMap<>((x, y) -> {
                        int a = ord.indexOf(catKey(x)), b = ord.indexOf(catKey(y));
                        return a == b ? 0 : (a < b ? -1 : 1);
                    });
                    List<Item> none = new ArrayList<>();
                    for (Item m : g.members) {
                        String c = genCatOf(m);
                        if (c.isEmpty()) { none.add(m); continue; }
                        List<Item> l = by.get(c);
                        if (l == null) { l = new ArrayList<>(); by.put(c, l); }
                        l.add(m);
                    }
                    boolean forceOpen = !q.isEmpty();   // searching must show the matches; picking starts with every category closed
                    java.util.Set<String> openCats = openCatSet();
                    for (java.util.Map.Entry<String, List<Item>> e : by.entrySet()) {
                        String nm = genCatOf(e.getValue().get(0));
                        boolean o = forceOpen || openCats.contains(catKey(nm));
                        rows.add(new CatHeader(nm, e.getValue().size(), o, e.getValue()));
                        if (o) addWithSubs(nm, e.getValue(), forceOpen);
                    }
                    if (!none.isEmpty()) {
                        boolean o = forceOpen || openCats.contains(catKey("No category"));
                        rows.add(new CatHeader("No category", none.size(), o, none));
                        if (o) rows.addAll(none);
                    }
                }
            }
            generalEnd = rows.size() - 1;
        }
        // every case gets its own card (folder icon, case name, document count, arrow); its documents show when it is open
        java.util.LinkedHashMap<String, CaseGroup> byCase = new java.util.LinkedHashMap<>();
        for (Item it : others) {
            String mk = DocEdit.matterOf(this, it.path);
            CaseGroup cg = byCase.get(mk);
            if (cg == null) { cg = new CaseGroup(mk); byCase.put(mk, cg); }
            cg.members.add(it);
        }
        java.util.Set<String> openCases = openCaseSet();
        for (CaseGroup cg : byCase.values()) {
            cg.open = openCases.contains(cg.matter) || !q.isEmpty() || pickMode;
            rows.add(cg);
            if (cg.open) rows.addAll(cg.members);
        }
        // rows rebuilt (also on screen off/on): the pin keeps showing, its header is swapped in place (no hide/show = no blink)
        pinStale = true;
        if (listView != null) listView.post(this::updatePin);
    }

    /** Cards of one open category: those without a sub-category first, then one small heading per sub-category. */
    private void addWithSubs(String cat, List<Item> cards, boolean forceOpen) {
        boolean any = false;
        for (Item m : cards) if (!genSubOf(m).isEmpty()) any = true;
        if (!any) { rows.addAll(cards); return; }
        final List<String> ord = new GenSubCatStore(this).list(cat);
        java.util.TreeMap<String, List<Item>> by = new java.util.TreeMap<>((x, y) -> {
            int a = subIndex(ord, x), b = subIndex(ord, y);
            if (a == b) return x.compareToIgnoreCase(y);
            return a < b ? -1 : 1;
        });
        List<Item> none = new ArrayList<>();
        for (Item m : cards) {
            String s = genSubOf(m);
            if (s.isEmpty()) { none.add(m); continue; }
            List<Item> l = by.get(s);
            if (l == null) { l = new ArrayList<>(); by.put(s, l); }
            l.add(m);
        }
        rows.addAll(none);
        java.util.Set<String> openCats = openCatSet();
        for (java.util.Map.Entry<String, List<Item>> e : by.entrySet()) {
            String nm = genSubOf(e.getValue().get(0));
            String key = catKey(cat) + "/" + catKey(nm);
            boolean o = forceOpen || openCats.contains(catKey(key));
            rows.add(new CatHeader(nm, e.getValue().size(), o, true, key, e.getValue()));
            if (o) rows.addAll(e.getValue());
        }
    }

    private static int subIndex(List<String> ord, String name) {
        for (int i = 0; i < ord.size(); i++) if (ord.get(i).equalsIgnoreCase(name)) return i;
        return Integer.MAX_VALUE;
    }

    /** While the open General Document Vault cards scroll, its header stays pinned on top (tap = close it). */
    private void updatePin() {
        if (pinHolder == null || listView == null) return;
        int first = listView.getFirstVisiblePosition();
        View c0 = listView.getChildAt(0);
        // pinned from the first pixel the real header scrolls off the top, so it never looks cut off
        boolean headerClipped = first >= 1 || (c0 != null && c0.getTop() < 0);
        boolean show = curGroup != null && curGroup.open && headerClipped && first <= generalEnd;
        if (!show) {
            if (pinShown || pinHolder.getVisibility() != View.GONE) {
                pinHolder.setVisibility(View.GONE);
                pinHolder.removeAllViews();
                pinShown = false;
            }
            return;
        }
        if (pinShown && !pinStale) return;
        View hv = generalHeader(curGroup, () -> {
            toggleGeneral();
            if (listView != null) listView.setSelection(0);
        });
        int w = pinHolder.getWidth();
        pinHolder.removeAllViews();
        pinHolder.addView(hv);
        if (w > 0) {      // size it right now: a header swapped in mid-layout must not be blank for a frame
            hv.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            hv.layout(0, 0, hv.getMeasuredWidth(), hv.getMeasuredHeight());
        }
        pinHolder.setVisibility(View.VISIBLE);
        pinShown = true;
        pinStale = false;
        // updatePin can run inside the list's own layout pass: the new header would get no size (blank box). Lay it out again.
        pinHolder.post(() -> { pinHolder.requestLayout(); pinHolder.invalidate(); });
    }

    /** Category names (as typed) in display order: saved list first, then any other name A-Z. */
    private List<String> catNamesOrdered(List<Item> members) {
        List<String> out = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (String n : new GeneralCatStore(this).list()) if (seen.add(catKey(n))) out.add(n);
        java.util.TreeMap<String, String> extra = new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (Item m : members) { String c = genCatOf(m); if (!c.isEmpty() && !seen.contains(catKey(c))) extra.put(c, c); }
        out.addAll(extra.values());
        return out;
    }

    /** Same order as catNamesOrdered, as lower-case keys (what the row sort compares). */
    private List<String> catOrder(List<Item> members) {
        List<String> k = new ArrayList<>();
        for (String n : catNamesOrdered(members)) k.add(catKey(n));
        return k;
    }

    /** Long-press drag of a category card: it takes the place of the category it is dropped on; order is saved. */
    private void moveCat(String from, String to) {
        if (curGroup == null || catKey(from).equals(catKey(to))) return;
        List<String> names = catNamesOrdered(curGroup.members);
        int i = -1, j = -1;
        for (int x = 0; x < names.size(); x++) {
            if (catKey(names.get(x)).equals(catKey(from))) i = x;
            if (catKey(names.get(x)).equals(catKey(to))) j = x;
        }
        if (i < 0 || j < 0) return;
        names.add(j, names.remove(i));
        new GeneralCatStore(this).setOrder(names);
        buildRows(search.getText().toString().trim().toLowerCase(Locale.ROOT));
        adapter.notifyDataSetChanged();
    }

    private static String catKey(String name) { return name.trim().toLowerCase(Locale.ROOT); }

    private java.util.Set<String> openCatSet() {
        if (pickMode) return new java.util.HashSet<>(pickOpen);
        return new java.util.HashSet<>(getSharedPreferences("vault_ui", MODE_PRIVATE)
                .getStringSet("gen_cat_open", new java.util.HashSet<String>()));
    }

    private void toggleCat(String name) {
        java.util.Set<String> s = openCatSet();
        String k = catKey(name);
        if (!s.remove(k)) s.add(k);
        if (pickMode) { pickOpen.clear(); pickOpen.addAll(s); }
        else getSharedPreferences("vault_ui", MODE_PRIVATE).edit().putStringSet("gen_cat_open", s).apply();
        buildRows(search.getText().toString().trim().toLowerCase(Locale.ROOT));
        adapter.notifyDataSetChanged();
    }

    private java.util.Set<String> openCaseSet() {
        return new java.util.HashSet<>(getSharedPreferences("vault_ui", MODE_PRIVATE)
                .getStringSet("case_open", new java.util.HashSet<String>()));
    }

    private void toggleCase(String matter) {
        java.util.Set<String> s = openCaseSet();
        if (!s.remove(matter)) s.add(matter);
        getSharedPreferences("vault_ui", MODE_PRIVATE).edit().putStringSet("case_open", s).apply();
        buildRows(search.getText().toString().trim().toLowerCase(Locale.ROOT));
        adapter.notifyDataSetChanged();
    }

    /** Main card of one case: same look as the General Document Vault card. */
    private View caseHeader(final CaseGroup g) {
        final MarkedFilesActivity c = this;
        LinearLayout outer = new LinearLayout(c);
        outer.setPadding(0, CaseViews.dp(c, 5), 0, CaseViews.dp(c, 5));
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(CaseViews.dp(c, 14), CaseViews.dp(c, 14), CaseViews.dp(c, 14), CaseViews.dp(c, 14));
        card.setBackground(CaseViews.box(c, AppTheme.card(c), 16, AppTheme.cardStroke(c), 1));
        final String fkey = "case:" + g.matter;
        card.addView(CaseViews.icon(c, R.drawable.ic_folder, folderTint(fkey), 30));
        LinearLayout tx = new LinearLayout(c);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.setPadding(CaseViews.dp(c, 12), 0, CaseViews.dp(c, 8), 0);
        tx.addView(CaseViews.text(c, g.matter, 16, AppTheme.text(c), true));
        int n = g.members.size();
        tx.addView(CaseViews.text(c, n + (n == 1 ? " document" : " documents"), 12, AppTheme.sub(c), false));
        card.addView(tx, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        DiaryStore.HCase hc = null;                 // edit icon: only where the matter is a saved case
        for (DiaryStore.HCase x : new DiaryStore(c).cases()) if (x.title().equals(g.matter)) { hc = x; break; }
        if (hc != null && !pickMode) {
            final String caseId = hc.id;
            ImageView edit = CaseViews.icon(c, R.drawable.ic_edit, AppTheme.accent(c), 22);
            edit.setPadding(CaseViews.dp(c, 5), CaseViews.dp(c, 5), CaseViews.dp(c, 5), CaseViews.dp(c, 5));
            edit.setContentDescription("Edit case");
            edit.setOnClickListener(v -> {
                Intent ei = new Intent(c, NewCaseActivity.class);
                ei.putExtra(NewCaseActivity.EXTRA_EDIT_CASE, caseId);
                startActivity(ei);
            });
            card.addView(edit, new LinearLayout.LayoutParams(CaseViews.dp(c, 36), CaseViews.dp(c, 36)));
        }
        ImageView arrow = CaseViews.icon(c, R.drawable.ic_expand_more, AppTheme.accent(c), 28);
        arrow.setRotation(g.open ? 180f : 0f);
        arrow.setContentDescription((g.open ? "Collapse " : "Expand ") + g.matter);
        card.addView(arrow, new LinearLayout.LayoutParams(CaseViews.dp(c, 32), CaseViews.dp(c, 32)));
        card.setOnClickListener(v -> toggleCase(g.matter));
        if (!pickMode) card.setOnLongClickListener(v -> {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            pickFolderColor(fkey, g.matter);
            return true;
        });
        outer.addView(card, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return outer;
    }

    private void toggleGeneral() {
        generalOpen = !generalOpen;
        getSharedPreferences("vault_ui", MODE_PRIVATE).edit().putBoolean("general_open", generalOpen).apply();
        buildRows(search.getText().toString().trim().toLowerCase(Locale.ROOT));
        adapter.notifyDataSetChanged();
    }

    /** The main card: folder icon, "General Document Vault", how many documents, and the dropdown arrow. */
    private View generalHeader(final GeneralGroup g) { return generalHeader(g, this::toggleGeneral); }

    private View generalHeader(final GeneralGroup g, final Runnable onTap) {
        final MarkedFilesActivity c = this;
        LinearLayout outer = new LinearLayout(c);
        outer.setPadding(0, CaseViews.dp(c, 5), 0, CaseViews.dp(c, 5));
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(CaseViews.dp(c, 14), CaseViews.dp(c, 14), CaseViews.dp(c, 14), CaseViews.dp(c, 14));
        card.setBackground(CaseViews.box(c, AppTheme.card(c), 16, AppTheme.cardStroke(c), 1));
        card.addView(CaseViews.icon(c, R.drawable.ic_folder, folderTint("general"), 30));
        LinearLayout tx = new LinearLayout(c);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.setPadding(CaseViews.dp(c, 12), 0, CaseViews.dp(c, 8), 0);
        tx.addView(CaseViews.text(c, "General Document Vault", 16, AppTheme.text(c), true));
        int n = g.members.size();
        tx.addView(CaseViews.text(c, n + (n == 1 ? " document" : " documents"), 12, AppTheme.sub(c), false));
        card.addView(tx, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        ImageView arrow = CaseViews.icon(c, R.drawable.ic_expand_more, AppTheme.accent(c), 28);
        arrow.setRotation(g.open ? 180f : 0f);
        arrow.setContentDescription(g.open ? "Collapse General Document Vault" : "Expand General Document Vault");
        card.addView(arrow, new LinearLayout.LayoutParams(CaseViews.dp(c, 32), CaseViews.dp(c, 32)));
        card.setOnClickListener(v -> onTap.run());
        if (!pickMode) card.setOnLongClickListener(v -> {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            pickFolderColor("general", "General Document Vault");
            return true;
        });
        outer.addView(card, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return outer;
    }

    /** Heading of one "General card category Name" inside the open General Document Vault card. */
    private View catHeaderView(final CatHeader h) {
        final MarkedFilesActivity c = this;
        LinearLayout outer = new LinearLayout(c);
        outer.setPadding(CaseViews.dp(c, h.sub ? 36 : 12), CaseViews.dp(c, 5), 0, CaseViews.dp(c, 5));
        LinearLayout card = new LinearLayout(c);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(CaseViews.dp(c, 12), CaseViews.dp(c, 10), CaseViews.dp(c, 12), CaseViews.dp(c, 10));
        card.setBackground(CaseViews.box(c, AppTheme.card(c), 14, AppTheme.cardStroke(c), 1));
        final String fkey = h.sub ? "sub:" + h.key : "cat:" + catKey(h.name);
        card.addView(CaseViews.icon(c, R.drawable.ic_folder, folderTint(fkey), 22));
        LinearLayout tx = new LinearLayout(c);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.setPadding(CaseViews.dp(c, 10), 0, CaseViews.dp(c, 8), 0);
        tx.addView(CaseViews.text(c, h.name, 15, AppTheme.text(c), true));
        tx.addView(CaseViews.text(c, h.count + (h.count == 1 ? " card" : " cards"), 12, AppTheme.sub(c), false));
        card.addView(tx, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        if (!pickMode && h.cards != null && !h.cards.isEmpty()) {
            // one button: every card under this heading (images and PDFs) joined and opened as one PDF
            LinearLayout merge = new LinearLayout(c);
            merge.setGravity(Gravity.CENTER);
            merge.setBackground(CaseViews.box(c, 0x22E5484D, 12, 0x33E5484D, 1));
            merge.addView(CaseViews.icon(c, R.drawable.ic_pdf, DocFileCard.PDF_RED, 20));
            merge.setContentDescription("View all cards of " + h.name + " as one PDF");
            merge.setOnClickListener(v -> viewCardsAsOnePdf(h.name, h.cards));
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(CaseViews.dp(c, 40), CaseViews.dp(c, 40));
            mlp.rightMargin = CaseViews.dp(c, 8);
            card.addView(merge, mlp);
        }
        ImageView arrow = CaseViews.icon(c, R.drawable.ic_expand_more, AppTheme.accent(c), 24);
        arrow.setRotation(h.open ? 180f : 0f);
        arrow.setContentDescription((h.open ? "Collapse " : "Expand ") + h.name);
        card.addView(arrow, new LinearLayout.LayoutParams(CaseViews.dp(c, 28), CaseViews.dp(c, 28)));
        card.setOnClickListener(v -> toggleCat(h.key));
        if (!pickMode && !h.sub && !h.name.equals("No category")) {
            card.setOnLongClickListener(v -> {
                v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                return v.startDragAndDrop(android.content.ClipData.newPlainText("cat", h.name),
                        new View.DragShadowBuilder(v), new Object[]{"cat", h.name}, 0);
            });
            card.setOnDragListener((vw, ev) -> {
                Object st = ev.getLocalState();
                boolean mine = st instanceof Object[] && ((Object[]) st).length == 2 && "cat".equals(((Object[]) st)[0]);
                switch (ev.getAction()) {
                    case android.view.DragEvent.ACTION_DRAG_STARTED: return mine;
                    case android.view.DragEvent.ACTION_DRAG_ENTERED: vw.setAlpha(0.5f); return true;
                    case android.view.DragEvent.ACTION_DRAG_LOCATION: c.autoScroll(vw, ev); return true;
                    case android.view.DragEvent.ACTION_DRAG_EXITED: vw.setAlpha(1f); return true;
                    case android.view.DragEvent.ACTION_DROP:
                        vw.setAlpha(1f);
                        if (mine) {
                            String from = (String) ((Object[]) st)[1];
                            // held and let go on the same folder = no move: offer the folder colors instead
                            if (catKey(from).equals(catKey(h.name))) c.pickFolderColor(fkey, h.name);
                            else c.moveCat(from, h.name);
                        }
                        return true;
                    case android.view.DragEvent.ACTION_DRAG_ENDED: vw.setAlpha(1f); return true;
                    default: return false;
                }
            });
        }
        if (!pickMode && (h.sub || h.name.equals("No category"))) card.setOnLongClickListener(v -> {
            v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
            pickFolderColor(fkey, h.name);
            return true;
        });
        outer.addView(card, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return outer;
    }

    /** Every file of every card under one heading (images and PDFs, in the order shown) as one PDF. */
    private void viewCardsAsOnePdf(String title, List<Item> cards) {
        List<android.net.Uri> us = new ArrayList<>();
        Map<String, Map<Integer, String>> pageMarks = new java.util.HashMap<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        try {
            for (Item cd : cards) {
                List<Item> fs = new ArrayList<>();
                fs.add(cd);
                fs.addAll(cd.extras);
                for (Item f : fs) {
                    if (f.path == null || !seen.add(f.path) || !new File(f.path).exists()) continue;
                    android.net.Uri u = PhotoFlow.uri(this, new File(f.path));
                    us.add(u);
                    pageMarks.put(u.toString(), f.marks);
                }
            }
        } catch (Exception e) {
            android.widget.Toast.makeText(this, "Cannot read these files", android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        DocFileCard.viewAsOnePdf(this, us, title, pageMarks);
    }

    // ---------- folder icon color (long-press a folder card) ----------

    private static final String[] FC_NAMES = {"Default", "\uD83D\uDD35 Blue", "\uD83D\uDD34 Red", "\uD83D\uDFE2 Green",
            "\uD83D\uDFE0 Orange", "\uD83D\uDFE1 Yellow", "\uD83D\uDFE3 Purple", "\uD83D\uDFE4 Brown", "\u26AA Grey"};
    private static final int[] FC_VALUES = {0, 0xFF1E6FE0, 0xFFE03131, 0xFF2F9E44,
            0xFFF08C00, 0xFFFAB005, 0xFF7048E8, 0xFF8D5A2B, 0xFF868E96};

    /** Folder icon color saved for this card, or the normal accent color. */
    private int folderTint(String key) {
        int v = getSharedPreferences("folder_colors", MODE_PRIVATE).getInt(key, 0);
        return v == 0 ? AppTheme.accent(this) : v;
    }

    private void pickFolderColor(final String key, String title) {
        int cur = getSharedPreferences("folder_colors", MODE_PRIVATE).getInt(key, 0);
        int sel = 0;
        for (int i = 0; i < FC_VALUES.length; i++) if (FC_VALUES[i] == cur) sel = i;
        PickerDialogs.optionSheet(this, "Folder icon color", title, java.util.Arrays.asList(FC_NAMES), sel, idx -> {
            android.content.SharedPreferences.Editor ed = getSharedPreferences("folder_colors", MODE_PRIVATE).edit();
            if (FC_VALUES[idx] == 0) ed.remove(key); else ed.putInt(key, FC_VALUES[idx]);
            ed.apply();
            buildRows(search.getText().toString().trim().toLowerCase(Locale.ROOT));
            adapter.notifyDataSetChanged();
        });
    }

    // ---------- filter box (sliders button next to the search box) ----------

    private static final String F_TYPE = "File type", F_MATTER = "Matter", F_CAT = "Category", F_STAGE = "Stage";

    private int activeFacetCount() {
        int n = 0;
        for (java.util.Set<String> v : facetSel.values()) if (!v.isEmpty()) n++;
        return n;
    }

    private String typeOf(Item x) {
        String n = new File(x.path).getName().toLowerCase(Locale.ROOT);
        if (n.endsWith(".pdf")) return "PDF";
        if (n.endsWith(".doc") || n.endsWith(".docx")) return "Word";
        if (n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp") || n.endsWith(".gif") || n.endsWith(".heic")) return "Image";
        return "Other";
    }

    /** Every value this card (all files on it) has for one facet. */
    private java.util.Set<String> facetValues(Item it, String facet) {
        java.util.Set<String> out = new TreeSet<>();
        List<Item> fs = new ArrayList<>();
        fs.add(it);
        fs.addAll(it.extras);
        if (facet.equals(F_STAGE)) {
            if (it.stage != null && !it.stage.trim().isEmpty()) out.add(it.stage.trim());
        } else if (facet.equals(F_CAT)) {
            String g = genCatOf(it);
            if (!g.isEmpty()) out.add(g);
            for (Item x : fs) for (String sub : x.marks.values()) if (sub != null && !sub.trim().isEmpty()) out.add(sub.trim());
        } else {
            for (Item x : fs) {
                if (facet.equals(F_TYPE)) out.add(typeOf(x));
                else {
                    String m = getSharedPreferences("pdf_matters", MODE_PRIVATE).getString(x.path, "");
                    if (m.isEmpty() || m.equals("[]") || m.equals(MatterPicker.VAULT)) m = "General Document Vault";
                    out.add(m);
                }
            }
        }
        return out;
    }

    private boolean passesFacets(Item it, java.util.Map<String, java.util.Set<String>> sel) {
        for (java.util.Map.Entry<String, java.util.Set<String>> e : sel.entrySet()) {
            if (e.getValue().isEmpty()) continue;
            boolean hit = false;
            for (String v : facetValues(it, e.getKey())) if (e.getValue().contains(v)) { hit = true; break; }
            if (!hit) return false;
        }
        return true;
    }

    private int countShown(java.util.Map<String, java.util.Set<String>> sel) {
        String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
        int n = 0;
        for (Item it : all) {
            if (pickMode && it.doc == null) continue;
            if (pickMode && getIntent().getBooleanExtra("pick_general_only", false) && !isGeneral(it)) continue;
            if (passesFacets(it, sel) && (q.isEmpty() || matches(it, q))) n++;
        }
        return n;
    }

    private void showFilterDialog() {
        final MarkedFilesActivity c = this;
        final String[] facets = {F_TYPE, F_MATTER, F_CAT, F_STAGE};
        // value -> number of cards having it, per facet (counts ignore the other filters, like a shop filter)
        final java.util.Map<String, java.util.TreeMap<String, Integer>> counts = new java.util.LinkedHashMap<>();
        for (String f : facets) {
            java.util.TreeMap<String, Integer> m = new java.util.TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            for (Item it : all) {
                if (pickMode && it.doc == null) continue;
                for (String v : facetValues(it, f)) { Integer o = m.get(v); m.put(v, o == null ? 1 : o + 1); }
            }
            counts.put(f, m);
        }
        final java.util.Map<String, java.util.Set<String>> work = new java.util.LinkedHashMap<>();
        for (String f : facets) {
            java.util.Set<String> cur = facetSel.get(f);
            work.put(f, cur == null ? new java.util.HashSet<String>() : new java.util.HashSet<>(cur));
        }
        final List<CheckBox> boxes = new ArrayList<>();
        final List<String[]> boxKey = new ArrayList<>();       // {facet, value} per box
        final TextView[] showBtn = new TextView[1];
        final TextView[] resetBtn = new TextView[1];
        final Runnable refresh = () -> {
            boolean any = false;
            for (java.util.Set<String> v : work.values()) if (!v.isEmpty()) { any = true; break; }
            if (resetBtn[0] != null) {
                resetBtn[0].setEnabled(any);
                resetBtn[0].setAlpha(any ? 1f : 0.4f);
            }
            int n = countShown(work);
            showBtn[0].setText("Show " + n + (n == 1 ? " file" : " files"));
        };

        LinearLayout panel = new LinearLayout(c);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(CaseViews.dp(c, 20), CaseViews.dp(c, 18), CaseViews.dp(c, 20), CaseViews.dp(c, 16));
        panel.setBackground(CaseViews.box(c, AppTheme.bg(c), 16, AppTheme.cardStroke(c), 1));

        LinearLayout head = new LinearLayout(c);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(CaseViews.text(c, "Filter", 18, AppTheme.text(c), true));
        head.addView(new View(c), new LinearLayout.LayoutParams(0, 1, 1f));
        ImageView close = CaseViews.iconPlain(c, R.drawable.ic_close, AppTheme.sub(c), 24);
        head.addView(close);
        panel.addView(head);

        LinearLayout acts = new LinearLayout(c);
        acts.setGravity(Gravity.CENTER_VERTICAL);
        TextView selAll = CaseViews.text(c, "Select all", 14, AppTheme.info(c), false);
        TextView dot = CaseViews.text(c, "  \u2022  ", 14, AppTheme.sub(c), false);
        TextView reset = CaseViews.text(c, "Reset", 14, AppTheme.info(c), false);
        acts.addView(selAll);
        acts.addView(dot);
        acts.addView(reset);
        resetBtn[0] = reset;
        panel.addView(acts, CaseViews.lp(c, 10, 6));

        ScrollView sv = new ScrollView(c);
        LinearLayout body = new LinearLayout(c);
        body.setOrientation(LinearLayout.VERTICAL);
        sv.addView(body);
        int shownFacets = 0;
        for (String f : facets) {
            java.util.TreeMap<String, Integer> m = counts.get(f);
            if (m.isEmpty()) continue;
            shownFacets++;
            TextView h = CaseViews.text(c, f, 13, AppTheme.sub(c), true);
            h.setPadding(0, CaseViews.dp(c, 12), 0, CaseViews.dp(c, 2));
            body.addView(h);
            for (java.util.Map.Entry<String, Integer> e : m.entrySet()) {
                final String facet = f, val = e.getKey();
                LinearLayout row = new LinearLayout(c);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(0, CaseViews.dp(c, 4), 0, CaseViews.dp(c, 4));
                CheckBox cb = new CheckBox(c);
                cb.setChecked(work.get(facet).contains(val));
                cb.setText(val);
                cb.setTextSize(15);
                cb.setTextColor(AppTheme.text(c));
                cb.setOnCheckedChangeListener((b, on) -> {
                    if (on) work.get(facet).add(val); else work.get(facet).remove(val);
                    refresh.run();
                });
                boxes.add(cb);
                boxKey.add(new String[]{facet, val});
                row.addView(cb, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
                row.addView(CaseViews.text(c, String.valueOf(e.getValue()), 14, AppTheme.sub(c), false));
                row.setOnClickListener(v -> cb.toggle());
                body.addView(row);
            }
        }
        if (shownFacets == 0) body.addView(CaseViews.emptyNote(c, "Nothing to filter yet."));
        panel.addView(sv, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        TextView show = new TextView(c);
        show.setGravity(Gravity.CENTER);
        show.setTextSize(15);
        show.setTypeface(null, Typeface.BOLD);
        show.setTextColor(Color.WHITE);
        show.setBackground(CaseViews.box(c, 0xFF3A3A3A, 6, 0xFF3A3A3A, 0));
        show.setPadding(0, CaseViews.dp(c, 14), 0, CaseViews.dp(c, 14));
        showBtn[0] = show;
        LinearLayout.LayoutParams sl = CaseViews.lp(c, 14, 0);
        panel.addView(show, sl);

        final AlertDialog dlg = new AlertDialog.Builder(c).setView(panel).create();
        selAll.setOnClickListener(v -> { for (CheckBox b : boxes) b.setChecked(true); });
        reset.setOnClickListener(v -> { for (CheckBox b : boxes) b.setChecked(false); });
        close.setOnClickListener(v -> dlg.dismiss());
        show.setOnClickListener(v -> {
            facetSel.clear();
            for (java.util.Map.Entry<String, java.util.Set<String>> e : work.entrySet()) facetSel.put(e.getKey(), e.getValue());
            dlg.dismiss();
            applyFilter();
        });
        refresh.run();
        dlg.show();
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
            dlg.getWindow().setLayout((int) (dm.widthPixels * 0.92f), (int) (dm.heightPixels * 0.78f));
        }
    }

    private boolean matches(Item it, String q) { return !matchNote(it, q).isEmpty(); }

    /** Where the typed text matched on this card: Stage / Matter / Category / Name / Path (empty = no match). */
    private String matchNote(Item it, String q) {
        if (q.isEmpty()) return "";
        List<String> hit = new ArrayList<>();
        List<Item> fs = new ArrayList<>();
        fs.add(it);
        fs.addAll(it.extras);
        if (it.stage != null && it.stage.toLowerCase(Locale.ROOT).contains(q)) hit.add("Stage: " + it.stage);
        if (genCatOf(it).toLowerCase(Locale.ROOT).contains(q)) hit.add("Card category: " + genCatOf(it));
        if (genSubOf(it).toLowerCase(Locale.ROOT).contains(q)) hit.add("Card sub-category: " + genSubOf(it));
        java.util.Set<String> ms = new TreeSet<>();
        java.util.Set<String> cs = new TreeSet<>();
        boolean nameHit = false;
        for (Item x : fs) {
            String m = getSharedPreferences("pdf_matters", MODE_PRIVATE).getString(x.path, "");
            if (m.isEmpty() || m.equals(MatterPicker.VAULT)) m = "General Document Vault";
            if (m.toLowerCase(Locale.ROOT).contains(q)) ms.add(m);
            for (String sub : x.marks.values()) if (sub.toLowerCase(Locale.ROOT).contains(q)) cs.add(sub);
            if (new File(x.path).getName().toLowerCase(Locale.ROOT).contains(q)
                    || FileCaption.get(this, x.path).toLowerCase(Locale.ROOT).contains(q)) nameHit = true;
        }
        if (it.refName.toLowerCase(Locale.ROOT).contains(q)) nameHit = true;
        for (String m : ms) hit.add("Matter: " + m);
        for (String cc : cs) hit.add("Category: " + cc);
        if (nameHit) hit.add("Name");
        else if (it.path.toLowerCase(Locale.ROOT).contains(q)) hit.add("Path");
        return TextUtils.join("  \u2022  ", hit);
    }

    /** PDFs open in the Category marker; an image, Word file (or any other file) opens in the phone's viewer. */
    private void openMarker(String path, String onlySub, String addCat) {
        if (path.toLowerCase(Locale.ROOT).endsWith(".pdf")) {
            Intent i = new Intent(this, MarkActivity.class);
            i.putExtra("path", path);
            if (onlySub != null) i.putExtra("only_sub", onlySub);
            if (addCat != null) i.putExtra("add_cat", addCat);
            startActivity(i);
            return;
        }
        try {
            File f = new File(path);
            android.net.Uri u = androidx.core.content.FileProvider.getUriForFile(
                    this, getPackageName() + ".fileprovider", f);
            String ext = DocFileCard.ext(f.getName());
            String mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
            Intent v = new Intent(Intent.ACTION_VIEW);
            v.setDataAndType(u, mime == null ? "*/*" : mime);
            v.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(v);
        } catch (Exception e) {
            android.widget.Toast.makeText(this, "No app found to open this file", android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private int totalPages(String path) {
        int fk = DocFileCard.kind(new File(path).getName());
        if (fk == 1 || fk == 2) return 1;      // a single image / Word file = one page
        try (ParcelFileDescriptor pfd =
                     ParcelFileDescriptor.open(new File(path), ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer r = new PdfRenderer(pfd)) {
            return r.getPageCount();
        } catch (Exception e) {
            return -1;
        }
    }

    // sorted 0-based pages -> "1-3, 7, 9-10" (1-based)
    private static String ranges(List<Integer> pages) {
        StringBuilder sb = new StringBuilder();
        int i = 0;
        while (i < pages.size()) {
            int start = pages.get(i);
            int end = start;
            while (i + 1 < pages.size() && pages.get(i + 1) == end + 1) {
                end = pages.get(++i);
            }
            if (sb.length() > 0) sb.append(", ");
            if (start == end) sb.append(start + 1);
            else sb.append(start + 1).append('-').append(end + 1);
            i++;
        }
        return sb.toString();
    }

    // long-press on a PDF: delete the file, or reset all its page marks
    /** Long-press: only Reset marking. The real file is never deleted from Document Vault. */
    private void showFileOptions(final Item it) {
        PickerDialogs.confirm(this, "Reset marking?",
                "All " + it.marks.size() + " page marks of \"" + new File(it.path).getName()
                        + "\" will be removed. The file is kept.",
                "Reset", () -> {
                    store.clear(it.path);
                    loadAll();
                    applyFilter();
                });
    }

    private void showDetails(Item it) {
        int total = totalPages(it.path);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(CaseViews.dp(this, 16), CaseViews.dp(this, 8), CaseViews.dp(this, 16), CaseViews.dp(this, 8));

        // keep MarkStore.SUBS order, then any unknown names
        List<String> order = new ArrayList<>();
        Collections.addAll(order, MarkStore.SUBS);
        for (String s : new TreeSet<>(it.marks.values())) if (!order.contains(s)) order.add(s);
        // the category of the first marked page comes first, then the next one, and so on
        final Map<String, Integer> first = new java.util.HashMap<>();
        for (Map.Entry<Integer, String> e : it.marks.entrySet()) {
            Integer cur = first.get(e.getValue());
            if (cur == null || e.getKey() < cur) first.put(e.getValue(), e.getKey());
        }
        Collections.sort(order, (x, y) -> Integer.compare(
                first.containsKey(x) ? first.get(x) : Integer.MAX_VALUE,
                first.containsKey(y) ? first.get(y) : Integer.MAX_VALUE));

        final AlertDialog[] holder = new AlertDialog[1];

        for (String sub : order) {
            final List<Integer> pages = new ArrayList<>();
            for (Map.Entry<Integer, String> e : it.marks.entrySet()) {
                if (sub.equals(e.getValue())) pages.add(e.getKey());
            }
            if (pages.isEmpty()) continue;
            Collections.sort(pages);
            final String subName = sub;
            final String rangeText = ranges(pages);

            // one round card per marked category: name, pages, View / Delete, and + to add more pages to it
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setPadding(CaseViews.dp(this, 10), CaseViews.dp(this, 7), CaseViews.dp(this, 10), CaseViews.dp(this, 8));
            card.setBackground(CaseViews.box(this, AppTheme.card(this), 12, AppTheme.cardStroke(this), 1));

            LinearLayout head = new LinearLayout(this);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            TextView title = CaseViews.text(this, sub, 14, AppTheme.text(this), true);
            head.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            ImageView add = CaseViews.icon(this, R.drawable.ic_add_circle, AppTheme.accent(this), 26);
            add.setContentDescription("Add pages to " + sub);
            add.setOnClickListener(v -> {
                openMarker(it.path, null, subName);
                if (holder[0] != null) holder[0].dismiss();
            });
            head.addView(add, new LinearLayout.LayoutParams(CaseViews.dp(this, 30), CaseViews.dp(this, 30)));
            card.addView(head);

            StringBuilder stTxt = new StringBuilder();
            Map<Integer, String> pst = store.stages(it.path);
            java.util.Map<String, List<Integer>> byStage = new java.util.LinkedHashMap<>();
            for (int pg : pages) if (pst.get(pg) != null) byStage.computeIfAbsent(pst.get(pg), k -> new ArrayList<>()).add(pg);
            for (Map.Entry<String, List<Integer>> se : byStage.entrySet())
                stTxt.append("\nStage ").append(se.getKey()).append(": ").append(ranges(se.getValue()));
            TextView info = CaseViews.text(this, "Range: " + (pages.size() == 1 ? "page " : "pages ") + rangeText
                    + "  (" + pages.size() + (pages.size() == 1 ? " page)" : " pages)") + stTxt,
                    12, AppTheme.sub(this), false);
            info.setPadding(0, CaseViews.dp(this, 1), 0, CaseViews.dp(this, 6));
            card.addView(info);

            LinearLayout btns = new LinearLayout(this);
            btns.setOrientation(LinearLayout.HORIZONTAL);
            btns.addView(chipButton("View", R.drawable.ic_eye, AppTheme.accent(this), () -> {
                openMarker(it.path, subName, null);
                if (holder[0] != null) holder[0].dismiss();
            }));
            LinearLayout delBtn = chipButton("Delete", R.drawable.ic_delete, LegalUi.RED, () ->
                    new AlertDialog.Builder(this)
                            .setTitle("Unmark " + subName + "?")
                            .setMessage("Remove " + subName + " mark from pages " + rangeText + "?")
                            .setPositiveButton("Delete", (d, w) -> {
                                for (int pg : pages) store.remove(it.path, pg);
                                if (holder[0] != null) holder[0].dismiss();
                                loadAll();
                                applyFilter();
                                for (Item n : all) {
                                    if (n.path.equals(it.path)) {
                                        showDetails(n);
                                        break;
                                    }
                                }
                            })
                            .setNegativeButton("Cancel", null)
                            .show());
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            dlp.leftMargin = CaseViews.dp(this, 8);
            btns.addView(delBtn, dlp);
            card.addView(btns);

            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            clp.topMargin = CaseViews.dp(this, 6);
            box.addView(card, clp);
        }

        int marked = it.marks.size();
        StringBuilder sb = new StringBuilder();
        sb.append("Marked pages: ").append(marked).append('\n');
        if (total >= 0) {
            sb.append("Unmarked pages: ").append(Math.max(0, total - marked)).append('\n');
            sb.append("Total pages: ").append(total);
        } else {
            sb.append("Total pages: unknown (cannot read PDF)");
        }
        TextView sum = new TextView(this);
        sum.setText(sb.toString());
        sum.setTextSize(13);
        sum.setTextColor(AppTheme.text(MarkedFilesActivity.this));
        sum.setPadding(0, 14, 0, 0);
        box.addView(sum);

        ScrollView sv = new ScrollView(this);
        sv.addView(box);

        holder[0] = new AlertDialog.Builder(this)
                .setTitle(new File(it.path).getName())
                .setView(sv)
                .setPositiveButton("Close", null)
                .show();
    }

    /** Small round outlined button: icon + label. */
    private LinearLayout chipButton(String label, int iconRes, int color, Runnable onClick) {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.HORIZONTAL);
        b.setGravity(Gravity.CENTER_VERTICAL);
        b.setPadding(CaseViews.dp(this, 10), CaseViews.dp(this, 4), CaseViews.dp(this, 12), CaseViews.dp(this, 4));
        b.setBackground(CaseViews.box(this, AppTheme.field(this), 20, color, 1));
        b.addView(CaseViews.icon(this, iconRes, color, 16));
        TextView t = CaseViews.text(this, label, 12, color, true);
        t.setPadding(CaseViews.dp(this, 6), 0, 0, 0);
        b.addView(t);
        b.setOnClickListener(v -> onClick.run());
        return b;
    }

    /** Renames the file as the user sees it (one file inside a multi-file card); the file on disk is untouched. */
    private void editFileName(final Item g, String current) {
        LinearLayout form = LegalUi.form(this);
        final EditText et = LegalUi.text(this, form, "File name / caption", current);
        LegalUi.formDialog(this, "Edit file name", form, () -> {
            if (!LegalUi.need(this, et, "File name")) return false;
            FileCaption.set(this, g.path, LegalUi.str(et));
            reload();
            return true;
        }, null);
    }

    private void shareFile(String path) {
        try {
            File f = new File(path);
            android.net.Uri u = androidx.core.content.FileProvider.getUriForFile(
                    this, getPackageName() + ".fileprovider", f);
            DocFileCard.share(this, u, f.getName());
        } catch (Exception e) {
            android.widget.Toast.makeText(this, "Cannot share this file", android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    /** "1600 x 1200 px" for an image, else "". */
    private static String imageSize(File f) {
        try {
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            android.graphics.BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            return o.outWidth > 0 ? o.outWidth + " \u00D7 " + o.outHeight + " px" : "";
        } catch (Exception e) {
            return "";
        }
    }

    /** The small line under a file's name in a multi-file card: what tells the files apart. */
    private String fileMeta(Item g, int kind) {
        StringBuilder b = new StringBuilder(DocFileCard.kindLabel(kind, new File(g.path).getName()));
        if (kind == 2) {
            String d = imageSize(new File(g.path));
            if (!d.isEmpty()) b.append("  \u2022  ").append(d);
        }
        if (!g.date.isEmpty()) b.append("  \u2022  ").append(g.date);
        return b.toString();
    }

    /** The (i) dialog: type, size, dates, marked pages and the complete path, plus a way to reach the folder. */
    private void showPath(final Item it) {
        final File f = new File(it.path);
        final int pad = CaseViews.dp(this, 16);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(pad, CaseViews.dp(this, 8), pad, CaseViews.dp(this, 4));

        int k = DocFileCard.kind(f.getName());
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(CaseViews.icon(this, DocFileCard.kindIcon(k), DocFileCard.kindColor(this, k), 30));
        TextView nm = CaseViews.text(this, it.grouped ? (it.label.isEmpty() ? f.getName() : it.label) : (it.refName.isEmpty() ? f.getName() : it.refName), 15, AppTheme.text(this), true);
        nm.setPadding(CaseViews.dp(this, 10), 0, 0, 0);
        head.addView(nm, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        // (no icon + name heading: the name is already the first row below)

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(CaseViews.dp(this, 12), CaseViews.dp(this, 6), CaseViews.dp(this, 12), CaseViews.dp(this, 6));
        card.setBackground(CaseViews.box(this, AppTheme.field(this), 14, AppTheme.fieldStroke(this), 1));
        java.text.DateFormat df = java.text.DateFormat.getDateTimeInstance(
                java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT);
        if (!it.refName.isEmpty() && !it.grouped) infoRow(card, "Document name", it.refName);
        infoRow(card, "File name", f.getName());
        if (it.grouped) infoRow(card, "Part of", it.refName.isEmpty() ? "this document" : it.refName);
        infoRow(card, "Type", DocFileCard.kindLabel(k, f.getName()));
        if (k == 2) {
            String dim = imageSize(f);
            if (!dim.isEmpty()) infoRow(card, "Dimensions", dim);
        }
        infoRow(card, "Size", it.size.isEmpty() ? "-" : it.size);
        infoRow(card, "Last edited", df.format(new java.util.Date(f.lastModified())));
        int n = it.marks.size();
        if (k == 0) infoRow(card, "Marked pages", n + (it.total >= 0 ? " of " + it.total : ""));
        String from = DataFolder.originOf(this, f);
        infoRow(card, "Moved from", from.isEmpty() ? "Not recorded (added before this was tracked, or created in the app)" : from);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.topMargin = CaseViews.dp(this, 10);
        box.addView(card, clp);

        TextView pl = CaseViews.text(this, "Full path - Now at", 11, AppTheme.sub(this), true);
        pl.setPadding(0, CaseViews.dp(this, 10), 0, CaseViews.dp(this, 2));
        box.addView(pl);
        TextView pt = CaseViews.text(this, it.path, 12, AppTheme.text(this), false);
        pt.setTextIsSelectable(true);
        box.addView(pt);

        final AlertDialog[] dlg = new AlertDialog[1];
        LinearLayout btns = new LinearLayout(this);
        btns.setPadding(0, CaseViews.dp(this, 12), 0, 0);
        btns.addView(chipButton("Open folder", R.drawable.ic_folder, AppTheme.accent(this), () -> {
            if (dlg[0] != null) dlg[0].dismiss();
            openContainingFolder(f);
        }));
        LinearLayout copy = chipButton("Copy path", R.drawable.ic_notes, AppTheme.sub(this), () -> {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("path", it.path));
            android.widget.Toast.makeText(this, "Path copied", android.widget.Toast.LENGTH_SHORT).show();
        });
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cp.leftMargin = CaseViews.dp(this, 8);
        btns.addView(copy, cp);
        box.addView(btns);

        ScrollView sv = new ScrollView(this);
        sv.addView(box);
        dlg[0] = new AlertDialog.Builder(this)
                .setTitle("File information")
                .setView(sv)
                .setPositiveButton("Close", null)
                .show();
    }

    private void infoRow(LinearLayout parent, String label, String value) {
        LinearLayout r = new LinearLayout(this);
        r.setPadding(0, CaseViews.dp(this, 5), 0, CaseViews.dp(this, 5));
        r.addView(CaseViews.text(this, label, 12, AppTheme.sub(this), true),
                new LinearLayout.LayoutParams(CaseViews.dp(this, 96), LinearLayout.LayoutParams.WRAP_CONTENT));
        r.addView(CaseViews.text(this, value, 13, AppTheme.text(this), false),
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        parent.addView(r);
    }

    /** The app's own explorer when the file is inside the data folder, else the system file manager. */
    private void openContainingFolder(File f) {
        File dir = f.getParentFile();
        if (dir == null) return;
        File root = DataFolder.root();
        try {
            if (root != null && dir.getCanonicalPath().startsWith(root.getCanonicalPath())) {
                Intent i = new Intent(this, FileExplorerActivity.class);
                i.putExtra("dir", dir.getCanonicalPath());
                i.putExtra("focus", f.getCanonicalPath());
                startActivity(i);
                return;
            }
        } catch (java.io.IOException ignored) { }
        String prim = android.os.Environment.getExternalStorageDirectory().getAbsolutePath() + "/";
        String abs = dir.getAbsolutePath() + "/";
        try {
            if (abs.startsWith(prim)) {
                String rel = abs.substring(prim.length());
                Intent i = new Intent(Intent.ACTION_VIEW);
                i.setDataAndType(android.net.Uri.parse(
                        "content://com.android.externalstorage.documents/document/primary%3A"
                                + android.net.Uri.encode(rel.endsWith("/") ? rel.substring(0, rel.length() - 1) : rel)),
                        "vnd.android.document/directory");
                startActivity(i);
                return;
            }
        } catch (Exception ignored) { }
        android.widget.Toast.makeText(this, "Cannot open this folder: " + dir.getAbsolutePath(),
                android.widget.Toast.LENGTH_LONG).show();
    }

    /** The case this document is attached to (null for the General Document Vault or a case that is gone). */
    private DiaryStore.HCase caseFor(Item it) {
        String m = getSharedPreferences("pdf_matters", MODE_PRIVATE).getString(it.path, "");
        if (m.isEmpty() || m.equals(MatterPicker.VAULT) || m.equals("General Document Vault")) return null;
        for (DiaryStore.HCase hc : new DiaryStore(this).cases()) if (hc.title().equals(m)) return hc;
        return null;
    }

    // Three separate notes: the attached case's Notes (shared with New Case), the card's own note,
    // and one note per file row of a multi-file card.

    private String caseNote(Item it) {
        DiaryStore.HCase hc = caseFor(it);
        return hc == null || hc.notes == null ? "" : hc.notes.trim();
    }

    private String cardNote(Item it) {
        android.content.SharedPreferences sp = getSharedPreferences("doc_notes", MODE_PRIVATE);
        String v = sp.getString("card:" + it.path, null);
        if (v == null) v = sp.getString(it.path, "");      // note saved by the first version
        return v.trim();
    }

    private String fileNote(String path) {
        return getSharedPreferences("doc_notes", MODE_PRIVATE).getString("file:" + path, "").trim();
    }

    private EditText noteField(String label, String value, LinearLayout box) {
        TextView l = CaseViews.text(this, label, 12, AppTheme.sub(this), true);
        l.setPadding(0, CaseViews.dp(this, 8), 0, CaseViews.dp(this, 2));
        box.addView(l);
        EditText et = new EditText(this);
        et.setText(value);
        et.setHint("Notes");
        et.setMinLines(3);
        et.setGravity(android.view.Gravity.TOP | android.view.Gravity.START);
        et.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        et.setTextColor(AppTheme.text(this));
        et.setHintTextColor(AppTheme.sub(this));
        box.addView(et, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        return et;
    }

    private LinearLayout noteBox() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = CaseViews.dp(this, 20);
        box.setPadding(pad, CaseViews.dp(this, 4), pad, 0);
        return box;
    }

    /** Card notes icon: the card's own note, plus (when attached to a case) that case's Notes as a separate field. */
    private void editCardNotes(Item it) {
        final DiaryStore.HCase hc = caseFor(it);
        LinearLayout box = noteBox();
        final EditText caseEt = hc == null ? null
                : noteField("Case notes (same as New Case > Notes)", hc.notes, box);
        final EditText cardEt = noteField(hc == null ? "Document notes" : "Document notes (this card only)",
                cardNote(it), box);
        new android.app.AlertDialog.Builder(this)
                .setTitle("Notes: " + (hc != null ? hc.title() : new File(it.path).getName()))
                .setView(box)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (d, w) -> {
                    getSharedPreferences("doc_notes", MODE_PRIVATE).edit()
                            .putString("card:" + it.path, cardEt.getText().toString().trim()).apply();
                    if (hc != null) {
                        DiaryStore ds = new DiaryStore(this);
                        DiaryStore.HCase fresh = ds.caseById(hc.id);     // re-read: the case may have changed meanwhile
                        if (fresh == null) fresh = hc;
                        fresh.notes = caseEt.getText().toString().trim();
                        ds.saveCase(fresh);
                    }
                    adapter.notifyDataSetChanged();
                })
                .show();
    }

    /** File-row notes icon: a note for that one file only. */
    private void editFileNotes(Item g, String label) {
        LinearLayout box = noteBox();
        final EditText et = noteField("Notes for this file", fileNote(g.path), box);
        new android.app.AlertDialog.Builder(this)
                .setTitle("Notes: " + label)
                .setView(box)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (d, w) -> {
                    getSharedPreferences("doc_notes", MODE_PRIVATE).edit()
                            .putString("file:" + g.path, et.getText().toString().trim()).apply();
                    adapter.notifyDataSetChanged();
                })
                .show();
    }

    private class ItemAdapter extends BaseAdapter {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int i) { return rows.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override
        public View getView(int i, View convertView, ViewGroup parent) {
            final Object row = rows.get(i);
            if (row instanceof GeneralGroup) return generalHeader((GeneralGroup) row);
            if (row instanceof CaseGroup) return caseHeader((CaseGroup) row);
            if (row instanceof CatHeader) return catHeaderView((CatHeader) row);
            final Item it = (Item) row;
            final MarkedFilesActivity c = MarkedFilesActivity.this;
            LinearLayout outer = new LinearLayout(c);
            // cards opened from the General Document Vault card sit slightly inside it
            outer.setPadding(!pickMode ? CaseViews.dp(c, 12) : 0, CaseViews.dp(c, 5), 0, CaseViews.dp(c, 5));

            File f = new File(it.path);
            DocFileCard.Info info = new DocFileCard.Info();
            // the title is the name the user gave the document; the real file name stays in the details
            String ext = DocFileCard.ext(f.getName());
            info.name = it.refName.isEmpty() ? f.getName()
                    : (DocFileCard.ext(it.refName).isEmpty() && !ext.isEmpty() ? it.refName + "." + ext : it.refName);
            info.fileName = f.getName();
            info.stage = it.stage;
            info.genCat = genCatOf(it);
            info.genSub = genSubOf(it);
            java.util.Set<String> cats = new TreeSet<>(it.marks.values());
            java.util.Set<String> headCats = new TreeSet<>(cats);       // heading: categories of ALL files on the card
            for (Item x : it.extras) headCats.addAll(x.marks.values());
            info.category = headCats.size() == 1 ? headCats.iterator().next() : "Multiple";
            String m = getSharedPreferences("pdf_matters", MODE_PRIVATE).getString(it.path, "");
            info.matter = (m.isEmpty() || m.equals(MatterPicker.VAULT)) ? "General Document Vault" : m;
            info.query = search.getText().toString().trim();
            info.hideMeta = true;       // type, size and date are in the (i) dialog
            info.hideFileName = true;   // file name is in the (i) dialog too
            info.notesFilled = !cardNote(it).isEmpty() || !caseNote(it).isEmpty();
            if (!it.extras.isEmpty()) info.count = 1 + it.extras.size();
            int n = it.marks.size();
            info.pagesLine = "Marked pages: " + n
                    + (it.total >= 0 ? "  \u2022  Unmarked: " + Math.max(0, it.total - n) + "  \u2022  Total: " + it.total : "");
            StringBuilder rs = new StringBuilder();
            List<String> ord = new ArrayList<>(cats);
            final Map<String, Integer> first = new java.util.HashMap<>();
            for (Map.Entry<Integer, String> e : it.marks.entrySet()) {
                Integer cur = first.get(e.getValue());
                if (cur == null || e.getKey() < cur) first.put(e.getValue(), e.getKey());
            }
            Collections.sort(ord, (x, y) -> Integer.compare(first.get(x), first.get(y)));
            for (String cat : ord) {
                List<Integer> pg = new ArrayList<>();
                for (Map.Entry<Integer, String> e : it.marks.entrySet()) if (cat.equals(e.getValue())) pg.add(e.getKey());
                Collections.sort(pg);
                if (rs.length() > 0) rs.append("  |  ");
                rs.append(cat).append(": ").append(ranges(pg));
            }
            info.rangeLine = rs.toString();
            if (it.extras.isEmpty() && DocFileCard.kind(f.getName()) != 0) {
                info.pagesLine = "";            // an image / Word file is one page: no marked / unmarked / total
                info.rangeLine = "";
            }
            if (!it.extras.isEmpty()) {
                // one card, several files: totals over ALL files, and every file named with its own marking
                final List<Item> grp = new ArrayList<>();
                grp.add(it);
                grp.addAll(it.extras);
                int marked = 0, totalPg = 0;
                boolean totalKnown = true;
                StringBuilder names = new StringBuilder();
                boolean anyPdf = false;
                for (int gi = 0; gi < grp.size(); gi++) {
                    final Item g = grp.get(gi);
                    marked += g.marks.size();
                    if (g.total >= 0) totalPg += g.total; else totalKnown = false;
                    String gname = new File(g.path).getName();
                    int gk = DocFileCard.kind(gname);
                    if (gk == 0) anyPdf = true;
                    if (names.length() > 0) names.append("\n");
                    names.append(gi + 1).append(". ").append(gname);
                    DocFileCard.Sub sb = new DocFileCard.Sub();
                    String label = FileCaption.get(c, g.path);
                    if (label.isEmpty()) {
                        String base = DocFileCard.stem(it.refName.isEmpty() ? new File(it.path).getName() : it.refName);
                        label = base + " (" + (gi + 1) + ")";
                    }
                    g.label = label;
                    final String shownLabel = label;
                    sb.name = label;
                    sb.kind = gk;
                    sb.open = () -> openMarker(g.path, null, null);
                    sb.details = () -> showPath(g);
                    sb.edit = () -> DocMove.editFile(c, g.path, shownLabel, c::reload);
                    sb.share = () -> shareFile(g.path);
                    if (gk != 1 && !g.marks.isEmpty()) {
                        // REMOVE wipes the marking (the file leaves the Vault); RESET clears it and reopens the marker to mark the pages again
                        sb.remove = () -> PickerDialogs.confirm(c, "Remove marking?",
                                (gk == 0 ? "All " + g.marks.size() + " page marks of \"" + shownLabel + "\" will be wiped."
                                        : "The marking of \"" + shownLabel + "\" will be wiped.")
                                        + " The file is kept but leaves the Document Vault.",
                                "Remove", () -> { store.clear(g.path); c.reload(); });
                        if (g.total > 1) {
                            sb.reset = () -> PickerDialogs.confirm(c, "Reset marking?",
                                    "All page marks of \"" + shownLabel + "\" are cleared and the marker opens so you can mark "
                                            + "its pages again. If you leave without marking, the file leaves the Document Vault.",
                                    "Reset", () -> { store.clear(g.path); c.openMarker(g.path, null, null); });
                        } else {
                            sb.resetOff = true;
                            sb.reset = () -> android.widget.Toast.makeText(c,
                                    "Only single page document, no reset available", android.widget.Toast.LENGTH_SHORT).show();
                        }
                    }
                    sb.delete = () -> PickerDialogs.confirm(c, "Delete this file?",
                            "\"" + shownLabel + "\" is removed from this card, with its marks and name.",
                            "Delete", () -> {
                                if (!DocMove.removeFromCard(c, g.path))
                                    android.widget.Toast.makeText(c, "Could not delete this file", android.widget.Toast.LENGTH_SHORT).show();
                                c.reload();
                            });
                    sb.add = () -> addFilesFrom(it, g);
                    sb.addLabel = gk == 0 ? "Add page" : "Add more";
                    sb.notes = () -> editFileNotes(g, shownLabel);
                    sb.notesFilled = !fileNote(g.path).isEmpty();
                    java.util.Set<String> gc = new TreeSet<>(g.marks.values());
                    String gcat = gc.size() == 1 ? gc.iterator().next() : (gc.isEmpty() ? "" : "Multiple");
                    String gm = getSharedPreferences("pdf_matters", MODE_PRIVATE).getString(g.path, "");
                    if (gm.isEmpty() || gm.equals(MatterPicker.VAULT)) gm = "General Document Vault";
                    sb.meta = "Category: " + (gcat.isEmpty() ? "-" : gcat) + "  \u2022  Stage: "
                            + (it.stage == null || it.stage.isEmpty() ? "-" : it.stage) + "  \u2022  Matter: " + gm;
                    sb.groupKey = (gk == 0 || gcat.isEmpty() || gcat.equals("Multiple")) ? "" : gk + "|" + gcat + "|" + gm;
                    info.subs.add(sb);
                }
                info.dragKey = orderKey(it);
                info.reorder = (from, to) -> {
                    DocMove.reorder(c, grp.get(from).path, grp.get(to).path);
                    c.reload();
                };
                info.dragMove = (vw, ev) -> c.autoScroll(vw, ev);
                // images / Word files are one page each: only PDFs get the marked / unmarked / total line
                info.pagesLine = grp.size() + " files in this document"
                        + (anyPdf ? "  \u2022  Marked pages: " + marked
                        + (totalKnown ? "  \u2022  Unmarked: " + Math.max(0, totalPg - marked)
                        + "  \u2022  Total: " + totalPg : "") : "");
                info.fileName = names.toString();
                info.rangeLine = "";
            }

            DocFileCard.Actions act = new DocFileCard.Actions();
            // a multi-file card opens each file from its own row; no card-level Open
            act.open = !it.extras.isEmpty() ? null : () -> {
                if (it.extras.isEmpty()) { openMarker(it.path, null, null); return; }
                final List<Item> grp = new ArrayList<>();
                grp.add(it);
                grp.addAll(it.extras);
                List<String> names = new ArrayList<>();
                for (Item g : grp) names.add(new File(g.path).getName());
                PickerDialogs.optionSheet(c, "Files in this document", null, names, -1,
                        which -> openMarker(grp.get(which).path, null, null));
            };
            act.details = !it.extras.isEmpty() ? null : () -> showDetails(it);
            if (!it.extras.isEmpty()) act.viewPdf = () -> {
                List<android.net.Uri> us = new ArrayList<>();
                Map<String, Map<Integer, String>> pageMarks = new java.util.HashMap<>();
                try {
                    android.net.Uri u0 = PhotoFlow.uri(c, new File(it.path));
                    us.add(u0);
                    pageMarks.put(u0.toString(), it.marks);
                    for (Item g : it.extras) {
                        android.net.Uri ug = PhotoFlow.uri(c, new File(g.path));
                        us.add(ug);
                        pageMarks.put(ug.toString(), g.marks);
                    }
                } catch (Exception e) {
                    android.widget.Toast.makeText(c, "Cannot read these files", android.widget.Toast.LENGTH_SHORT).show();
                    return;
                }
                DocFileCard.viewAsOnePdf(c, us, DocFileCard.stem(info.name), pageMarks);
            };
            act.edit = () -> editItem(it);
            act.notes = () -> editCardNotes(it);
            act.add = () -> addFiles(it);
            if (!it.extras.isEmpty()) act.reorder = () -> openReorder(it, DocFileCard.stem(info.name));
            act.path = !it.extras.isEmpty() ? null : () -> showPath(it);
            // a multi-file card has Open / info / edit / share on every file row
            act.share = !it.extras.isEmpty() ? null : () -> {
                try {
                    if (!it.extras.isEmpty()) {
                        List<android.net.Uri> us = new ArrayList<>();
                        us.add(androidx.core.content.FileProvider.getUriForFile(
                                c, getPackageName() + ".fileprovider", f));
                        for (Item g : it.extras) us.add(androidx.core.content.FileProvider.getUriForFile(
                                c, getPackageName() + ".fileprovider", new File(g.path)));
                        DocFileCard.shareAll(c, us);
                        return;
                    }
                    android.net.Uri u = androidx.core.content.FileProvider.getUriForFile(
                            c, getPackageName() + ".fileprovider", f);
                    DocFileCard.share(c, u, f.getName());
                } catch (Exception e) {
                    android.widget.Toast.makeText(c, "Cannot share this file", android.widget.Toast.LENGTH_SHORT).show();
                }
            };
            if (it.extras.isEmpty()) act.delete = () -> showFileOptions(it);
            LinearLayout card = DocFileCard.build(c, info, act);
            longPressAll(card, it, card);     // long-press a card (not a file row) and drag it up / down
            card.setOnLongClickListener(v -> startCardDrag(card, it));
            card.setOnDragListener((vw, ev) -> {
                Object st = ev.getLocalState();
                boolean mine = st instanceof Object[] && ((Object[]) st).length == 2 && "card".equals(((Object[]) st)[0]);
                switch (ev.getAction()) {
                    case android.view.DragEvent.ACTION_DRAG_STARTED: return mine;
                    case android.view.DragEvent.ACTION_DRAG_ENTERED: vw.setAlpha(0.5f); return true;
                    case android.view.DragEvent.ACTION_DRAG_LOCATION: c.autoScroll(vw, ev); return true;
                    case android.view.DragEvent.ACTION_DRAG_EXITED: vw.setAlpha(1f); return true;
                    case android.view.DragEvent.ACTION_DROP:
                        vw.setAlpha(1f);
                        if (mine) c.moveCard((String) ((Object[]) st)[1], orderKey(it));
                        return true;
                    case android.view.DragEvent.ACTION_DRAG_ENDED: vw.setAlpha(1f); return true;
                    default: return false;
                }
            });

            if (pickMode && it.doc != null) {
                final String pickId = it.doc.id;
                android.widget.RadioButton rb = new android.widget.RadioButton(c);
                rb.setChecked(pickId.equals(pickedDocId));
                View.OnClickListener choose = v -> { pickedDocId = pickId; notifyDataSetChanged(); };
                rb.setOnClickListener(choose);
                card.setOnClickListener(choose);
                outer.setGravity(Gravity.CENTER_VERTICAL);
                outer.addView(rb, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));
                outer.addView(card, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            } else {
                outer.addView(card, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            }
            return outer;
        }
    }

    /**
     * Edit button on a Document Vault card: Document name, Category, Stage and Attach to matter.
     * The real file (and its name on disk) is never touched. Category changes the page marks only when
     * all marked pages share one category; with several categories they are edited in Show details.
     */
    private void editItem(final Item it) {
        if (it.extras.isEmpty()) { DocEdit.show(this, it.path, this::reload); return; }
        List<String> ps = new ArrayList<>();
        ps.add(it.path);
        for (Item x : it.extras) ps.add(x.path);
        DocEdit.showGroup(this, ps, this::reload);
    }

    private static final int REQ_ADD = 72;
    private static final int REQ_REORDER = 73;

    /** "Reorder pages": every file of this card as a thumbnail grid; long-press and drag to reorder. */
    private void openReorder(Item it, String title) {
        ArrayList<String> ps = new ArrayList<>();
        ps.add(it.path);
        for (Item g : it.extras) ps.add(g.path);
        Intent in = new Intent(this, ReorderPagesActivity.class);
        in.putStringArrayListExtra(ReorderPagesActivity.EXTRA_PATHS, ps);
        in.putExtra(ReorderPagesActivity.EXTRA_TITLE, title);
        startActivityForResult(in, REQ_REORDER);
    }
    private Item addTarget;
    private Item addRow;       // set when the add started from a file row (null = card-level add)

    /** Add button on a card: pick more images / PDFs / Word files; they join THIS card's document. */
    private void addFiles(Item it) { addFilesFrom(it, null); }

    /** row == null: card-level add. PDF row: more pages join that PDF. Image / Word row: more files join the card beside it, same category. */
    private void addFilesFrom(Item it, Item row) {
        addTarget = it;
        addRow = row;
        Intent in = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        in.addCategory(Intent.CATEGORY_OPENABLE);
        in.setType("*/*");
        in.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/pdf", "application/msword",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document", "image/*"});
        in.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        in.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(in, REQ_ADD);
        } catch (Exception e) {
            android.widget.Toast.makeText(this, "No file picker available on this device", android.widget.Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_REORDER) { if (res == RESULT_OK) reload(); return; }
        if (req != REQ_ADD || res != RESULT_OK || data == null || addTarget == null) return;
        final Item it = addTarget;
        addTarget = null;
        final List<android.net.Uri> got = new ArrayList<>();
        android.content.ClipData clip = data.getClipData();
        if (clip != null) {
            for (int i = 0; i < clip.getItemCount(); i++) got.add(clip.getItemAt(i).getUri());
        } else if (data.getData() != null) {
            got.add(data.getData());
        }
        if (got.isEmpty()) return;
        final Item row = addRow;
        addRow = null;
        if (row != null && DocFileCard.kind(new File(row.path).getName()) == 0) {
            java.util.Set<String> rc = new TreeSet<>(row.marks.values());
            if (rc.size() == 1) appendPages(row, got, rc.iterator().next());
            else CategoryPicker.pick(this, "", cat -> appendPages(row, got, cat));
            return;
        }
        java.util.Set<String> cats = new TreeSet<>((row != null ? row : it).marks.values());
        final String after = row == null ? null : row.path;
        if (row != null && cats.size() == 1) { attachFiles(it, got, cats.iterator().next(), after); return; }
        CategoryPicker.pick(this, cats.size() == 1 ? cats.iterator().next() : "",
                cat -> attachFiles(it, got, cat, after));
    }

    /** New files are stored in the app folder, marked with the category, and listed on this card. */
    /** Add page(s) (images / PDF pages) to the END of an existing PDF; the new pages get cat. */
    private void appendPages(final Item row, final List<android.net.Uri> picked, final String cat) {
        if (cat == null || cat.trim().isEmpty()) return;
        android.widget.Toast.makeText(this, "Adding pages...", android.widget.Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String err = null;
            final int before = totalPages(row.path);
            int total = -1;
            try {
                if (before < 1) throw new java.io.IOException("cannot read this PDF");
                List<android.net.Uri> all2 = new ArrayList<>();
                all2.add(PhotoFlow.uri(this, new File(row.path)));
                all2.addAll(picked);
                File merged = PdfTools.mergeToPdf(this, all2, "append", new int[1]);
                int mp = totalPages(merged.getAbsolutePath());
                if (mp <= before) throw new java.io.IOException("nothing was added (use PDF or image files)");
                try (java.io.InputStream in = new java.io.FileInputStream(merged);
                     java.io.OutputStream out = new java.io.FileOutputStream(new File(row.path))) {
                    byte[] buf = new byte[65536];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }
                total = totalPages(row.path);
            } catch (Exception e) {
                err = e.getMessage() == null ? "failed" : e.getMessage();
            }
            final String fErr = err;
            final int fTotal = total;
            runOnUiThread(() -> {
                if (fErr != null || fTotal <= before) {
                    android.widget.Toast.makeText(this, "Could not add pages: " + (fErr == null ? "no new page" : fErr),
                            android.widget.Toast.LENGTH_LONG).show();
                    return;
                }
                for (int pg = before; pg < fTotal; pg++) store.set(row.path, pg, cat.trim());
                LegalStore.Doc d = DocEdit.docFor(this, row.path);
                if (d != null) {
                    List<android.net.Uri> grp = new ArrayList<>();
                    if (!d.uri.isEmpty()) grp.add(android.net.Uri.parse(d.uri));
                    for (String m : d.more) grp.add(android.net.Uri.parse(m));
                    d.fileName = FileSetDialog.label(this, grp);
                    d.size = FileSetDialog.totalSize(this, grp);
                    new LegalStore(this).saveDoc(d);
                }
                android.widget.Toast.makeText(this, (fTotal - before) + " page(s) added: now " + fTotal + " pages",
                        android.widget.Toast.LENGTH_SHORT).show();
                reload();
            });
        }).start();
    }

    private void attachFiles(Item it, List<android.net.Uri> uris, String cat, String afterPath) {
        if (cat == null || cat.trim().isEmpty()) return;
        List<android.net.Uri> added = new ArrayList<>();
        for (android.net.Uri u : uris) {
            File f = DataFolder.takeIn(this, u);
            if (f == null) continue;
            try {
                android.net.Uri fu = PhotoFlow.uri(this, f);
                int k = DocFileCard.kind(f.getName());
                if (k == 3) continue;
                int pages = k == 0 ? Math.max(1, totalPages(f.getAbsolutePath())) : 1;
                for (int pg = 0; pg < pages; pg++) store.set(f.getAbsolutePath(), pg, cat.trim());
                added.add(fu);
            } catch (Exception ignored) { }
        }
        if (added.isEmpty()) {
            android.widget.Toast.makeText(this, "Could not add file", android.widget.Toast.LENGTH_SHORT).show();
            return;
        }
        LegalStore ls = new LegalStore(this);
        LegalStore.Doc d = it.doc != null ? it.doc : DocEdit.docFor(this, it.path);
        File lead = new File(it.path);
        if (d == null) {
            d = new LegalStore.Doc();
            d.name = it.refName.isEmpty() ? lead.getName() : it.refName;
            d.date = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(new java.util.Date());
            d.caseName = DocEdit.matterOf(this, it.path);
            d.stage = it.stage;
            java.util.Set<String> cs = new TreeSet<>(it.marks.values());
            d.category = cs.size() == 1 ? cs.iterator().next() : cat.trim();
            try { d.uri = PhotoFlow.uri(this, lead).toString(); } catch (Exception ignored) { }
        }
        List<String> order = new ArrayList<>();
        if (!d.uri.isEmpty()) order.add(d.uri);
        order.addAll(d.more);
        int at = order.size();
        if (afterPath != null) {          // new files sit right after the row they were added from
            try {
                int ix = order.indexOf(PhotoFlow.uri(this, new File(afterPath)).toString());
                if (ix >= 0) at = ix + 1;
            } catch (Exception ignored) { }
        }
        for (android.net.Uri u : added) {
            String us = u.toString();
            if (!order.contains(us)) order.add(at++, us);
        }
        if (!order.isEmpty()) {
            d.uri = order.get(0);
            d.more.clear();
            d.more.addAll(order.subList(1, order.size()));
        }
        List<android.net.Uri> grp = new ArrayList<>();
        if (!d.uri.isEmpty()) grp.add(android.net.Uri.parse(d.uri));
        for (String m : d.more) grp.add(android.net.Uri.parse(m));
        d.fileName = FileSetDialog.label(this, grp);
        d.size = FileSetDialog.totalSize(this, grp);
        ls.saveDoc(d);
        android.widget.Toast.makeText(this, added.size() + (added.size() == 1 ? " file added" : " files added"),
                android.widget.Toast.LENGTH_SHORT).show();
        reload();
    }

    /** Long-press anywhere on a card (its tappable parts too) starts dragging the card. */
    private void longPressAll(View v, final Item it, final View root) {
        if ("subrow".equals(v.getTag())) return;
        if (v.hasOnClickListeners()) v.setOnLongClickListener(x -> startCardDrag(root, it));
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int k = 0; k < g.getChildCount(); k++) longPressAll(g.getChildAt(k), it, root);
        }
    }
}
