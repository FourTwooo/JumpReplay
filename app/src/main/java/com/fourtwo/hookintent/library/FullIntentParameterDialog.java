package com.fourtwo.hookintent.library;

import android.content.Context;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.view.ContextThemeWrapper;
import androidx.fragment.app.FragmentActivity;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.LifecycleEventObserver;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.fourtwo.hookintent.R;
import com.fourtwo.hookintent.replay.ExtrasClient;
import com.fourtwo.hookintent.utils.AppDialogs;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

/** The workbench view of a complete Intent. Object decoding remains in the Extras codec. */
public final class FullIntentParameterDialog {
    private static final Location ROOT = new Location("root", "");
    private enum Editability { FULL, FIXED_SCHEMA, READ_ONLY }

    public static void show(FragmentActivity owner, Bundle record, @StringRes int title,
            @StringRes int confirmation, Consumer<Bundle> onApplied) {
        if (owner.isFinishing() || owner.isDestroyed()) return;
        new FullIntentParameterDialog(owner, record, onApplied, Editability.FULL)
                .show(owner.getText(title), confirmation, null, null);
    }

    public static void showWithFixedSchema(FragmentActivity owner, Bundle record, @StringRes int title,
            @StringRes int confirmation, Consumer<Bundle> onApplied, @Nullable Runnable onDismiss) {
        if (owner.isFinishing() || owner.isDestroyed()) return;
        new FullIntentParameterDialog(owner, record, onApplied, Editability.FIXED_SCHEMA)
                .show(owner.getText(title), confirmation, onDismiss, null);
    }

    public static void showReplay(FragmentActivity owner, Bundle record, CharSequence title, boolean editable,
            Consumer<Bundle> onReplay, Consumer<Bundle> onCopyLink) {
        if (owner.isFinishing() || owner.isDestroyed()) return;
        new FullIntentParameterDialog(owner, record, onReplay, editable ? Editability.FIXED_SCHEMA : Editability.READ_ONLY)
                .show(title, R.string.navigation_replay_start, null, onCopyLink);
    }

    private final FragmentActivity owner;
    private final Context theme;
    private final Consumer<Bundle> onApplied;
    private final Editability editability;
    private final LifecycleEventObserver lifecycle = (source, event) -> {
        if (event == Lifecycle.Event.ON_DESTROY && this.dialog != null) this.dialog.dismiss();
    };

    private Bundle draft;
    private List<Location> trail = Collections.singletonList(ROOT);
    private List<JSONObject> nodes = Collections.emptyList();
    private ExtrasClient client, connecting;
    private AlertDialog dialog;
    private View list, viewport, toolbar, header, breadcrumb, undoBar;
    private TextView status, path, removedLabel;
    private Button add, up, undo, apply, retry, copyLink;
    private RecyclerView rows;
    private IntentParameterPane pane;
    private IntentParameterTable table;
    private Removed removed;
    private Runnable retryAction;
    private boolean closed, busy, loaded, sandbox, requiresSandbox, projectionStale;

    private FullIntentParameterDialog(FragmentActivity owner, Bundle record, Consumer<Bundle> onApplied,
            Editability editability) {
        this.owner = owner;
        this.theme = new ContextThemeWrapper(owner, R.style.Theme_HookIntent_LibraryReplay);
        this.onApplied = onApplied;
        this.editability = editability;
        draft = new Bundle(record);
    }

