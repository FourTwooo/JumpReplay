package com.fourtwo.hookintent.library;

import android.content.Context;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatEditText;
import androidx.fragment.app.FragmentActivity;

import com.fourtwo.hookintent.R;
import com.fourtwo.hookintent.replay.ExtrasSession;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Parameter list and its inline detail pane. All changes belong to the current draft. */
final class IntentParameterEditor {
    private final Context theme;
    private final View content, list, toolbar, tableHeader, undoBar;
    private final LinearLayout form;
    private final Button add, undo;
    private final TextView removedLabel;
    private final ScrollView scroll;
    private final Runnable stateChanged;
    private final IntentParameterTable table;
    private final IntentParameterPane pane;

    private final Map<String, Field> original = new LinkedHashMap<>();
    private final Map<String, String> values = new LinkedHashMap<>();
    private final Map<String, ParameterValue> additions = new LinkedHashMap<>();
    private final Set<String> removals = new LinkedHashSet<>();
    private final Map<String, AppCompatEditText> inputs = new LinkedHashMap<>();
    private AppCompatEditText dataInput;
    private String data;
    private Field opened;
    private Removed removed;
    private boolean canAdd, enabled = true, dataEditable = true, ready;
    private int listOffset;

    IntentParameterEditor(FragmentActivity owner, Context theme, View content, Runnable stateChanged) {
        this.theme = theme;
        this.content = content;
        this.stateChanged = stateChanged;
        list = content.findViewById(R.id.library_parameter_list);
        toolbar = content.findViewById(R.id.library_parameter_toolbar);
        tableHeader = content.findViewById(R.id.library_replay_table_header);
        form = content.findViewById(R.id.library_replay_form);
        table = new IntentParameterTable(owner, theme, LayoutInflater.from(theme), form);
        scroll = content.findViewById(R.id.library_replay_scroll);
        pane = new IntentParameterPane(theme, content);
        removedLabel = content.findViewById(R.id.library_parameter_removed);
        undoBar = content.findViewById(R.id.library_parameter_undo_bar);
        add = content.findViewById(R.id.library_parameter_add);
        undo = content.findViewById(R.id.library_parameter_undo);
        add.setOnClickListener(view -> open(null));
        undo.setOnClickListener(view -> undo());
        clear();
    }

    void clear() {
        opened = null;
        removed = null;
        canAdd = false;
        ready = false;
        data = null;
        dataEditable = true;
        original.clear();
        values.clear();
        additions.clear();
        removals.clear();
        pane.hide();
        list.setVisibility(View.VISIBLE);
        renderTable();
        scroll.scrollTo(0, 0);
    }

    void show(@Nullable String data, List<Field> fields, @Nullable Edits saved, boolean canAdd) {
        show(data, fields, saved, canAdd, true);
    }

    void show(@Nullable String data, List<Field> fields, @Nullable Edits saved, boolean canAdd, boolean dataEditable) {
        clear();
        ready = true;
        this.canAdd = canAdd;
        this.dataEditable = dataEditable;
        this.data = saved != null && saved.data != null && data != null ? saved.data : data;
        for (Field field : fields) original.putIfAbsent(field.name, field);
        if (saved != null) {
            for (Field field : original.values()) {
                if (field.removable && saved.removals.contains(field.name)) removals.add(field.name);
                else if (field.editable && saved.values.containsKey(field.name)) values.put(field.name, saved.values.get(field.name));
            }
            if (canAdd) for (Map.Entry<String, ParameterValue> entry : saved.additions.entrySet()) {
                if (!original.containsKey(entry.getKey()) || removals.contains(entry.getKey())) {
                    additions.put(entry.getKey(), entry.getValue());
                }
            }
        }
        renderTable();
    }

    Edits edits() {
        saveInline();
        return new Edits(data, new LinkedHashMap<>(values), new LinkedHashMap<>(additions), new LinkedHashSet<>(removals));
    }

    boolean showingDetails() { return pane.view().getVisibility() == View.VISIBLE; }

    boolean handleBack(int code, KeyEvent event) {
        return pane.handleBack(code, event);
    }

    boolean closeDetails() {
        if (!showingDetails()) return false;
        opened = null;
        pane.hide();
        list.setVisibility(View.VISIBLE);
        content.requestFocus();
        renderTable();
        // The old list height is restored on its next layout pass.
        scroll.post(() -> { if (!showingDetails()) scroll.scrollTo(0, listOffset); });
        stateChanged.run();
        return true;
    }

    void setEnabled(boolean enabled) {
        this.enabled = enabled;
        pane.setEnabled(enabled);
        add.setEnabled(enabled);
        undo.setEnabled(enabled);
        if (dataInput != null) dataInput.setEnabled(enabled);
        for (AppCompatEditText input : inputs.values()) input.setEnabled(enabled);
    }

