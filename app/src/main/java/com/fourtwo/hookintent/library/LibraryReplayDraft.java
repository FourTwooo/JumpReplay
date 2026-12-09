package com.fourtwo.hookintent.library;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import androidx.annotation.Nullable;

import com.fourtwo.hookintent.R;
import com.fourtwo.hookintent.base.DetailPayloadStore;
import com.fourtwo.hookintent.base.IntentPayloadCodec;
import com.fourtwo.hookintent.data.ItemData;
import com.fourtwo.hookintent.replay.ExtrasClient;
import com.fourtwo.hookintent.replay.ExtrasSession;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;

/** One selected sample. Each attempt starts from the loaded or reconstructed payload. */
final class LibraryReplayDraft {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final int URI_GRANTS = Intent.FLAG_GRANT_READ_URI_PERMISSION
            | Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
            | Intent.FLAG_GRANT_PREFIX_URI_PERMISSION;

    final Intent original;
    final List<Field> fields;
    final boolean uriExportable;
    @Nullable final Exception fieldError;
    /** A non-null list identifies a reconstruction that needs confirmation before sending. */
    @Nullable final List<IntentLibrary.Parameter> omittedParameters;
    @Nullable private final Bundle capture;

    private LibraryReplayDraft(Intent original, @Nullable Bundle capture, List<Field> fields,
            @Nullable Exception fieldError, @Nullable List<IntentLibrary.Parameter> omittedParameters) {
        this.original = original;
        this.capture = capture;
        this.fields = Collections.unmodifiableList(new ArrayList<>(fields));
        this.fieldError = fieldError;
        this.omittedParameters = omittedParameters == null ? null
                : Collections.unmodifiableList(new ArrayList<>(omittedParameters));
        uriExportable = capture == null && omittedParameters == null;
    }

    static Runnable load(Context context, @Nullable IntentLibrary.Observation sample, @Nullable Intent declared,
            BiConsumer<LibraryReplayDraft, Exception> ready) {
        Context app = context.getApplicationContext();
        Operation<LibraryReplayDraft> operation = new Operation<>(ready);
        Intent declaredCopy = declared == null ? null : new Intent(declared);
        IntentLibrary.UI_IO.execute(() -> {
            if (operation.cancelled) return;
            try {
                Intent simple = sample == null ? declaredCopy : parseSampleUri(sample.intentUri);
                if (simple != null) {
                    List<Field> fields = fields(localSession(simple).children("root"));
                    operation.post(new LibraryReplayDraft(simple, null, fields, null, null), null);
                    return;
                }
                Bundle capture = sample == null ? null : LibraryCaptureSource.find(app, sample);
                if (capture == null || capture.getString(IntentPayloadCodec.KEY, "").isEmpty()) {
                    LibraryReplayDraft partial = sample == null ? null : reconstruct(sample);
                    operation.post(partial, partial == null
                            ? new IllegalStateException(app.getString(R.string.extras_missing_snapshot)) : null);
                    return;
                }
                Intent original = IntentPayloadCodec.decode(capture);
                MAIN.post(() -> inspectCapture(app, sample, original, capture, operation));
            } catch (Exception | LinkageError failure) {
                operation.post(null, asException(failure));
            }
        });
        return operation;
    }

    @Nullable
    private static LibraryReplayDraft reconstruct(IntentLibrary.Observation sample) throws Exception {
        if (sample.destinationPackage.isEmpty() || sample.activity.isEmpty()) return null;
        Intent target = new Intent().setComponent(ComponentName.createRelative(sample.destinationPackage, sample.activity));
        if (!sample.action.isEmpty()) target.setAction(sample.action);
        // Do not carry over a permission grant or send a URI clipped for display.
        Uri data = sample.data.isEmpty() || sample.data.endsWith("…") ? null : Uri.parse(sample.data);
        target.setDataAndType(data, sample.mimeType.isEmpty() ? null : sample.mimeType);
        target.setFlags(sample.flags & ~URI_GRANTS);
        for (String category : sample.categories) target.addCategory(category);

        Set<String> names = new HashSet<>();
        Set<String> duplicateNames = new HashSet<>();
        for (IntentLibrary.Parameter parameter : sample.parameters) {
            if (!names.add(parameter.name)) duplicateNames.add(parameter.name);
        }
        Bundle extras = new Bundle();
        List<IntentLibrary.Parameter> omitted = new ArrayList<>();
        for (IntentLibrary.Parameter parameter : sample.parameters) {
            boolean clipped = !sample.parametersComplete && (parameter.name.endsWith("…")
                    || parameter.example.endsWith("…"));
            if (parameter.name.isEmpty() || duplicateNames.contains(parameter.name) || clipped) {
                omitted.add(parameter);
                continue;
            }
            try {
                ExtrasSession.putScalarExtra(extras, parameter.name, parameter.type, parameter.example);
            } catch (IllegalArgumentException unsupported) {
                omitted.add(parameter);
            }
        }
        if (!extras.isEmpty()) target.putExtras(extras);
        return new LibraryReplayDraft(target, null, fields(localSession(target).children("root")), null, omitted);
    }

