package com.fourtwo.hookintent.library;

import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteDoneException;
import android.database.sqlite.SQLiteOpenHelper;
import android.database.sqlite.SQLiteStatement;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;

import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;

import com.fourtwo.hookintent.base.JsonHandler;
import com.fourtwo.hookintent.base.IntentCapturePayload;
import com.fourtwo.hookintent.data.CaptureRepository;
import com.fourtwo.hookintent.data.Constants;
import com.fourtwo.hookintent.data.ItemData;
import com.fourtwo.hookintent.utils.AppInfoHelper;
import com.fourtwo.hookintent.utils.SharedPreferencesUtils;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** An opt-in index of Intent observations and their replay payloads. */
public final class IntentLibrary {
    public static final String PREFERENCE = "intent_library_enabled";
    static final ExecutorService UI_IO = Executors.newSingleThreadExecutor();
    static final int PAGE_SIZE = 60;
    private static final String TAG = "IntentLibrary";
    private static final int MAX_EXTRAS = 64;
    private static final int MAX_SAMPLE_TEXT = 1024;
    private static final int MAX_PARAMETER_EXAMPLES = 4;
    private static final int MAX_URI = 16_384;
    private static final int MAX_EVIDENCE = 65_536;
    private static final int REQUESTED_PACKAGE_IN_SHAPE = 8;
    private static final String SAMPLE_REVISION = "id=? AND hits=? AND seen_at=?";
    private static IntentLibrary instance;

    public static synchronized IntentLibrary get(Context context) {
        if (instance == null) instance = new IntentLibrary(context.getApplicationContext());
        return instance;
    }

    private final Context context;
    private final Store store;
    private final MutableLiveData<Boolean> changes = new MutableLiveData<>();

    private IntentLibrary(Context context) {
        this.context = context;
        store = new Store(context);
    }

    public boolean enabled() { return SharedPreferencesUtils.getBoolean(context, PREFERENCE); }

    public void setEnabled(boolean enabled) {
        SharedPreferencesUtils.putBoolean(context, PREFERENCE, enabled);
        context.getContentResolver().notifyChange(Constants.IN_APP_NAVIGATION_URI, null);
    }

    LiveData<Boolean> changes() { return changes; }

    /** Called after publishing a batch of newly committed captures. */
    public void ingest(List<ItemData> records, List<Bundle> fragmentEvidence, int sendingUid) {
        if (!enabled() || (records.isEmpty() && fragmentEvidence.isEmpty())) return;
        try {
            SQLiteDatabase db = store.getWritableDatabase();
            db.beginTransaction();
            boolean changed = false;
            try {
                Map<String, Version> versions = new HashMap<>();
                for (ItemData item : records) {
                    if (!"Intent".equals(item.getCategory())) continue;
                    try { changed |= observe(db, item.getAppBundle(), item.getCaptureId(), versions); }
                    catch (Exception error) { Log.w(TAG, "Cannot index an Intent capture", error); }
                }
                for (Bundle record : fragmentEvidence) {
                    try { changed |= observeFragment(db, record, sendingUid); }
                    catch (Exception error) { Log.w(TAG, "Cannot index a Fragment delivery", error); }
                }
                db.setTransactionSuccessful();
            } finally { db.endTransaction(); }
            if (changed) changes.postValue(true);
        } catch (RuntimeException error) {
            // A cache failure must never change the outcome of persisting a capture.
            Log.w(TAG, "Cannot update the Intent index", error);
        }
    }

    private boolean observeFragment(SQLiteDatabase db, Bundle record, int sendingUid) throws Exception {
        ObservedFragmentIntent.Evidence evidence = ObservedFragmentIntent.fromRecord(context, record, sendingUid);
        if (evidence == null) return false;
        String payload = evidence.encode();
        if (payload.length() > MAX_EVIDENCE) return false;
        ContentValues values = new ContentValues();
        values.put("package_name", evidence.destinationPackage);
        values.put("activity", evidence.activity);
        values.put("fragment", evidence.fragment);
        values.put("version", evidence.versionCode);
        values.put("updated", evidence.lastUpdateTime);
        values.put("payload", payload);
        values.put("seen_at", System.currentTimeMillis());
        db.insertWithOnConflict("fragment_evidence", null, values, SQLiteDatabase.CONFLICT_REPLACE);
        return true;
    }

