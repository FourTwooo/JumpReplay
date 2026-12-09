package com.fourtwo.hookintent.library;

import android.content.Context;
import android.text.method.KeyListener;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatEditText;
import androidx.appcompat.widget.AppCompatSpinner;

import com.fourtwo.hookintent.R;

/** The shared inline parameter form. Its caller owns the draft and its validation. */
final class IntentParameterPane {
    private static final String[] TYPE_LABELS = {
            "String", "Int", "Boolean", "Long", "Float", "Double", "Byte", "Short", "Char"
    };
    private static final Class<?>[] TYPES = {
            String.class, Integer.class, Boolean.class, Long.class, Float.class, Double.class,
            Byte.class, Short.class, Character.class
    };

    interface Actions {
        void save(String name, @Nullable String selectedType, String value);
        void remove();
        void setNull();
        void cancel();
    }

    private final Context theme;
    private final View pane, typeBox, readOnlyType;
    private final TextView title, exactType, error;
    private final AppCompatEditText key, value;
    private final KeyListener keyListener, valueListener;
    private final AppCompatSpinner typePicker;
    private final Button done, remove, setNull, cancel;
    private Actions actions;
    private boolean enabled = true;

    IntentParameterPane(Context theme, View content) {
        this.theme = theme;
        pane = content.findViewById(R.id.library_parameter_detail);
        title = pane.findViewById(R.id.library_parameter_detail_title);
        typeBox = pane.findViewById(R.id.library_parameter_type_box);
        readOnlyType = pane.findViewById(R.id.library_parameter_type_readonly);
        exactType = pane.findViewById(R.id.library_parameter_exact_type);
        error = pane.findViewById(R.id.library_parameter_error);
        key = pane.findViewById(R.id.library_parameter_key);
        value = pane.findViewById(R.id.library_parameter_value);
        keyListener = key.getKeyListener();
        valueListener = value.getKeyListener();
        typePicker = pane.findViewById(R.id.library_parameter_type_picker);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(theme, R.layout.row_library_replay_choice, TYPE_LABELS);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        typePicker.setAdapter(adapter);
        done = pane.findViewById(R.id.library_parameter_done);
        remove = pane.findViewById(R.id.library_parameter_delete);
        setNull = pane.findViewById(R.id.library_parameter_null);
        cancel = pane.findViewById(R.id.library_parameter_cancel);
        done.setOnClickListener(view -> {
            if (actions == null || !enabled) return;
            String type = typeBox.getVisibility() == View.VISIBLE
                    ? TYPES[Math.max(0, typePicker.getSelectedItemPosition())].getName() : null;
            actions.save(key.getText().toString(), type, value.getText().toString());
        });
        remove.setOnClickListener(view -> { if (actions != null && enabled) actions.remove(); });
        setNull.setOnClickListener(view -> { if (actions != null && enabled) actions.setNull(); });
        cancel.setOnClickListener(view -> { if (actions != null && enabled) actions.cancel(); });
    }

    View view() { return pane; }

    void show(@Nullable String name, String type, String text, boolean editable, boolean removable,
            boolean chooseType, boolean nullable, Actions actions) {
        this.actions = actions;
        boolean adding = name == null;
        boolean selectingType = adding || chooseType;
        title.setText(adding ? R.string.library_parameter_add : R.string.library_parameter_detail);
        key.setText(adding ? "" : name);
        key.setKeyListener(adding ? keyListener : null);
        typeBox.setVisibility(selectingType ? View.VISIBLE : View.GONE);
        readOnlyType.setVisibility(selectingType ? View.GONE : View.VISIBLE);
        if (selectingType) typePicker.setSelection(typeIndex(type));
        else {
            exactType.setText(type);
            readOnlyType.scrollTo(0, 0);
        }
        value.setText(text);
        value.setKeyListener(adding || editable ? valueListener : null);
        remove.setVisibility(removable ? View.VISIBLE : View.GONE);
        setNull.setVisibility(nullable ? View.VISIBLE : View.GONE);
        done.setText(adding ? R.string.library_parameter_add_confirm : R.string.library_parameter_done);
        error.setVisibility(View.GONE);
        pane.setVisibility(View.VISIBLE);
        pane.requestFocus();
    }

    void hide() {
        if (pane.getVisibility() == View.VISIBLE) leaveInput();
        actions = null;
        pane.setVisibility(View.GONE);
    }

    void setEnabled(boolean enabled) {
        this.enabled = enabled;
        key.setEnabled(enabled);
        value.setEnabled(enabled);
        typePicker.setEnabled(enabled);
        done.setEnabled(enabled);
        remove.setEnabled(enabled);
        setNull.setEnabled(enabled);
        cancel.setEnabled(enabled);
    }

    void showError(CharSequence message) {
        error.setText(message);
        error.setVisibility(View.VISIBLE);
    }

    boolean handleBack(int code, KeyEvent event) {
        if (code != KeyEvent.KEYCODE_BACK || pane.getVisibility() != View.VISIBLE) return false;
        if (enabled && event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
            // Some floating dialogs receive Back before the input method.
            if (key.hasFocus() || value.hasFocus()) leaveInput();
            else if (actions != null) actions.cancel();
        }
        return true;
    }

    private void leaveInput() {
        InputMethodManager keyboard = theme.getSystemService(InputMethodManager.class);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(pane.getWindowToken(), 0);
        pane.requestFocus();
    }

    static boolean isBasicType(String type) {
        for (Class<?> basic : TYPES) if (basic.getName().equals(type)) return true;
        return false;
    }

    private static int typeIndex(String type) {
        for (int i = 0; i < TYPES.length; i++) if (TYPES[i].getName().equals(type)) return i;
        return 0;
    }
}