    private static Intent parseSampleUri(@Nullable String uri) {
        if (uri == null || uri.isEmpty()) return null;
        try {
            return Intent.parseUri(uri, Intent.URI_INTENT_SCHEME);
        } catch (java.net.URISyntaxException | RuntimeException invalid) {
            return null;
        }
    }

    private static void inspectCapture(Context app, IntentLibrary.Observation sample, Intent original,
            Bundle capture, Operation<LibraryReplayDraft> operation) {
        if (operation.cancelled) return;
        operation.readFields(app, capture, (nodes, error) -> {
            List<Field> visible;
            if (error == null) {
                visible = fields(nodes);
            } else {
                visible = new ArrayList<>(sample.parameters.size());
                for (IntentLibrary.Parameter parameter : sample.parameters) {
                    visible.add(new Field(parameter.name, parameter.type, parameter.example, false));
                }
            }
            operation.finish(new LibraryReplayDraft(original, capture, visible, error, null), null);
        });
    }

    Runnable build(Context context, Map<String, String> edits, BiConsumer<Intent, Exception> ready) {
        Operation<Intent> operation = new Operation<>(ready);
        Map<String, Field> originalFields = new LinkedHashMap<>();
        for (Field field : fields) originalFields.put(field.name, field);
        List<Change> changes = new ArrayList<>();
        for (Map.Entry<String, String> edit : edits.entrySet()) {
            Field field = originalFields.get(edit.getKey());
            if (field == null || !field.editable || edit.getValue() == null) {
                operation.post(null, new IllegalArgumentException(edit.getKey() + " · "
                        + context.getString(R.string.extras_read_only)));
                return operation;
            }
            if (!Objects.equals(field.value, edit.getValue())) changes.add(new Change(field, edit.getValue()));
        }
        if (changes.isEmpty()) {
            operation.post(new Intent(original), null);
        } else if (capture == null) {
            IntentLibrary.UI_IO.execute(() -> buildLocal(changes, operation));
        } else {
            Context app = context.getApplicationContext();
            MAIN.post(() -> buildCaptured(app, changes, operation));
        }
        return operation;
    }

    Runnable build(Context context, Map<String, String> edits, Map<String, ParameterValue> additions,
            Set<String> removals, BiConsumer<Intent, Exception> ready) {
        if (additions.isEmpty() && removals.isEmpty()) return build(context, edits, ready);
        Operation<Intent> operation = new Operation<>(ready);
        JSONObject changes;
        try {
            changes = structuralChanges(context, edits, additions, removals);
        } catch (Exception failure) {
            operation.post(null, failure);
            return operation;
        }
        if (capture == null) {
            IntentLibrary.UI_IO.execute(() -> {
                if (operation.cancelled) return;
                try {
                    operation.post(decodeSnapshot(localSession(original).editTopLevel(changes)), null);
                } catch (Exception | LinkageError failure) {
                    operation.post(null, asException(failure));
                }
            });
        } else {
            Context app = context.getApplicationContext();
            MAIN.post(() -> editCapturedStructure(app, changes, operation, false));
        }
        return operation;
    }

    private void editCapturedStructure(Context app, JSONObject changes, Operation<Intent> operation,
            boolean sandboxOnly) {
        operation.openCapture(app, capture, sandboxOnly, (opened, failure) -> {
            if (failure != null) {
                if (sandboxOnly) failure = new IllegalStateException(
                        "请重新启动来源应用后再增删参数 · " + failure.getMessage(), failure);
                operation.finish(null, failure);
            } else if (!sandboxOnly && ExtrasClient.needsSandboxForTopLevelEdit(opened)) {
                // A still-running target can retain its pre-update Xposed code.
                operation.close();
                editCapturedStructure(app, changes, operation, true);
            } else {
                operation.client.editTopLevel(changes, (result, error) -> decodeResult(operation, result, error));
            }
        });
    }