    public List<ObservedFragmentIntent.Evidence> fragmentEvidence(String destinationPackage,
            String activity, String fragment, long versionCode, long lastUpdateTime) throws Exception {
        if (!new File(store.getDatabaseName()).isFile()) return Collections.emptyList();
        List<ObservedFragmentIntent.Evidence> values = new ArrayList<>();
        try (Cursor rows = store.getReadableDatabase().query("fragment_evidence", new String[]{"payload"},
                "package_name=? AND activity=? AND fragment=? AND version=? AND updated=?",
                new String[]{destinationPackage, activity, fragment, String.valueOf(versionCode),
                        String.valueOf(lastUpdateTime)}, null, null, "seen_at DESC, id DESC", "16")) {
            while (rows.moveToNext()) values.add(ObservedFragmentIntent.Evidence.decode(rows.getString(0)));
        }
        return values;
    }

    List<Observation> page(String search, int limit, int offset) {
        String pattern = "%" + search.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        return query(search.isEmpty() ? null : "summary LIKE ? ESCAPE '\\'",
                search.isEmpty() ? null : new String[]{pattern}, limit + " OFFSET " + offset);
    }

    public List<Observation> observations(String destinationPackage, long destinationVersionCode) {
        return query("package_name=? AND target_version=?",
                new String[]{destinationPackage, String.valueOf(destinationVersionCode)}, "100");
    }

    Map<String, Long> cachedCountsByApp() {
        if (!new File(store.getDatabaseName()).isFile()) return Collections.emptyMap();
        Map<String, Long> counts = new HashMap<>();
        SQLiteDatabase db = store.getReadableDatabase();
        try (Cursor rows = db.rawQuery("SELECT package_name, COUNT(*) FROM observations "
                + "WHERE package_name<>'' GROUP BY package_name", null)) {
            while (rows.moveToNext()) counts.put(rows.getString(0), rows.getLong(1));
        }
        try (Cursor rows = db.query("observations", new String[]{"payload"}, "package_name=''",
                null, null, null, null)) {
            // Unresolved observations appear under their source app in the activity list.
            while (rows.moveToNext()) {
                try {
                    String source = new JSONObject(rows.getString(0)).optString("source");
                    if (!source.isEmpty()) counts.merge(source, 1L, Long::sum);
                } catch (JSONException error) { Log.w(TAG, "Cannot identify the source of a cached Intent", error); }
            }
        }
        return counts;
    }

    List<Observation> observationsForApp(String packageName) {
        if (packageName.isEmpty() || !new File(store.getDatabaseName()).isFile()) return Collections.emptyList();
        return observationsForApp(store.getReadableDatabase(), packageName);
    }

    String requestedPackage(Observation sample) {
        if (!new File(store.getDatabaseName()).isFile()) return null;
        try (Cursor row = store.getReadableDatabase().query("observations", new String[]{"shape"}, SAMPLE_REVISION,
                sample.revisionArgs(), null, null, null)) {
            return row.moveToFirst()
                    ? new JSONArray(row.getString(0)).optString(REQUESTED_PACKAGE_IN_SHAPE, null) : null;
        } catch (JSONException unreadable) {
            return null;
        }
    }

    private static List<Observation> observationsForApp(SQLiteDatabase db, String packageName) {
        List<Observation> observations = query(db, "package_name=? OR package_name=''", new String[]{packageName}, null);
        observations.removeIf(observation -> !belongsToApp(observation, packageName));
        return observations;
    }

    private static boolean belongsToApp(Observation observation, String packageName) {
        return packageName.equals(observation.destinationPackage.isEmpty()
                ? observation.sourcePackage : observation.destinationPackage);
    }

    private List<Observation> query(String selection, String[] args, String limit) {
        return query(store.getReadableDatabase(), selection, args, limit);
    }

