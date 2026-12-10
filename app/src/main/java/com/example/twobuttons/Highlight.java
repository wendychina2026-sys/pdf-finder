package com.example.twobuttons;

import android.graphics.Typeface;
import android.text.Spannable;
import android.text.SpannableString;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;

import java.util.Locale;

/** Colours every occurrence of the search text inside a label (orange marker, dark text). */
final class Highlight {
    static final int BG = 0xFFFFB74D;
    static final int FG = 0xFF000000;

    static final int RED = 0xFFFF1F1F;

    private Highlight() {}

    /** Bold red on every occurrence of the search text (no background). Used on Document Vault cards. */
    static CharSequence red(String text, String query) {
        if (text == null) return "";
        if (query == null) return text;
        String q = query.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) return text;
        String low = text.toLowerCase(Locale.ROOT);
        if (low.length() != text.length()) return text;
        SpannableString s = new SpannableString(text);
        int from = 0;
        boolean any = false;
        while (true) {
            int at = low.indexOf(q, from);
            if (at < 0) break;
            int end = at + q.length();
            s.setSpan(new ForegroundColorSpan(RED), at, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            s.setSpan(new StyleSpan(Typeface.BOLD), at, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            any = true;
            from = end;
        }
        return any ? s : text;
    }

    static boolean has(String text, String query) {
        return text != null && query != null && !query.trim().isEmpty()
                && text.toLowerCase(Locale.ROOT).contains(query.trim().toLowerCase(Locale.ROOT));
    }

    static CharSequence apply(String text, String query) {
        if (text == null) return "";
        if (query == null) return text;
        String q = query.trim().toLowerCase(Locale.ROOT);
        if (q.isEmpty()) return text;
        String low = text.toLowerCase(Locale.ROOT);
        if (low.length() != text.length()) return text;      // odd case mapping: keep offsets safe
        SpannableString s = new SpannableString(text);
        int from = 0;
        boolean any = false;
        while (true) {
            int at = low.indexOf(q, from);
            if (at < 0) break;
            int end = at + q.length();
            s.setSpan(new BackgroundColorSpan(BG), at, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            s.setSpan(new ForegroundColorSpan(FG), at, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            s.setSpan(new StyleSpan(Typeface.BOLD), at, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
            any = true;
            from = end;
        }
        return any ? s : text;
    }
}