    private JSONObject structuralChanges(Context context, Map<String, String> edits,
            Map<String, ParameterValue> additions, Set<String> removals) throws Exception {
        if (fieldError != null) throw fieldError;
        Map<String, Field> originalFields = new LinkedHashMap<>();
        for (Field field : fields) originalFields.put(field.name, field);
        JSONObject updates = new JSONObject();
        for (Map.Entry<String, String> edit : edits.entrySet()) {
            String key = edit.getKey();
            Field field = originalFields.get(key);
            if (field == null || !field.editable || removals.contains(key) || edit.getValue() == null)
                throw new IllegalArgumentException(key + " · " + context.getString(R.string.extras_read_only));
            if (!Objects.equals(field.value, edit.getValue()))
                updates.put(key, encodedValue(field.type, edit.getValue()));
        }
        Set<String> reserved = new HashSet<>(originalFields.keySet());
        if (omittedParameters != null) for (IntentLibrary.Parameter omitted : omittedParameters) reserved.add(omitted.name);
        JSONObject inserted = new JSONObject();
        for (Map.Entry<String, ParameterValue> entry : additions.entrySet()) {
            String key = entry.getKey();
            if (key == null || key.trim().isEmpty()) throw new IllegalArgumentException("参数名不能为空");
            if (reserved.contains(key) && !removals.contains(key))
                throw new IllegalArgumentException(key + " · 参数已存在");
            ParameterValue added = entry.getValue();
            inserted.put(key, encodedValue(added.type, added.text));
        }
        for (String key : removals) {
            if (!originalFields.containsKey(key)) throw new IllegalArgumentException(key + " · 无法删除参数");
        }
        return new JSONObject().put("updates", updates).put("additions", inserted)
                .put("removals", new JSONArray(removals));
    }

    private static JSONObject encodedValue(String type, String text) throws org.json.JSONException {
        return new JSONObject().put("type", type).put("text", text);
    }

    private void buildLocal(List<Change> changes, Operation<Intent> operation) {
        if (operation.cancelled) return;
        try {
            ExtrasSession session = localSession(original);
            Map<String, JSONObject> nodes = index(session.children("root"));
            String snapshot = null;
            for (Change change : changes) {
                String id = change.nodeId(nodes);
                try {
                    snapshot = session.set(id, change.value, false);
                } catch (Exception error) {
                    throw change.failure(error);
                }
            }
            operation.post(decodeSnapshot(snapshot), null);
        } catch (Exception | LinkageError failure) {
            operation.post(null, asException(failure));
        }
    }

    private void buildCaptured(Context app, List<Change> changes, Operation<Intent> operation) {
        if (operation.cancelled) return;
        operation.readFields(app, capture, (nodes, error) -> {
            if (error != null) {
                operation.finish(null, error);
                return;
            }
            editCaptured(operation, changes, index(nodes), 0);
        });
    }

    private static void editCaptured(Operation<Intent> operation, List<Change> changes,
            Map<String, JSONObject> nodes, int index) {
        if (operation.cancelled) return;
        Change change = changes.get(index);
        String id;
        try {
            id = change.nodeId(nodes);
        } catch (Exception error) {
            operation.finish(null, error);
            return;
        }
        operation.client.set(id, change.value, false, (result, error) -> {
            if (operation.cancelled) return;
            if (error != null) {
                operation.finish(null, change.failure(error));
            } else if (index + 1 < changes.size()) {
                editCaptured(operation, changes, nodes, index + 1);
            } else decodeResult(operation, result, null);
        });
    }

    private static void decodeResult(Operation<Intent> operation, Bundle result, Exception error) {
        if (operation.cancelled) return;
        if (error != null) {
            operation.finish(null, error);
            return;
        }
        IntentLibrary.UI_IO.execute(() -> {
            if (operation.cancelled) return;
            try {
                operation.post(decodeSnapshot(result.getString("parcel")), null);
            } catch (Exception | LinkageError failure) {
                operation.post(null, asException(failure));
            }
        });
    }

    private static ExtrasSession localSession(Intent intent) {
        // A declaration or Intent.parseUri produces only built-in values.
        return new ExtrasSession(IntentPayloadCodec.encode(intent), null);
    }

    private static Intent decodeSnapshot(@Nullable String parcel) {
        Bundle payload = new Bundle();
        payload.putString(IntentPayloadCodec.KEY, parcel);
        return IntentPayloadCodec.decode(payload);
    }

    private static List<Field> fields(JSONArray nodes) {
        List<Field> values = new ArrayList<>();
        for (JSONObject node : index(nodes).values()) {
            values.add(new Field(node.optString("name"), node.optString("type"), node.optString("value"),
                    canEdit(node)));
        }
        return values;
    }