    private static List<Observation> query(SQLiteDatabase db, String selection, String[] args, String limit) {
        try (Cursor rows = db.query("observations",
                new String[]{"id", "payload", "hits", "seen_at"}, selection, args, null, null,
                "seen_at DESC, id DESC", limit)) {
            return readObservations(rows);
        }
    }

    private static List<Observation> readObservations(Cursor rows) {
        List<Observation> values = new ArrayList<>();
        while (rows.moveToNext()) {
            try {
                values.add(new Observation(rows.getLong(0), new JSONObject(rows.getString(1)),
                        rows.getInt(2), rows.getLong(3)));
            } catch (JSONException | RuntimeException error) {
                Log.w(TAG, "Cannot read cached Intent metadata", error);
            }
        }
        return values;
    }

    Bundle readSnapshot(Observation sample) {
        if (!new File(store.getDatabaseName()).isFile()) return null;
        // A scalar statement reads large parcels without putting them in a CursorWindow.
        try (SQLiteStatement row = store.getReadableDatabase().compileStatement(
                "SELECT replay_snapshot FROM observations WHERE " + SAMPLE_REVISION)) {
            row.bindAllArgsAsStrings(sample.revisionArgs());
            String encoded = row.simpleQueryForString();
            return encoded == null || encoded.isEmpty() ? null : JsonHandler.toBundle(new JSONObject(encoded));
        } catch (SQLiteDoneException missing) {
            return null;
        } catch (JSONException | RuntimeException error) {
            Log.w(TAG, "Cannot read cached Intent snapshot", error);
            return null;
        }
    }

    void saveRecoveredSnapshot(Observation sample, Bundle capture) {
        try {
            ContentValues values = new ContentValues();
            values.put("replay_snapshot", LibraryCaptureSource.encodeSnapshot(capture));
            String missing = capture == null ? "replay_snapshot IS NULL"
                    : "(replay_snapshot IS NULL OR replay_snapshot='')";
            store.getWritableDatabase().update("observations", values,
                    SAMPLE_REVISION + " AND " + missing, sample.revisionArgs());
        } catch (JSONException | RuntimeException error) {
            Log.w(TAG, "Cannot recover cached Intent snapshot", error);
        }
    }

    /** Recover v1 samples on the archive worker before its queued history deletions. */
    public void restoreLegacySnapshots(CaptureRepository archive) {
        if (!new File(store.getDatabaseName()).isFile()) return;
        try {
            SQLiteDatabase db = store.getReadableDatabase();
            long after = 0;
            while (true) {
                List<Observation> page;
                long last;
                try (Cursor rows = db.query("observations", new String[]{"id", "payload", "hits", "seen_at"},
                        "replay_snapshot IS NULL AND id>?", new String[]{Long.toString(after)},
                        null, null, "id ASC", Integer.toString(PAGE_SIZE))) {
                    if (!rows.moveToLast()) return;
                    last = rows.getLong(0);
                    rows.moveToPosition(-1);
                    page = readObservations(rows);
                }
                for (Observation sample : page) {
                    // A verified complete URI already belongs to the sample and needs no archive.
                    Bundle capture = sample.intentUri == null
                            ? LibraryCaptureSource.findArchived(this, archive, sample) : null;
                    saveRecoveredSnapshot(sample, capture);
                }
                after = last;
            }
        } catch (RuntimeException error) {
            Log.w(TAG, "Cannot recover legacy Intent snapshots", error);
        }
    }

    void delete(Observation entry) {
        store.getWritableDatabase().delete("observations", "id=?", new String[]{String.valueOf(entry.id)});
        changes.postValue(true);
    }

    void deleteApps(Collection<String> selectedPackages) {
        Set<String> packages = new HashSet<>(selectedPackages);
        packages.remove(null);
        packages.remove("");
        if (packages.isEmpty()) return;
        deleteFromCache(db -> {
            for (String packageName : packages) {
                String[] args = {packageName};
                db.delete("observations", "package_name=?", args);
                db.delete("fragment_evidence", "package_name=?", args);
            }
            List<Long> unassigned = new ArrayList<>();
            try (Cursor rows = db.query("observations", new String[]{"id", "payload"}, "package_name=''",
                    null, null, null, null)) {
                while (rows.moveToNext()) {
                    try {
                        if (packages.contains(new JSONObject(rows.getString(1)).optString("source"))) {
                            unassigned.add(rows.getLong(0));
                        }
                    } catch (JSONException error) { Log.w(TAG, "Cannot identify the source of a cached Intent", error); }
                }
            }
            deleteObservationIds(db, unassigned);
        });
    }