    private void show(CharSequence title, @StringRes int confirmation, @Nullable Runnable onDismiss,
            @Nullable Consumer<Bundle> onCopyLink) {
        LayoutInflater inflater = LayoutInflater.from(theme);
        LinearLayout content = (LinearLayout) inflater.inflate(R.layout.dialog_library_replay, null, false);
        ((TextView) content.findViewById(R.id.library_replay_title)).setText(title);
        TextView subtitle = content.findViewById(R.id.library_replay_app_package);
        String source = draft.getString("packageName");
        if (TextUtils.isEmpty(source)) source = draft.getString("componentPackageName");
        subtitle.setText(source);
        subtitle.setVisibility(TextUtils.isEmpty(source) ? View.GONE : View.VISIBLE);
        content.findViewById(R.id.library_replay_sample_region).setVisibility(View.GONE);
        content.findViewById(R.id.library_replay_more).setVisibility(View.GONE);
        content.findViewById(R.id.library_replay_mode_group).setVisibility(View.GONE);
        viewport = content.findViewById(R.id.library_replay_scroll);
        LinearLayout listPanel = content.findViewById(R.id.library_parameter_list);
        ((ViewGroup) listPanel.getParent()).removeView(listPanel);
        // Give the list its own bounded height so large arrays keep recycled rows.
        listPanel.setPaddingRelative(AppDialogs.dp(theme, 14), 0, AppDialogs.dp(theme, 14), 0);
        content.addView(listPanel, content.indexOfChild(viewport), new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        list = listPanel;
        LinearLayout form = listPanel.findViewById(R.id.library_replay_form);
        table = new IntentParameterTable(owner, theme, inflater, form);
        rows = new RecyclerView(theme);
        rows.setLayoutManager(new LinearLayoutManager(theme));
        rows.setAdapter(new RowsAdapter());
        form.addView(rows, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        toolbar = listPanel.findViewById(R.id.library_parameter_toolbar);
        header = listPanel.findViewById(R.id.library_replay_table_header);
        add = listPanel.findViewById(R.id.library_parameter_add);
        breadcrumb = content.findViewById(R.id.library_parameter_breadcrumb);
        path = content.findViewById(R.id.library_parameter_path);
        up = content.findViewById(R.id.library_parameter_up);
        undoBar = content.findViewById(R.id.library_parameter_undo_bar);
        removedLabel = content.findViewById(R.id.library_parameter_removed);
        undo = content.findViewById(R.id.library_parameter_undo);
        retry = content.findViewById(R.id.library_parameter_retry);
        status = content.findViewById(R.id.library_replay_status);
        pane = new IntentParameterPane(theme, content);
        apply = content.findViewById(R.id.library_replay_send);
        apply.setText(confirmation);
        copyLink = content.findViewById(R.id.library_replay_copy_link);
        if (onCopyLink != null) {
            copyLink.setVisibility(View.VISIBLE);
            copyLink.setOnClickListener(view -> {
                if (available()) deliver(onCopyLink, false);
            });
        }

        add.setOnClickListener(view -> details(null));
        up.setOnClickListener(view -> goUp());
        undo.setOnClickListener(view -> undoRemoval());
        retry.setOnClickListener(view -> {
            if (!busy && retryAction != null) retryAction.run();
        });
        apply.setOnClickListener(view -> submit());
        dialog = new AlertDialog.Builder(owner, R.style.Theme_HookIntent_LibraryReplay).setView(content).create();
        content.findViewById(R.id.library_replay_close).setOnClickListener(view -> dialog.dismiss());
        dialog.setOnKeyListener((ignored, code, event) -> {
            if (pane.handleBack(code, event)) return true;
            if (code != KeyEvent.KEYCODE_BACK || atRoot()) return false;
            if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) goUp();
            return true;
        });
        dialog.setOnDismissListener(ignored -> {
            close();
            if (onDismiss != null) onDismiss.run();
        });
        dialog.show();
        if (dialog.getWindow() != null) dialog.getWindow().setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                        | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        owner.getLifecycle().addObserver(lifecycle);
        pane.hide();
        render();
        loadInitial();
    }

    private void loadInitial() {
        begin();
        connect(draft, sandbox, () -> load(trail, false), error -> fail(error, this::loadInitial));
    }

    private void connect(Bundle snapshot, boolean sandboxOnly, Runnable ready, Consumer<Exception> failed) {
        ExtrasClient opening = new ExtrasClient(owner, snapshot);
        connecting = opening;
        ExtrasClient.Callback result = (reply, error) -> {
            if (closed || connecting != opening) return;
            connecting = null;
            if (error != null) {
                opening.close();
                failed.accept(error);
                return;
            }
            Bundle verified = new Bundle(snapshot);
            try {
                ExtrasClient.updateDraft(verified, reply);
            } catch (JSONException | RuntimeException failure) {
                opening.close();
                failed.accept(failure);
                return;
            }
            if (client != null) client.close();
            client = opening;
            sandbox = "installed_apk".equals(reply.getString("environment"));
            requiresSandbox = ExtrasClient.needsSandboxForTopLevelEdit(reply);
            draft = verified;
            projectionStale = false;
            ready.run();
        };
        if (sandboxOnly) opening.openInSandbox(result);
        else opening.open(result);
    }

    private void load(List<Location> target, boolean resetScroll) {
        begin();
        client.children(target.get(target.size() - 1).id, (reply, error) -> {
            if (closed) return;
            if (error != null) {
                fail(error, () -> load(target, resetScroll));
                return;
            }
            try {
                JSONArray children = new JSONArray(reply.getString("nodes", "[]"));
                List<JSONObject> fields = new ArrayList<>(children.length());
                for (int i = 0; i < children.length(); i++) fields.add(children.getJSONObject(i));
                nodes = fields;
                trail = target;
                loaded = true;
                rows.getAdapter().notifyDataSetChanged();
                if (resetScroll) rows.scrollToPosition(0);
                updateBreadcrumb();
                settle(fields.isEmpty() ? theme.getText(atRoot() ? R.string.library_replay_no_extras : R.string.extras_empty) : "");
            } catch (JSONException failure) {
                fail(failure, () -> load(target, resetScroll));
            }
        });
    }

    private void expand(JSONObject node) {
        if (!available()) return;
        List<Location> target = new ArrayList<>(trail);
        target.add(new Location(node.optString("id"), node.optString("name")));
        load(target, true);
    }

    private void goUp() {
        if (!available() || atRoot()) return;
        load(new ArrayList<>(trail.subList(0, trail.size() - 1)), true);
    }

    private void updateBreadcrumb() {
        StringBuilder trailText = new StringBuilder(theme.getString(R.string.extras_root));
        for (int i = 1; i < trail.size(); i++) trailText.append(" / ").append(trail.get(i).label);
        path.setText(trailText);
        HorizontalScrollView scroll = (HorizontalScrollView) path.getParent();
        scroll.post(() -> scroll.fullScroll(View.FOCUS_RIGHT));
    }

    private void details(@Nullable JSONObject node) {
        boolean fullEdit = editability == Editability.FULL;
        boolean canChangeKeys = fullEdit && atRoot();
        if (!available() || node == null && !canChangeKeys) return;
        boolean adding = node == null;
        boolean editable = adding || editability != Editability.READ_ONLY && node.optBoolean("editable")
                && (fullEdit || !node.optBoolean("isNull"));
        boolean chooseType = adding || fullEdit && node.optBoolean("untyped");
        boolean nullable = fullEdit && !adding && !node.optBoolean("isNull") && node.optBoolean("nullable");
        pane.show(adding ? null : node.optString("name"), adding ? "" : node.optString("type"),
                adding || editable && node.optBoolean("isNull") ? "" : node.optString("value"),
                editable, !adding && canChangeKeys, chooseType, nullable, new IntentParameterPane.Actions() {
                    @Override public void save(String name, @Nullable String type, String value) {
                        if (busy) return;
                        if (adding) add(name, type, value);
                        else if (editable) edit(node, type, value, false);
                        else hideDetails();
                    }

                    @Override public void remove() {
                        if (!busy && !adding && canChangeKeys) FullIntentParameterDialog.this.remove(node);
                    }
                    @Override public void setNull() { if (!busy && nullable) edit(node, null, "", true); }
                    @Override public void cancel() { if (!busy) hideDetails(); }
                });
        if (node != null && node.has("reason")) pane.showError(node.optString("reason"));
        status.setVisibility(View.GONE);
        retryAction = null;
        render();
    }

    private void hideDetails() {
        pane.hide();
        render();
    }

    private void edit(JSONObject node, @Nullable String type, String value, boolean asNull) {
        begin();
        ExtrasClient.Callback complete = (reply, error) -> {
            if (closed) return;
            if (error != null) { failDetail(error); return; }
            acceptEdit(reply, null);
        };
        if (type == null) client.set(node.optString("id"), value, asNull, complete);
        else client.setTyped(node.optString("id"), type, value, asNull, complete);
    }

    private void add(String name, String type, String value) {
        if (name.trim().isEmpty()) {
            pane.showError(theme.getText(R.string.library_parameter_name_required));
            return;
        }
        for (JSONObject node : nodes) {
            if (name.equals(node.optString("name"))) {
                pane.showError(theme.getText(R.string.library_parameter_duplicate));
                return;
            }
        }
        try {
            JSONObject additions = new JSONObject().put(name, new JSONObject().put("type", type).put("text", value));
            changeStructure(additions, new JSONArray(), null);
        } catch (JSONException error) { failDetail(error); }
    }

    private void remove(JSONObject node) {
        String name = node.optString("name");
        changeStructure(new JSONObject(), new JSONArray().put(name), new Removed(name, new Bundle(draft)));
    }

    private void changeStructure(JSONObject additions, JSONArray removals, @Nullable Removed undoPoint) {
        JSONObject changes;
        try {
            changes = new JSONObject().put("updates", new JSONObject()).put("additions", additions).put("removals", removals);
        } catch (JSONException error) { failDetail(error); return; }
        begin();
        Runnable change = () -> client.editTopLevel(changes, (reply, error) -> {
            if (closed) return;
            if (error != null) { failDetail(error); return; }
            acceptEdit(reply, undoPoint);
        });
        if (requiresSandbox) connect(draft, true, change, error -> failDetail(new IllegalStateException(
                "请重新启动来源应用后再增删参数 · " + errorText(error), error)));
        else change.run();
    }

    private void acceptEdit(Bundle reply, @Nullable Removed undoPoint) {
        try {
            ExtrasClient.updateDraft(draft, reply);
            projectionStale = !reply.containsKey("uri") || !reply.containsKey("intentExtras");
            removed = undoPoint;
            pane.hide();
            load(trail, false);
        } catch (JSONException | RuntimeException error) { failDetail(error); }
    }

    private void undoRemoval() {
        if (!available() || removed == null || !atRoot()) return;
        begin();
        connect(removed.before, sandbox, () -> {
            removed = null;
            load(trail, false);
        }, error -> fail(error, this::undoRemoval));
    }

    private void submit() {
        if (!available()) return;
        // A structural reply may contain only the parcel. Open it in the same codec
        // to regenerate the URI and parameter preview before passing it to the caller.
        if (projectionStale) {
            begin();
            connect(draft, sandbox, () -> deliver(onApplied, true), error -> fail(error, this::submit));
        } else deliver(onApplied, true);
    }

    private void deliver(Consumer<Bundle> action, boolean dismiss) {
        try {
            action.accept(new Bundle(draft));
            if (dismiss) dialog.dismiss();
        } catch (RuntimeException error) {
            fail(error, null);
        }
    }

    private boolean atRoot() { return trail.size() == 1; }

    private boolean available() { return loaded && !closed && !busy && pane.view().getVisibility() != View.VISIBLE; }

    private void begin() {
        busy = true;
        retryAction = null;
        status.setText(R.string.extras_loading);
        render();
    }

    private void settle(CharSequence message) {
        busy = false;
        retryAction = null;
        status.setText(message);
        render();
    }

    private void fail(Exception error, @Nullable Runnable retry) {
        busy = false;
        retryAction = retry;
        status.setText(errorText(error));
        render();
    }

    private void failDetail(Exception error) {
        settle("");
        pane.showError(errorText(error));
    }

    private void render() {
        boolean editing = pane.view().getVisibility() == View.VISIBLE;
        list.setVisibility(editing ? View.GONE : View.VISIBLE);
        viewport.setVisibility(editing ? View.VISIBLE : View.GONE);
        toolbar.setVisibility(editability == Editability.FULL && atRoot() && loaded ? View.VISIBLE : View.GONE);
        header.setVisibility(nodes.isEmpty() ? View.GONE : View.VISIBLE);
        breadcrumb.setVisibility(atRoot() ? View.GONE : View.VISIBLE);
        undoBar.setVisibility(!editing && atRoot() && removed != null ? View.VISIBLE : View.GONE);
        if (removed != null) removedLabel.setText(theme.getString(R.string.library_parameter_removed, removed.name));
        status.setVisibility(!editing && !TextUtils.isEmpty(status.getText()) ? View.VISIBLE : View.GONE);
        retry.setVisibility(!editing && retryAction != null ? View.VISIBLE : View.GONE);
        apply.setEnabled(available());
        copyLink.setEnabled(available());
        add.setEnabled(available());
        undo.setEnabled(available());
        up.setEnabled(available());
        pane.setEnabled(!busy);
    }

    private void close() {
        closed = true;
        owner.getLifecycle().removeObserver(lifecycle);
        if (client != null) client.close();
        if (connecting != null) connecting.close();
    }

    private static String errorText(Exception error) {
        return TextUtils.isEmpty(error.getMessage()) ? error.getClass().getSimpleName() : error.getMessage();
    }

    private final class RowsAdapter extends RecyclerView.Adapter<Row> {
        @Override public Row onCreateViewHolder(ViewGroup parent, int type) { return new Row(table.createRow(parent)); }

        @Override public void onBindViewHolder(Row holder, int position) {
            JSONObject node = nodes.get(position);
            boolean expandable = node.optBoolean("expandable");
            table.bindReadOnly(holder.itemView, node.optString("name"), node.optString("type"), node.optString("value"),
                    () -> details(node), expandable ? () -> expand(node) : null);
            TextView value = holder.itemView.findViewById(R.id.library_replay_field_value);
            value.setOnClickListener(view -> details(node));
        }

        @Override public int getItemCount() { return nodes.size(); }
    }

    private static final class Row extends RecyclerView.ViewHolder {
        Row(View view) { super(view); }
    }

    private static final class Location {
        final String id, label;
        Location(String id, String label) { this.id = id; this.label = label; }
    }

    private static final class Removed {
        final String name;
        final Bundle before;
        Removed(String name, Bundle before) { this.name = name; this.before = before; }
    }
}
