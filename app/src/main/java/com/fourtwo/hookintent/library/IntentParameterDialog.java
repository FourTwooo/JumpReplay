package com.fourtwo.hookintent.library;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.view.ContextThemeWrapper;
import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;

import com.fourtwo.hookintent.R;

import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.function.Consumer;

/** Edits the Intent in the interceptor without dispatching it. */
public final class IntentParameterDialog {
    private final FragmentActivity owner;
    private final IntentUriDraft draft;
    private final Consumer<String> onApplied;
    private AlertDialog dialog;
    private final LifecycleEventObserver lifecycle = (source, event) -> {
        if (event == Lifecycle.Event.ON_DESTROY) dialog.dismiss();
    };
    private TextView status;
    private IntentParameterEditor editor;

    private IntentParameterDialog(FragmentActivity owner, IntentUriDraft draft, Consumer<String> onApplied) {
        this.owner = owner;
        this.draft = draft;
        this.onApplied = onApplied;
    }

    public static void show(FragmentActivity owner, String inputText, Consumer<String> onApplied)
            throws URISyntaxException {
        if (!owner.isFinishing() && !owner.isDestroyed()) {
            new IntentParameterDialog(owner, new IntentUriDraft(inputText), onApplied).show();
        }
    }

    private void show() {
        Context theme = new ContextThemeWrapper(owner, R.style.Theme_HookIntent_LibraryReplay);
        LayoutInflater inflater = LayoutInflater.from(theme);
        View content = inflater.inflate(R.layout.dialog_library_replay, null, false);
        TextView title = content.findViewById(R.id.library_replay_title);
        title.setText(R.string.intercept_visual_edit);
        TextView subtitle = content.findViewById(R.id.library_replay_app_package);
        Intent target = draft.intent;
        ComponentName component = target.getComponent();
        String targetPackage = component == null ? target.getPackage() : component.getPackageName();
        subtitle.setText(targetPackage);
        subtitle.setVisibility(TextUtils.isEmpty(targetPackage) ? View.GONE : View.VISIBLE);
        content.findViewById(R.id.library_replay_more).setVisibility(View.GONE);
        content.findViewById(R.id.library_replay_sample_region).setVisibility(View.GONE);
        content.findViewById(R.id.library_replay_mode_group).setVisibility(View.GONE);
        List<IntentParameterEditor.Field> fields = new ArrayList<>();
        Bundle extras = target.getExtras();
        if (extras != null) {
            for (String key : new TreeSet<>(extras.keySet())) {
                Object value = extras.get(key);
                fields.add(new IntentParameterEditor.Field(key, value == null ? "null" : value.getClass().getName(),
                        String.valueOf(value), value != null, true));
            }
        }
        status = content.findViewById(R.id.library_replay_status);
        Button apply = content.findViewById(R.id.library_replay_send);
        apply.setText(R.string.extras_apply);
        apply.setEnabled(true);
        editor = new IntentParameterEditor(owner, theme, content,
                () -> apply.setEnabled(!editor.showingDetails()));
        editor.show(target.getDataString(), fields, null, true);
        apply.setOnClickListener(view -> apply());
        dialog = new AlertDialog.Builder(owner, R.style.Theme_HookIntent_LibraryReplay).setView(content).create();
        content.findViewById(R.id.library_replay_close).setOnClickListener(view -> dialog.dismiss());
        dialog.setOnKeyListener((ignored, key, event) -> editor.handleBack(key, event));
        dialog.setOnDismissListener(ignored -> owner.getLifecycle().removeObserver(lifecycle));
        dialog.show();
        owner.getLifecycle().addObserver(lifecycle);
        if (dialog.getWindow() != null) dialog.getWindow().setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                        | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        content.requestFocus();
    }

    private void apply() {
        try {
            IntentParameterEditor.Edits edits = editor.edits();
            onApplied.accept(draft.apply(edits.values, edits.additions, edits.removals, edits.data));
            dialog.dismiss();
        } catch (RuntimeException error) {
            status.setText(TextUtils.isEmpty(error.getMessage()) ? error.getClass().getSimpleName() : error.getMessage());
            status.setVisibility(View.VISIBLE);
        }
    }
}