    void deleteActivities(String packageName, Collection<PackageActivityCatalog.Activity> selected) {
        if (packageName.isEmpty() || selected.isEmpty()) return;
        List<PackageActivityCatalog.Activity> groups = new ArrayList<>();
        Set<String> keys = new HashSet<>();
        for (PackageActivityCatalog.Activity activity : selected) {
            if (activity.declaration != null ? packageName.equals(activity.declaration.packageName)
                    : activity.observations.stream().anyMatch(sample -> belongsToApp(sample, packageName))) {
                groups.add(activity);
                keys.add(activity.selectionKey);
            }
        }
        if (groups.isEmpty()) return;
        List<PackageActivityCatalog.Entry> declarations = activityDeclarations(packageName);
        deleteFromCache(db -> {
            for (PackageActivityCatalog.Activity activity : groups) {
                // An alias owns its own address; evidence of its target belongs to the actual Activity.
                if (!activity.name.isEmpty()) db.delete("fragment_evidence", "package_name=? AND activity=?",
                        new String[]{packageName, activity.name});
            }
            // Regroup under the write transaction so newly captured shapes in a selected row are included.
            // Preserve the original selection if a package update changed or removed one of its aliases.
            if (declarations != null) {
                groups.addAll(PackageActivityCatalog.merge(declarations, observationsForApp(db, packageName)));
            }
            Set<Long> ids = new HashSet<>();
            for (PackageActivityCatalog.Activity activity : groups) {
                if (!keys.contains(activity.selectionKey)) continue;
                for (Observation sample : activity.observations) {
                    if (belongsToApp(sample, packageName)) ids.add(sample.id);
                }
            }
            deleteObservationIds(db, ids);
        });
    }

    private List<PackageActivityCatalog.Entry> activityDeclarations(String packageName) {
        try {
            return PackageActivityCatalog.activities(context, packageName);
        } catch (PackageManager.NameNotFoundException missing) {
            return null;
        }
    }

    private static void deleteObservationIds(SQLiteDatabase db, Collection<Long> ids) {
        if (ids.isEmpty()) return;
        try (SQLiteStatement delete = db.compileStatement("DELETE FROM observations WHERE id=?")) {
            for (long id : ids) {
                delete.bindLong(1, id);
                delete.executeUpdateDelete();
            }
        }
    }

