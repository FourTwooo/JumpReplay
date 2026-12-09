package com.fourtwo.hookintent.library;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.view.ContextThemeWrapper;
import androidx.appcompat.widget.AppCompatSpinner;
import androidx.appcompat.widget.PopupMenu;
import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;
import androidx.lifecycle.LifecycleOwner;

import com.fourtwo.hookintent.IntentIntercept;
import com.fourtwo.hookintent.R;
import com.fourtwo.hookintent.base.DetailPayloadStore;
import com.fourtwo.hookintent.manager.PermissionManager;
import com.fourtwo.hookintent.replay.ReplayFeedback;
import com.fourtwo.hookintent.ui.replay.ReplayTemplateDialogs;
import com.fourtwo.hookintent.utils.AppDialogs;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

/** One Activity and its cached Intent variants, with temporary edits kept in the dialog. */
final class LibraryReplayDialog {
    private enum Action { REPLAY, COPY_URI, OPEN_INTERCEPTOR }

    private final FragmentActivity owner;
    private final LifecycleOwner lifecycle;
    private final Context theme;
    private final LayoutInflater inflater;
    private final String packageName;
    private final PackageActivityCatalog.Activity activity;
    private final CharSequence title, metadata;
    private final List<IntentLibrary.Observation> samples;
    private final BiConsumer<IntentLibrary.Observation, Runnable> deleteSample;
    private final Map<Long, IntentParameterEditor.Edits> editsBySample = new LinkedHashMap<>();
    private AlertDialog dialog, replayConfirmation;
    private final LifecycleEventObserver destroyObserver = (source, event) -> {
        if (event == Lifecycle.Event.ON_DESTROY && dialog != null) dialog.dismiss();
    };

    private AppCompatSpinner samplePicker;
    private Spinner launchMode;
    private View more, sampleRegion, form;
    private Button replayButton;
    private IntentParameterEditor parameters;
    private TextView sampleInfo, status;
    private LibraryReplayDraft draft;
    private IntentLibrary.Observation sample;
    private Runnable cancelWork;
    private int selected = -2, generation;
    private boolean sending;

    LibraryReplayDialog(FragmentActivity owner, LifecycleOwner lifecycle, String packageName,
            PackageActivityCatalog.Activity activity, CharSequence title, CharSequence metadata,
            BiConsumer<IntentLibrary.Observation, Runnable> deleteSample) {
        this.owner = owner;
        this.lifecycle = lifecycle;
        this.theme = new ContextThemeWrapper(owner, R.style.Theme_HookIntent_LibraryReplay);
        this.inflater = LayoutInflater.from(theme);
        this.packageName = packageName;
        this.activity = activity;
        this.title = title;
        this.metadata = metadata;
        this.samples = new ArrayList<>(activity.observations);
        this.deleteSample = deleteSample;
    }

    void show(Snapshot restored) {
        if (restored != null) editsBySample.putAll(restored.edits);
        View content = inflater.inflate(R.layout.dialog_library_replay, null, false);
        TextView heading = content.findViewById(R.id.library_replay_title);
        heading.setText(title);
        TextView targetPackage = content.findViewById(R.id.library_replay_app_package);
        targetPackage.setText(packageName);
        sampleRegion = content.findViewById(R.id.library_replay_sample_region);
        samplePicker = content.findViewById(R.id.library_replay_sample_picker);
        sampleInfo = content.findViewById(R.id.library_replay_sample_info);
        form = content.findViewById(R.id.library_replay_form);
        parameters = new IntentParameterEditor(owner, theme, content, this::refreshButtons);
        status = content.findViewById(R.id.library_replay_status);
        launchMode = content.findViewById(R.id.library_replay_mode);
        replayButton = content.findViewById(R.id.library_replay_send);
        more = content.findViewById(R.id.library_replay_more);
        List<String> modes = new ArrayList<>();
        modes.add(theme.getString(R.string.library_replay_normal));
        Collections.addAll(modes, theme.getResources().getStringArray(R.array.items_array));
        setChoices(launchMode, modes);
        if (restored != null) launchMode.setSelection(Math.max(0, Math.min(restored.launchMode, modes.size() - 1)));
        dialog = new AlertDialog.Builder(owner, R.style.Theme_HookIntent_LibraryReplay).setView(content).create();
        content.findViewById(R.id.library_replay_close).setOnClickListener(view -> dialog.dismiss());
        dialog.setOnKeyListener((ignored, code, event) -> parameters.handleBack(code, event));
        replayButton.setOnClickListener(view -> requestAction(Action.REPLAY));
        more.setOnClickListener(view -> showActions());
        dialog.setOnDismissListener(ignored -> {
            generation++;
            cancelWork();
            if (replayConfirmation != null) replayConfirmation.dismiss();
            lifecycle.getLifecycle().removeObserver(destroyObserver);
        });
        dialog.show();
        lifecycle.getLifecycle().addObserver(destroyObserver);
        if (dialog.getWindow() != null) dialog.getWindow().setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                        | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        content.requestFocus();
        updateSamplePicker(restored == null ? 0 : samplePosition(restored.sampleId));
    }

