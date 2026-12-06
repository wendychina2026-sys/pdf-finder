package com.example.twobuttons;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * "Card sub-category": the saved names inside one General card category (e.g. MCD -> Notices, Orders).
 * Asked only for General Document Vault cards; the list is kept per category name.
 */
final class GenSubCatStore {

    private final Context ctx;
    private final SharedPreferences sp;

    GenSubCatStore(Context c) {
        ctx = c.getApplicationContext();
        sp = ctx.getSharedPreferences("general_card_subcats", Context.MODE_PRIVATE);
    }

    private static String key(String cat) {
        return cat == null ? "" : cat.trim().toLowerCase(Locale.ROOT);
    }

    List<String> list(String cat) {
        List<String> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(sp.getString(key(cat), "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (Exception ignored) { }
        return out;
    }

    private void save(String cat, List<String> l) {
        JSONArray a = new JSONArray();
        for (String s : l) a.put(s);
        sp.edit().putString(key(cat), a.toString()).apply();
    }

    boolean has(String cat, String name) {
        for (String s : list(cat)) if (s.toLowerCase(Locale.ROOT).equals(name.trim().toLowerCase(Locale.ROOT))) return true;
        return false;
    }

    void add(String cat, String name) {
        String n = name == null ? "" : name.trim();
        if (key(cat).isEmpty() || n.isEmpty() || has(cat, n)) return;
        List<String> l = list(cat);
        l.add(n);
        save(cat, l);
    }

    /** Renames the saved name and every General card of that category filed under it. */
    void rename(String cat, String old, String neu) {
        List<String> l = list(cat);
        int i = l.indexOf(old);
        if (i >= 0) l.set(i, neu);
        save(cat, l);
        LegalStore ls = new LegalStore(ctx);
        for (LegalStore.Doc d : ls.docs()) {
            String c = d.genCat == null ? "" : d.genCat;
            if (key(c).equals(key(cat)) && old.equals(d.genSub)) { d.genSub = neu; ls.saveDoc(d); }
        }
    }

    /** Removes the name from the list; cards already filed under it keep it. */
    void delete(String cat, String name) {
        List<String> l = list(cat);
        l.remove(name);
        save(cat, l);
    }

    void swap(String cat, int i, int j) {
        List<String> l = list(cat);
        if (i < 0 || j < 0 || i >= l.size() || j >= l.size()) return;
        java.util.Collections.swap(l, i, j);
        save(cat, l);
    }

    /** The category itself was renamed: its sub-category list moves to the new name. */
    void renameCat(String old, String neu) {
        if (key(old).equals(key(neu))) return;
        List<String> l = list(old);
        if (l.isEmpty()) return;
        save(neu, l);
        sp.edit().remove(key(old)).apply();
    }
}
