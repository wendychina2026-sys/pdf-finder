package com.example.twobuttons;

import android.app.Activity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/**
 * "Attach to Matter" for the Edit document dialogs. Same as the upload dialog:
 * one dropdown (General Document Vault, then the saved cases / clients), and the
 * Stage dropdown shows as soon as something other than the Vault is picked.
 */
final class MatterPicker {
    static final String VAULT = "-- General Document Vault --";
    private static final String VAULT_SAVED = "General Document Vault";

    static final String CREATE_NEW = "+ Create new case";

    private final List<String> items = new ArrayList<>();
    private String matter;
    private String stage;
    private Runnable onChange;      // runs after the user picks another matter (e.g. to show / hide the General card category)
    private final TextView matterTv, stageTv;
    private final LinearLayout stageBox;

    MatterPicker(Activity a, LinearLayout f, String savedMatter, String savedStage) {
        this(a, f, savedMatter, savedStage, false);
    }

    /** allowCreateNew adds "+ Create new case" right after the Vault (used when a PDF is being attached). */
    MatterPicker(Activity a, LinearLayout f, String savedMatter, String savedStage, boolean allowCreateNew) {
        items.add(VAULT);
        if (allowCreateNew) items.add(CREATE_NEW);
        for (DiaryStore.HCase hc : new DiaryStore(a).cases()) items.add(hc.title());
        String m = savedMatter == null ? "" : savedMatter.trim();
        if (m.isEmpty() || m.equals(VAULT_SAVED)) {
            matter = VAULT;
        } else {
            matter = m;
            if (!items.contains(m)) items.add(allowCreateNew ? 2 : 1, m);   // older value stays selectable
        }
        stage = savedStage == null ? "" : savedStage;

        stageBox = new LinearLayout(a);
        stageBox.setOrientation(LinearLayout.VERTICAL);
        f.addView(stageBox);
        LegalUi.label(a, stageBox, "Stage");
        final StageStore stages = new StageStore(a);
        stageTv = FieldStyle.dropdown(a, stageBox, "Select stage", v ->
                PickerDialogs.stageSheet(a, "Stage", () -> stages.list(), stage,
                        s -> {
                            stage = s;
                            refresh();
                        },
                        s -> stages.add(s),
                        (old, neu) -> {
                            stages.rename(old, neu);
                            if (old.equals(stage)) stage = neu;
                            refresh();
                        },
                        gone -> {
                            stages.delete(gone);
                            if (gone.equals(stage)) stage = "";
                            refresh();
                        },
                        (i, j) -> stages.swap(i, j)),
                new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        LegalUi.label(a, f, "Attach to Matter (Optional)");
        matterTv = FieldStyle.dropdown(a, f, VAULT, v ->
                PickerDialogs.optionSheet(a, "Attach to Matter", "Saved cases", items,
                        items.indexOf(matter), i -> {
                            matter = items.get(i);
                            refresh();
                            if (onChange != null) onChange.run();
                        }), new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        refresh();
    }

    private void refresh() {
        FieldStyle.setDropdownValue(matterTv, matter, VAULT);
        FieldStyle.setDropdownValue(stageTv, stage, "Select stage");
    }

    /** Text saved on the document. */
    String matter() {
        return matter.equals(VAULT) ? VAULT_SAVED : matter;
    }

    void onMatterChange(Runnable r) { onChange = r; }

    /** Opens the Stage list as if the field was tapped. */
    void openStage() { ((android.view.View) stageTv.getTag()).performClick(); }

    /** True while the picked matter is the General Document Vault. */
    boolean isGeneral() { return matter.equals(VAULT); }

    boolean isCreateNew() {
        return matter.equals(CREATE_NEW);
    }

    String stage() {
        return stage;
    }

    boolean valid() {
        return true;
    }
}