    String saveInterceptorDraft(Context context, Intent target) {
        Bundle record = capture == null ? new Bundle() : new Bundle(capture);
        record.putString(IntentPayloadCodec.KEY, IntentPayloadCodec.encode(target));
        record.remove("intentExtras");
        ComponentName component = target.getComponent();
        if (component != null) {
            record.putString("componentPackageName", component.getPackageName());
            record.putString("component", component.getClassName());
        }
        record.putString("package", target.getPackage());
        // Opaque extras stay in the saved parcel and are edited through the existing codec.
        Intent preview = capture == null ? target : target.cloneFilter().setFlags(target.getFlags());
        String uri = preview.toUri(Intent.URI_INTENT_SCHEME);
        record.putString("uri", uri);
        ItemData item = new ItemData(null, "", record.getString("component"), "", "", "", record,
                "Intent", "", uri);
        return DetailPayloadStore.save(context, item);
    }

    private static Map<String, JSONObject> index(JSONArray nodes) {
        Map<String, JSONObject> result = new LinkedHashMap<>();
        for (int i = 0; i < nodes.length(); i++) {
            JSONObject node = nodes.optJSONObject(i);
            if (node != null && node.has("name")) result.put(node.optString("name"), node);
        }
        return result;
    }

    private static boolean canEdit(JSONObject node) {
        return node.optBoolean("editable") && !node.optBoolean("isNull") && !node.optString("id").isEmpty();
    }

    private static Exception asException(Throwable failure) {
        return failure instanceof Exception ? (Exception) failure
                : new IllegalStateException(failure.getClass().getSimpleName(), failure);
    }

    static final class Field {
        final String name, type, value;
        final boolean editable;

        private Field(String name, String type, String value, boolean editable) {
            this.name = name;
            this.type = type;
            this.value = value;
            this.editable = editable;
        }
    }

    private static final class Change {
        final Field field;
        final String value;

        Change(Field field, String value) {
            this.field = field;
            this.value = value;
        }

        String nodeId(Map<String, JSONObject> nodes) {
            JSONObject node = nodes.get(field.name);
            if (node == null || !canEdit(node) || !field.type.equals(node.optString("type"))) {
                throw new IllegalArgumentException(field.name + " · " + field.type);
            }
            return node.optString("id");
        }

        IllegalArgumentException failure(Exception error) {
            String detail = error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
            return new IllegalArgumentException(field.name + " · " + detail, error);
        }
    }

    /** Owns a short-lived editor and posts exactly one result unless the caller cancels. */
    private static final class Operation<T> implements Runnable {
        private final BiConsumer<T, Exception> callback;
        private volatile boolean cancelled;
        private boolean finished;
        private ExtrasClient client;

        Operation(BiConsumer<T, Exception> callback) {
            this.callback = callback;
        }

        void openCapture(Context context, Bundle capture, boolean sandboxOnly,
                BiConsumer<Bundle, Exception> complete) {
            if (cancelled) return;
            try {
                client = new ExtrasClient(context, capture);
                ExtrasClient.Callback callback = (opened, error) -> {
                    if (!cancelled) complete.accept(opened, error);
                };
                if (sandboxOnly) client.openInSandbox(callback);
                else client.open(callback);
            } catch (RuntimeException | LinkageError error) {
                complete.accept(null, asException(error));
            }
        }

        void readFields(Context context, Bundle capture, BiConsumer<JSONArray, Exception> complete) {
            openCapture(context, capture, false, (opened, openError) -> {
                if (openError != null) {
                    complete.accept(null, openError);
                    return;
                }
                client.children("root", (result, error) -> {
                    if (cancelled) return;
                    if (error != null) {
                        complete.accept(null, error);
                        return;
                    }
                    JSONArray nodes;
                    try {
                        nodes = new JSONArray(result.getString("nodes", "[]"));
                    } catch (Exception unreadable) {
                        complete.accept(null, unreadable);
                        return;
                    }
                    complete.accept(nodes, null);
                });
            });
        }

        void post(@Nullable T result, @Nullable Exception error) {
            MAIN.post(() -> finish(result, error));
        }

        void finish(@Nullable T result, @Nullable Exception error) {
            if (finished) return;
            finished = true;
            close();
            if (!cancelled) callback.accept(result, error);
        }

        @Override public void run() {
            cancelled = true;
            MAIN.post(this::close);
        }

        private void close() {
            if (client == null) return;
            client.close();
            client = null;
        }
    }
}