    private void deleteFromCache(Consumer<SQLiteDatabase> operation) {
        if (!new File(store.getDatabaseName()).isFile()) return;
        SQLiteDatabase db = store.getWritableDatabase();
        db.beginTransaction();
        try {
            operation.accept(db);
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
        changes.postValue(true);
    }

    void clear() {
        deleteFromCache(db -> {
            db.delete("observations", null, null);
            db.delete("fragment_evidence", null, null);
        });
    }

    private boolean observe(SQLiteDatabase db, Bundle record, long captureId, Map<String, Version> versions) throws Exception {
        if (record == null || IntentCapturePayload.isPendingObservation(record)) return false;
        String source = value(record.getString("packageName"));
        String componentPackage = value(record.getString("componentPackageName"));
        String componentClass = value(record.getString("component"));
        String requestedPackage = value(record.getString("package"));
        String function = value(record.getString("FunctionCall"));
        boolean delivered = Arrays.asList("Activity.performCreate", "ActivityThread.deliverNewIntents",
                "Activity.onNewIntent").contains(function) && !source.isEmpty() && !value(record.getString("from")).isEmpty();
        String destination = delivered ? source : componentPackage;
        String activity = delivered ? record.getString("from") : componentClass;
        String action = value(record.getString("action"));
        String data = clipped(value(record.getString("dataString")), MAX_URI);
        String type = value(record.getString("type"));
        String raw = value(record.getString("uri"));
        if (!delivered && destination.isEmpty() && raw.length() <= MAX_URI) {
            // PackageManager can resolve a route at indexing time. This is still a request sample.
            ResolveInfo resolved = resolve(raw);
            if (resolved != null && resolved.activityInfo != null) {
                destination = value(resolved.activityInfo.packageName);
                activity = value(resolved.activityInfo.name);
            }
        }
        if (destination.isEmpty()) destination = requestedPackage;
        if (destination.isEmpty() && action.isEmpty() && data.isEmpty()) return false;
        if (context.getPackageName().equals(destination)) return false;

        long sourceUpdate = longValue(record, "source_last_update", 0);
        Version sourceVersion = version(versions, source, sourceUpdate);
        Version destinationVersion = source.equals(destination) ? sourceVersion : version(versions, destination, 0);
        if (delivered && record.containsKey("library_destination_version_code")
                && longValue(record, "library_destination_last_update", 0) == sourceUpdate) {
            destinationVersion = new Version(longValue(record, "library_destination_version_code", -1),
                    value(record.getString("library_destination_version_name")), sourceUpdate);
            sourceVersion = destinationVersion;
        }

        List<Parameter> extras = parameters(record);
        List<String> categories = record.getStringArrayList("categories");
        TreeSet<String> categorySet = new TreeSet<>();
        if (categories != null) categorySet.addAll(categories);
        int flags = record.getInt("flags");
        String safeUri = safeUri(record, raw, extras, action, data, type, flags, categorySet);
        JSONArray fields = new JSONArray(), shapes = new JSONArray();
        for (Parameter extra : extras) {
            fields.put(new JSONArray().put(extra.name).put(extra.type).put(extra.example));
            shapes.put(new JSONArray().put(extra.name).put(extra.type));
        }
        JSONArray qualifiers = new JSONArray(categorySet);
        JSONObject payload = new JSONObject().put("package", destination).put("activity", activity)
                .put("componentPackage", componentPackage).put("componentClass", componentClass)
                .put("targetCode", destinationVersion.code).put("targetName", destinationVersion.name)
                .put("targetUpdated", destinationVersion.updated)
                .put("source", source).put("sourceCode", sourceVersion.code).put("sourceName", sourceVersion.name)
                .put("sourceUpdated", sourceVersion.updated)
                .put("action", action).put("data", data).put("type", type).put("flags", flags)
                .put("delivered", delivered).put("categories", qualifiers).put("extras", fields)
                .put("extrasComplete", complete(record, extras)).put("uri", safeUri);
        if (captureId > 0) payload.put("captureId", captureId);
        JSONArray shape = new JSONArray().put(destination).put(activity).put(destinationVersion.code)
                .put(destinationVersion.updated).put(source).put(sourceVersion.code).put(sourceVersion.updated)
                .put(delivered).put(requestedPackage).put(action).put(uriShape(data)).put(type).put(flags)
                .put(qualifiers).put(shapes);
        String addressedClass = componentClass.startsWith(".") ? componentPackage + componentClass : componentClass;
        if (delivered && destination.equals(componentPackage) && !addressedClass.isEmpty()
                && !activity.equals(addressedClass)) shape.put(addressedClass);

        long timestamp = System.currentTimeMillis();
        String shapeKey = shape.toString();
        int previousHits = 0;
        try (Cursor row = db.query("observations", new String[]{"hits", "payload"}, "shape=?", new String[]{shapeKey},
                null, null, null)) {
            if (row.moveToFirst()) {
                previousHits = row.getInt(0);
                retainExamples(fields, row.getString(1));
            }
        }
        ContentValues values = new ContentValues();
        values.put("package_name", destination);
        values.put("target_version", destinationVersion.code);
        String appLabel = destination.isEmpty() ? "" : AppInfoHelper.getAppInfo(context, destination).getAppName();
        values.put("summary", appLabel + " " + destination + " " + activity + " " + source + " " + action + " " + data + " " + fields);
        values.put("payload", payload.toString());
        values.put("replay_snapshot", LibraryCaptureSource.encodeSnapshot(record));
        values.put("seen_at", timestamp);
        values.put("hits", previousHits == Integer.MAX_VALUE ? previousHits : previousHits + 1);
        if (previousHits == 0) {
            values.put("shape", shapeKey);
            db.insertOrThrow("observations", null, values);
        } else db.update("observations", values, "shape=?", new String[]{shapeKey});
        return true;
    }

    private static void retainExamples(JSONArray fields, String previous) throws JSONException {
        JSONArray old;
        try { old = new JSONObject(previous).optJSONArray("extras"); }
        catch (JSONException unreadable) { return; }
        if (old == null || old.length() != fields.length()) return;
        for (int i = 0; i < fields.length(); i++) {
            JSONArray field = fields.getJSONArray(i);
            JSONArray previousField = old.optJSONArray(i);
            if (previousField == null || !field.getString(0).equals(previousField.optString(0))
                    || !field.getString(1).equals(previousField.optString(1))) continue;
            LinkedHashSet<String> samples = new LinkedHashSet<>();
            samples.add(field.getString(2));
            samples.add(previousField.optString(2));
            JSONArray older = previousField.optJSONArray(3);
            for (int j = 0; older != null && j < older.length() && samples.size() < MAX_PARAMETER_EXAMPLES; j++) {
                samples.add(older.optString(j));
            }
            if (samples.size() > 1) field.put(3, new JSONArray(samples));
        }
    }

    private ResolveInfo resolve(String raw) {
        if (raw.isEmpty()) return null;
        try {
            Intent intent = Intent.parseUri(raw, Intent.URI_INTENT_SCHEME);
            List<ResolveInfo> matches = context.getPackageManager().queryIntentActivities(intent,
                    PackageManager.MATCH_DEFAULT_ONLY);
            return matches.size() == 1 ? matches.get(0) : null;
        } catch (Exception error) { return null; }
    }

    private Version version(Map<String, Version> versions, String pkg, long expectedUpdate) {
        if (pkg.isEmpty()) return Version.UNKNOWN;
        Version current = versions.computeIfAbsent(pkg, key -> {
            try {
                PackageInfo info = context.getPackageManager().getPackageInfo(key, 0);
                long code = Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
                return new Version(code, value(info.versionName), info.lastUpdateTime);
            } catch (PackageManager.NameNotFoundException error) { return Version.UNKNOWN; }
        });
        return expectedUpdate == 0 || expectedUpdate == current.updated ? current : new Version(-1, "", expectedUpdate);
    }

    static JSONArray uriShape(String data) {
        Uri uri = Uri.parse(data);
        TreeSet<String> queryKeys = new TreeSet<>();
        if (uri.isHierarchical()) queryKeys.addAll(uri.getQueryParameterNames());
        return new JSONArray().put(uri.getScheme()).put(uri.getEncodedAuthority()).put(uri.isHierarchical()
                ? uri.getEncodedPath() : uri.getEncodedSchemeSpecificPart()).put(new JSONArray(queryKeys));
    }

    private static List<Parameter> parameters(Bundle record) {
        Object raw = record.get("intentExtras");
        if (!(raw instanceof List)) return Collections.emptyList();
        List<Parameter> values = new ArrayList<>();
        for (Object entry : (List<?>) raw) {
            if (values.size() >= MAX_EXTRAS) break;
            Map<String, Object> detail = JsonHandler.getFilterKeyJson(entry);
            if (detail == null || !(detail.get("key") instanceof String) || !(detail.get("class") instanceof String)) continue;
            String name = (String) detail.get("key");
            String type = (String) detail.get("class");
            String example = example(detail.get("value"));
            values.add(new Parameter(clipped(name, 256), clipped(type, 256), clipped(example, MAX_SAMPLE_TEXT),
                    !"unavailable".equals(type) && name.length() <= 256 && type.length() <= 256
                            && example.length() <= MAX_SAMPLE_TEXT));
        }
        values.sort(Comparator.comparing(extra -> extra.name));
        return values;
    }

    private static String example(Object value) {
        if (value == null) return "null";
        if (value instanceof List) return new JSONArray((List<?>) value).toString();
        if (value instanceof Map) return new JSONObject((Map<?, ?>) value).toString();
        return value.toString();
    }

    private static boolean complete(Bundle record, List<Parameter> parameters) {
        Object raw = record.get("intentExtras");
        return record.getString("intentExtras_error") == null && parameters.stream().allMatch(value -> value.complete)
                && (raw == null || (raw instanceof List && ((List<?>) raw).size() == parameters.size()));
    }

    static boolean matchesArchivedParameters(Observation sample, Bundle record) {
        List<Parameter> captured = parameters(record);
        if (!sample.parametersComplete || !complete(record, captured)
                || captured.size() != sample.parameters.size()) return false;
        for (int i = 0; i < captured.size(); i++) {
            Parameter current = captured.get(i);
            Parameter indexed = sample.parameters.get(i);
            if (!current.name.equals(indexed.name) || !current.type.equals(indexed.type)
                    || !current.example.equals(indexed.example)) return false;
        }
        return true;
    }

    private static String safeUri(Bundle record, String raw, List<Parameter> parameters, String action,
            String data, String type, int flags, TreeSet<String> categories) {
        if (raw.isEmpty() || raw.length() > MAX_URI || record.getBoolean(IntentCapturePayload.URI_LOSSY)
                || !complete(record, parameters)) return null;
        try {
            Intent parsed = Intent.parseUri(raw, Intent.URI_INTENT_SCHEME);
            if (!action.equals(value(parsed.getAction())) || !data.equals(value(parsed.getDataString()))
                    || !type.equals(value(parsed.getType())) || flags != parsed.getFlags()
                    || !categories.equals(parsed.getCategories() == null ? Collections.emptySet() : parsed.getCategories())
                    || !value(record.getString("package")).equals(value(parsed.getPackage()))
                    || !value(record.getString("componentPackageName")).equals(parsed.getComponent() == null
                            ? "" : parsed.getComponent().getPackageName())
                    || !value(record.getString("component")).equals(parsed.getComponent() == null
                            ? "" : parsed.getComponent().getClassName())) return null;
            Bundle extras = parsed.getExtras();
            if (parameters.size() != (extras == null ? 0 : extras.size())) return null;
            for (Parameter parameter : parameters) {
                Object value = extras.get(parameter.name);
                if (value == null || !parameter.type.equals(value.getClass().getName())
                        || !parameter.example.equals(example(value))) return null;
            }
            if (record.get("clipData") != null || parsed.getSelector() != null) return null;
            return raw;
        } catch (Exception error) { return null; }
    }

    private static long longValue(Bundle record, String key, long fallback) {
        Object value = record.get(key);
        return value instanceof Number ? ((Number) value).longValue() : fallback;
    }

    private static String value(String value) { return value == null || "null".equals(value) ? "" : value; }

    private static String clipped(String value, int limit) {
        return value.length() <= limit ? value : value.substring(0, limit - 1) + "…";
    }

    private static final class Version {
        static final Version UNKNOWN = new Version(-1, "", 0);
        final long code, updated;
        final String name;
        Version(long code, String name, long updated) {
            this.code = code;
            this.name = name;
            this.updated = updated;
        }
    }

    public static final class Parameter {
        public final String name, type, example;
        public final List<String> examples;
        private final boolean complete;
        Parameter(String name, String type, String example, boolean complete) {
            this(name, type, example, complete, Collections.singletonList(example));
        }
        Parameter(String name, String type, String example, boolean complete, List<String> examples) {
            this.name = name;
            this.type = type;
            this.example = example;
            this.complete = complete;
            this.examples = Collections.unmodifiableList(examples);
        }
    }

    public static final class Observation {
        public final long id, destinationVersionCode, destinationLastUpdate, sourceVersionCode, sourceLastUpdate, seenAt;
        final long captureId;
        public final String destinationPackage, activity, destinationVersionName, sourcePackage, sourceVersionName;
        public final String action, data, mimeType, intentUri;
        final String componentPackage, componentClass;
        public final int flags, count;
        public final boolean delivered, parametersComplete;
        public final List<Parameter> parameters;
        public final List<String> categories;

        String[] revisionArgs() {
            return new String[]{Long.toString(id), Integer.toString(count), Long.toString(seenAt)};
        }

        Observation(long id, JSONObject data, int count, long seenAt) {
            this.id = id;
            captureId = data.optLong("captureId");
            this.count = count;
            this.seenAt = seenAt;
            destinationPackage = data.optString("package");
            activity = data.optString("activity");
            componentPackage = data.optString("componentPackage");
            componentClass = data.optString("componentClass");
            destinationVersionCode = data.optLong("targetCode", -1);
            destinationVersionName = data.optString("targetName");
            destinationLastUpdate = data.optLong("targetUpdated");
            sourcePackage = data.optString("source");
            sourceVersionCode = data.optLong("sourceCode", -1);
            sourceVersionName = data.optString("sourceName");
            sourceLastUpdate = data.optLong("sourceUpdated");
            action = data.optString("action");
            this.data = data.optString("data");
            mimeType = data.optString("type");
            intentUri = data.isNull("uri") ? null : data.optString("uri");
            flags = data.optInt("flags");
            delivered = data.optBoolean("delivered");
            parametersComplete = data.optBoolean("extrasComplete");
            List<Parameter> fields = new ArrayList<>();
            JSONArray extras = Objects.requireNonNull(data.optJSONArray("extras"));
            for (int i = 0; i < extras.length(); i++) {
                JSONArray extra = extras.optJSONArray(i);
                if (extra == null) continue;
                String example = extra.optString(2);
                List<String> samples = new ArrayList<>();
                samples.add(example);
                JSONArray retained = extra.optJSONArray(3);
                for (int j = 0; retained != null && j < retained.length(); j++) {
                    String sample = retained.optString(j);
                    if (!samples.contains(sample)) samples.add(sample);
                }
                fields.add(new Parameter(extra.optString(0), extra.optString(1), example, true, samples));
            }
            parameters = Collections.unmodifiableList(fields);
            List<String> categories = new ArrayList<>();
            JSONArray qualifiers = data.optJSONArray("categories");
            if (qualifiers != null) for (int i = 0; i < qualifiers.length(); i++) categories.add(qualifiers.optString(i));
            this.categories = Collections.unmodifiableList(categories);
        }
    }

    private static final class Store extends SQLiteOpenHelper {
        Store(Context context) {
            super(context, new File(context.getNoBackupFilesDir(), "intent_library.db").getAbsolutePath(), null, 2);
        }

        @Override public void onCreate(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE observations(id INTEGER PRIMARY KEY AUTOINCREMENT,"
                    + "shape TEXT NOT NULL UNIQUE,package_name TEXT NOT NULL,target_version INTEGER NOT NULL,"
                    + "summary TEXT NOT NULL,payload TEXT NOT NULL,hits INTEGER NOT NULL,seen_at INTEGER NOT NULL,"
                    + "replay_snapshot TEXT)");
            db.execSQL("CREATE INDEX intent_target ON observations(package_name,target_version)");
            db.execSQL("CREATE INDEX intent_latest ON observations(seen_at DESC,id DESC)");
            db.execSQL("CREATE TABLE fragment_evidence(id INTEGER PRIMARY KEY AUTOINCREMENT,package_name TEXT NOT NULL,"
                    + "activity TEXT NOT NULL,fragment TEXT NOT NULL,version INTEGER NOT NULL,updated INTEGER NOT NULL,"
                    + "payload TEXT NOT NULL,seen_at INTEGER NOT NULL,UNIQUE(package_name,activity,fragment,version,updated,payload))");
            db.execSQL("CREATE INDEX fragment_evidence_route ON fragment_evidence(package_name,activity,fragment,version,updated,seen_at DESC)");
        }

        @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
            if (oldVersion == 1 && newVersion == 2) {
                db.execSQL("ALTER TABLE observations ADD COLUMN replay_snapshot TEXT");
                return;
            }
            throw new IllegalStateException("Unsupported Intent library version " + newVersion);
        }
    }
}