    private void renderTable() {
        form.removeAllViews();
        inputs.clear();
        dataInput = null;
        toolbar.setVisibility(canAdd ? View.VISIBLE : View.GONE);
        boolean hasRows = data != null || original.size() > removals.size() || !additions.isEmpty();
        tableHeader.setVisibility(hasRows ? View.VISIBLE : View.GONE);
        if (data != null) {
            String label = theme.getString(R.string.library_replay_data);
            if (dataEditable) dataInput = table.input(label, "", data, null);
            else table.readOnly(label, "", data, null);
        }
        for (Field field : original.values()) {
            if (!removals.contains(field.name)) {
                append(field, values.getOrDefault(field.name, field.value));
            }
        }
        for (Map.Entry<String, ParameterValue> entry : additions.entrySet()) {
            ParameterValue added = entry.getValue();
            append(new Field(entry.getKey(), added.type, added.text, true, true), added.text);
        }
        if (!hasRows && ready) table.addBodyText(theme.getText(R.string.library_replay_no_extras));
        undoBar.setVisibility(removed != null && !showingDetails() ? View.VISIBLE : View.GONE);
        if (removed != null) removedLabel.setText(theme.getString(R.string.library_parameter_removed, removed.name));
        setEnabled(enabled);
    }

    private void append(Field field, String text) {
        Runnable details = field.editable || field.removable ? () -> open(field) : null;
        if (field.editable) inputs.put(field.name, table.input(field.name, field.type, text, details));
        else table.readOnly(field.name, field.type, text, details);
    }

    private void saveInline() {
        if (showingDetails()) return;
        if (dataInput != null) data = dataInput.getText().toString();
        for (Map.Entry<String, AppCompatEditText> input : inputs.entrySet()) {
            String name = input.getKey();
            String text = input.getValue().getText().toString();
            ParameterValue added = additions.get(name);
            if (added == null) saveValue(original.get(name), text);
            else if (!added.text.equals(text)) additions.put(name, new ParameterValue(added.type, text));
        }
    }

    private void saveValue(Field field, String text) {
        if (Objects.equals(text, field.value)) values.remove(field.name);
        else values.put(field.name, text);
    }

    private void open(@Nullable Field field) {
        if (!enabled || showingDetails() || field == null && !canAdd) return;
        saveInline();
        hideKeyboard();
        listOffset = scroll.getScrollY();
        opened = field;
        boolean adding = field == null;
        ParameterValue added = adding ? null : additions.get(field.name);
        String text = adding ? "" : added != null ? added.text : values.getOrDefault(field.name, field.value);
        undoBar.setVisibility(View.GONE);
        list.setVisibility(View.GONE);
        pane.show(adding ? null : field.name, adding ? "" : field.type, text,
                !adding && field.editable, !adding && field.removable, adding, false,
                new IntentParameterPane.Actions() {
                    @Override public void save(String name, String selectedType, String value) {
                        saveDetails(name, selectedType, value);
                    }
                    @Override public void remove() { IntentParameterEditor.this.remove(); }
                    @Override public void setNull() { }
                    @Override public void cancel() { closeDetails(); }
                });
        scroll.scrollTo(0, 0);
        stateChanged.run();
    }

    private void saveDetails(String name, String selectedType, String text) {
        if (!enabled || !showingDetails()) return;
        boolean adding = opened == null;
        if (adding) {
            if (name.trim().isEmpty()) {
                pane.showError(theme.getText(R.string.library_parameter_name_required));
                return;
            }
            if (additions.containsKey(name) || original.containsKey(name) && !removals.contains(name)) {
                pane.showError(theme.getText(R.string.library_parameter_duplicate));
                return;
            }
            if (!validate(name, selectedType, text)) return;
            additions.put(name, new ParameterValue(selectedType, text));
            if (removed != null && name.equals(removed.name)) removed = null;
        } else if (opened.editable) {
            ParameterValue added = additions.get(name);
            if (IntentParameterPane.isBasicType(opened.type) && !validate(name, opened.type, text)) return;
            if (added == null) saveValue(opened, text);
            else additions.put(name, new ParameterValue(added.type, text));
        }
        closeDetails();
    }

    private boolean validate(String name, String type, String text) {
        try {
            ExtrasSession.putScalarExtra(new Bundle(), name, type, text);
            return true;
        } catch (IllegalArgumentException failure) {
            pane.showError(failure.getMessage());
            return false;
        }
    }

    private void remove() {
        if (!enabled || opened == null || !opened.removable) return;
        String name = opened.name;
        ParameterValue added = additions.remove(name);
        removed = new Removed(name, values.remove(name), added);
        if (added == null) removals.add(name);
        closeDetails();
    }

    private void undo() {
        if (!enabled || removed == null) return;
        saveInline();
        if (removed.added != null) additions.put(removed.name, removed.added);
        else {
            removals.remove(removed.name);
            if (removed.edit != null) values.put(removed.name, removed.edit);
        }
        removed = null;
        renderTable();
    }

    private void hideKeyboard() {
        InputMethodManager keyboard = theme.getSystemService(InputMethodManager.class);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(content.getWindowToken(), 0);
    }

    static final class Field {
        final String name, type, value;
        final boolean editable, removable;

        Field(String name, String type, String value, boolean editable, boolean removable) {
            this.name = name;
            this.type = type;
            this.value = value;
            this.editable = editable;
            this.removable = removable;
        }
    }

    static final class Edits {
        final String data;
        final Map<String, String> values;
        final Map<String, ParameterValue> additions;
        final Set<String> removals;

        Edits(String data, Map<String, String> values, Map<String, ParameterValue> additions, Set<String> removals) {
            this.data = data;
            this.values = values;
            this.additions = additions;
            this.removals = removals;
        }
    }

    private static final class Removed {
        final String name, edit;
        final ParameterValue added;

        Removed(String name, String edit, ParameterValue added) {
            this.name = name;
            this.edit = edit;
            this.added = added;
        }
    }
}