    private int samplePosition(long id) {
        if (id == 0 && activity.declaration != null) return samples.size();
        for (int i = 0; i < samples.size(); i++) {
            if (samples.get(i).id == id) return i;
        }
        return 0;
    }

    private void updateSamplePicker(int position) {
        samplePicker.setOnItemSelectedListener(null);
        sampleRegion.setVisibility(samples.isEmpty() ? View.GONE : View.VISIBLE);
        LibrarySamplePickerAdapter options = new LibrarySamplePickerAdapter(theme, samples,
                !samples.isEmpty() && activity.declaration != null);
        samplePicker.setAdapter(options);
        int index = samples.isEmpty() ? -1 : Math.min(position, options.getCount() - 1);
        if (index >= 0) samplePicker.setSelection(index);
        select(index);
        samplePicker.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int item, long id) {
                if (item != selected && item < options.getCount()) select(item);
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    private void select(int position) {
        if (sending) return;
        if (draft != null) editsBySample.put(sampleKey(), parameters.edits());
        cancelWork();
        int request = ++generation;
        selected = position;
        sample = position < 0 || position >= samples.size() ? null : samples.get(position);
        draft = null;
        parameters.clear();
        sampleInfo.setText(sample == null ? theme.getString(R.string.library_origin_declared) : describe(sample));
        sampleInfo.setVisibility(sample == null ? View.GONE : View.VISIBLE);
        showStatus(theme.getString(R.string.extras_loading));
        refreshButtons();

        Intent declared = null;
        if (sample == null && activity.declaration != null) {
            declared = new Intent().setComponent(new ComponentName(packageName, activity.name));
            if (activity.declaration.launcher) declared.setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
        }
        if (sample == null && declared == null) {
            showStatus("");
            refreshButtons();
            return;
        }
        cancelWork = LibraryReplayDraft.load(owner, sample, declared, (loaded, error) -> {
            if (!active(request)) return;
            cancelWork = null;
            draft = loaded;
            refreshButtons();
            if (error != null || loaded == null) {
                if (sample != null) renderReadOnly(sample);
                showStatus(error == null ? theme.getString(R.string.extras_missing_snapshot) : message(error));
                return;
            }
            List<IntentParameterEditor.Field> fields = new ArrayList<>();
            boolean canEdit = loaded.fieldError == null;
            for (LibraryReplayDraft.Field field : loaded.fields) {
                fields.add(new IntentParameterEditor.Field(field.name, field.type, field.value,
                        field.editable, canEdit));
            }
            if (isPartial()) {
                for (IntentLibrary.Parameter parameter : loaded.omittedParameters) {
                    fields.add(new IntentParameterEditor.Field(parameter.name, parameter.type, parameter.example,
                            false, false));
                }
                showStatus(theme.getString(R.string.library_replay_partial_warning));
            } else if (loaded.fieldError != null) showStatus(theme.getString(R.string.library_replay_edit_unavailable,
                    message(loaded.fieldError)));
            else showStatus("");
            parameters.show(loaded.original.getDataString(), fields, editsBySample.get(sampleKey()), canEdit);
        });
    }

    private String describe(IntentLibrary.Observation row) {
        String version = IntentLibraryFragment.version(theme, row.destinationVersionName, row.destinationVersionCode);
        return version + " · " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                .format(new Date(row.seenAt));
    }

    private void renderReadOnly(IntentLibrary.Observation row) {
        List<IntentParameterEditor.Field> fields = new ArrayList<>();
        for (IntentLibrary.Parameter parameter : row.parameters) {
            fields.add(new IntentParameterEditor.Field(parameter.name, parameter.type, parameter.example,
                    false, false));
        }
        parameters.show(row.data.isEmpty() ? null : row.data, fields, null, false, false);
    }

    private void showActions() {
        PopupMenu popup = new PopupMenu(theme, more);
        popup.getMenu().add(R.string.library_replay_info).setOnMenuItemClickListener(item -> {
            showInfo();
            return true;
        });
        popup.getMenu().add(R.string.detail_open_interceptor).setEnabled(draft != null)
                .setOnMenuItemClickListener(item -> {
                    requestAction(Action.OPEN_INTERCEPTOR);
                    return true;
                });
        if (draft != null && draft.uriExportable) {
            popup.getMenu().add(R.string.library_copy_uri).setOnMenuItemClickListener(item -> {
                submit(Action.COPY_URI);
                return true;
            });
        }
        IntentLibrary.Observation selectedSample = sample;
        if (selectedSample != null) {
            popup.getMenu().add(R.string.delete).setOnMenuItemClickListener(item -> {
                deleteSample.accept(selectedSample, () -> {
                    if (dialog.isShowing()) draftsRemoved(selectedSample);
                });
                return true;
            });
        }
        popup.show();
    }

    private void showInfo() {
        StringBuilder info = new StringBuilder(metadata);
        if (sample != null) {
            info.append("\n\n").append(theme.getText(sample.delivered ? R.string.library_delivered
                    : R.string.library_requested));
            appendInfo(info, R.string.library_target_version,
                    IntentLibraryFragment.version(theme, sample.destinationVersionName, sample.destinationVersionCode));
            appendInfo(info, R.string.library_action, sample.action);
            appendInfo(info, R.string.library_mime, sample.mimeType);
            appendInfo(info, R.string.library_categories, TextUtils.join("\n", sample.categories));
            if (!sample.sourcePackage.isEmpty()) appendInfo(info, R.string.library_source,
                    sample.sourcePackage + " · " + IntentLibraryFragment.version(theme,
                            sample.sourceVersionName, sample.sourceVersionCode));
        }
        AlertDialog details = AppDialogs.builder(owner).setTitle(R.string.library_replay_info)
                .setMessage(info)
                .setPositiveButton(R.string.library_close, null)
                .show();
        TextView text = details.findViewById(android.R.id.message);
        if (text != null) text.setTextIsSelectable(true);
    }

    private void appendInfo(StringBuilder info, int label, String value) {
        if (!value.isEmpty()) info.append("\n\n").append(theme.getText(label)).append('\n').append(value);
    }

    private void draftsRemoved(IntentLibrary.Observation removed) {
        int index = samples.indexOf(removed);
        samples.remove(removed);
        editsBySample.remove(removed.id);
        if (sample == removed) draft = null;
        if (samples.isEmpty() && activity.declaration == null) dialog.dismiss();
        else updateSamplePicker(Math.max(index, 0));
    }

    private void requestAction(Action action) {
        if (draft == null || sending || parameters.showingDetails() || replayConfirmation != null) return;
        if (!isPartial()) {
            submit(action);
            return;
        }
        LibraryReplayDraft current = draft;
        int request = generation;
        StringBuilder warning = new StringBuilder(theme.getString(R.string.library_replay_partial_explanation));
        if (!current.omittedParameters.isEmpty()) {
            warning.append("\n\n").append(theme.getText(R.string.library_replay_omitted_parameters));
            for (IntentLibrary.Parameter parameter : current.omittedParameters) {
                warning.append("\n• ").append(parameter.name).append(" (").append(parameter.type).append(')');
            }
        }
        replayConfirmation = AppDialogs.builder(owner)
                .setTitle(R.string.library_replay_partial_title)
                .setMessage(warning)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(action == Action.OPEN_INTERCEPTOR ? R.string.detail_open_interceptor
                        : R.string.library_replay_partial_continue, (ignored, which) -> {
                    if (active(request) && draft == current) submit(action);
                }).show();
        replayConfirmation.setOnDismissListener(ignored -> replayConfirmation = null);
    }

    private void submit(Action action) {
        if (draft == null || sending) return;
        IntentParameterEditor.Edits edits = parameters.edits();
        LibraryReplayDraft current = draft;
        int modeIndex = launchMode.getSelectedItemPosition();
        String mode = (String) launchMode.getSelectedItem();
        int request = generation;
        sending = true;
        refreshButtons();
        InputMethodManager keyboard = owner.getSystemService(InputMethodManager.class);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(form.getWindowToken(), 0);
        cancelWork = current.build(owner, edits.values, edits.additions, edits.removals, (target, error) -> {
            if (!active(request)) return;
            cancelWork = null;
            if (error != null) {
                finishOperation(error, action);
                return;
            }
            try {
                if (!activity.name.isEmpty()) {
                    target.setComponent(ComponentName.createRelative(packageName, activity.name));
                }
                if (edits.data != null && !edits.data.equals(target.getDataString())) {
                    target.setDataAndType(edits.data.trim().isEmpty() ? null : Uri.parse(edits.data.trim()), target.getType());
                }
                switch (action) {
                    case COPY_URI:
                        ReplayTemplateDialogs.copy(owner, R.string.library_copy_uri, target.toUri(Intent.URI_INTENT_SCHEME));
                        finishOperation(null, action);
                        break;
                    case OPEN_INTERCEPTOR:
                        openInterceptor(current, target, request);
                        break;
                    case REPLAY:
                        PermissionManager.startActivity(owner, target, modeIndex > 0, mode,
                                failure -> finishOperation(failure, action));
                        break;
                }
            } catch (RuntimeException errorSending) {
                finishOperation(errorSending, action);
            }
        });
    }

    private void openInterceptor(LibraryReplayDraft current, Intent target, int request) {
        IntentLibrary.UI_IO.execute(() -> {
            try {
                String token = current.saveInterceptorDraft(owner.getApplicationContext(), target);
                owner.runOnUiThread(() -> {
                    if (!active(request)) return;
                    try {
                        owner.startActivity(new Intent(owner, IntentIntercept.class)
                                .putExtra(DetailPayloadStore.EXTRA_TOKEN, token));
                        finishOperation(null, Action.OPEN_INTERCEPTOR);
                    } catch (RuntimeException error) {
                        finishOperation(error, Action.OPEN_INTERCEPTOR);
                    }
                });
            } catch (RuntimeException | LinkageError error) {
                Exception failure = error instanceof Exception ? (Exception) error : new IllegalStateException(error);
                owner.runOnUiThread(() -> {
                    if (active(request)) finishOperation(failure, Action.OPEN_INTERCEPTOR);
                });
            }
        });
    }

    private void finishOperation(Exception error, Action action) {
        if (error != null || action == Action.REPLAY) {
            ReplayFeedback.Attempt attempt = ReplayFeedback.begin(owner);
            if (error == null) attempt.sent();
            else attempt.failed(error);
            attempt.announce();
        }
        if (!dialog.isShowing()) return;
        sending = false;
        refreshButtons();
    }

    private long sampleKey() { return sample == null ? 0 : sample.id; }

    Snapshot snapshot() {
        if (dialog == null || !dialog.isShowing()) return null;
        Map<Long, IntentParameterEditor.Edits> drafts = new LinkedHashMap<>(editsBySample);
        if (draft != null) drafts.put(sampleKey(), parameters.edits());
        return new Snapshot(activity.selectionKey, sampleKey(), launchMode.getSelectedItemPosition(), drafts);
    }

    private boolean active(int request) { return request == generation && dialog.isShowing(); }
    private void cancelWork() {
        if (cancelWork != null) {
            cancelWork.run();
            cancelWork = null;
        }
    }

    private void refreshButtons() {
        boolean available = !sending && !parameters.showingDetails();
        replayButton.setEnabled(available && draft != null);
        replayButton.setText(isPartial() ? R.string.library_replay_partial_action : R.string.navigation_replay_start);
        more.setEnabled(available);
        launchMode.setEnabled(available && draft != null);
        samplePicker.setEnabled(available && samplePicker.getCount() > 1);
        parameters.setEnabled(!sending && draft != null);
    }

    private boolean isPartial() {
        return draft != null && draft.omittedParameters != null;
    }

    private void showStatus(CharSequence value) {
        status.setText(value);
        status.setTextColor(theme.getColor(isPartial() ? R.color.red : R.color.library_replay_workbench_secondary));
        status.setVisibility(TextUtils.isEmpty(value) ? View.GONE : View.VISIBLE);
    }

    private void setChoices(Spinner spinner, List<String> values) {
        ArrayAdapter<String> adapter = new ArrayAdapter<>(theme, R.layout.row_library_replay_choice, values);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
    }

    private static String message(Exception error) {
        return error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
    }

    static final class Snapshot {
        final String activityKey;
        final long sampleId;
        final int launchMode;
        final Map<Long, IntentParameterEditor.Edits> edits;

        Snapshot(String activityKey, long sampleId, int launchMode, Map<Long, IntentParameterEditor.Edits> edits) {
            this.activityKey = activityKey;
            this.sampleId = sampleId;
            this.launchMode = launchMode;
            this.edits = edits;
        }
    }

}
