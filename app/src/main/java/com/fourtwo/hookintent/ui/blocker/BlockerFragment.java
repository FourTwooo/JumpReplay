package com.fourtwo.hookintent.ui.blocker;

import androidx.appcompat.app.AlertDialog;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Parcelable;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.widget.LinearLayout;

import com.android.apksig.ApkVerifier;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.view.MenuProvider;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.Lifecycle;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.fourtwo.hookintent.R;
import com.fourtwo.hookintent.data.Constants;
import com.fourtwo.hookintent.utils.AppDialogs;
import com.fourtwo.hookintent.utils.BlockerApkBuilder;
import com.fourtwo.hookintent.utils.BlockerScheme;
import com.fourtwo.hookintent.utils.ManifestRuleScanner;
import com.fourtwo.hookintent.utils.SharedPreferencesUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;

public class BlockerFragment extends Fragment {

    private static final String DEFAULT_BLOCKER_PACKAGE = "com.fourtwo.hookscheme";
    private static final String DEFAULT_BLOCKER_LABEL = "意图拦截器";
    private static final String CUSTOM_GROUP_PACKAGE = "__custom_scheme__";

    private RecyclerView recyclerView;
    private ProgressBar progressBar;
    private TextView emptyView;
    private Button buildButton;
    private View selectedSummary;
    private TextView selectedCount;
    private TextView selectionAction;
    private boolean building;
    private boolean selectedOnly;
    private Parcelable unfilteredListPosition;

    private final List<BlockerGroup> groups = new ArrayList<>();
    private BlockerExpandableAdapter adapter;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private ExecutorService worker;
    private Future<?> scanTask;
    private Future<?> buildTask;
    private int viewGeneration;
    private final List<AlertDialog> dialogs = new ArrayList<>();

    private void trackDialog(AlertDialog dialog) {
        dialogs.add(dialog);
        dialog.setOnDismissListener(d -> dialogs.remove(dialog));
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
    private static String diagnoseBuiltApk(Context context, File apkFile) {
        StringBuilder sb = new StringBuilder();

        try {
            PackageManager pm = context.getPackageManager();
            PackageInfo info = pm.getPackageArchiveInfo(
                    apkFile.getAbsolutePath(),
                    PackageManager.GET_ACTIVITIES
            );

            if (info == null) {
                sb.append("PackageManager 无法解析该 APK\n");
            } else {
                sb.append("PackageManager 可解析 APK\n");
                sb.append("archive packageName = ").append(info.packageName).append("\n");
                sb.append("versionCode = ").append(info.versionCode).append("\n");
            }
        } catch (Throwable t) {
            sb.append("PackageManager 解析异常: ").append(t.getMessage()).append("\n");
        }

        try {
            ApkVerifier.Result result = new ApkVerifier.Builder(apkFile).build().verify();
            sb.append("签名验证 = ").append(result.isVerified()).append("\n");

            if (!result.isVerified()) {
                if (!result.getErrors().isEmpty()) {
                    sb.append("签名错误:\n");
                    for (ApkVerifier.IssueWithParams error : result.getErrors()) {
                        sb.append("- ").append(error).append("\n");
                    }
                }
            }
        } catch (Throwable t) {
            sb.append("ApkVerifier 异常: ").append(t.getMessage()).append("\n");
        }

        return sb.toString();
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_blocker, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        viewGeneration++;
        worker = Executors.newSingleThreadExecutor();

        recyclerView = view.findViewById(R.id.recycler_blocker);
        progressBar = view.findViewById(R.id.blocker_progress);
        emptyView = view.findViewById(R.id.blocker_empty_view);
        buildButton = view.findViewById(R.id.button_build_blocker);
        selectedSummary = view.findViewById(R.id.blocker_selected_summary);
        selectedCount = view.findViewById(R.id.blocker_selected_count);
        selectionAction = view.findViewById(R.id.blocker_selection_action);

        recyclerView.setLayoutManager(new LinearLayoutManager(requireContext()));

        adapter = new BlockerExpandableAdapter(this::onRulesChanged,
                () -> showSchemeEditor(null), this::showCustomSchemeActions);
        recyclerView.setAdapter(adapter);

        buildButton.setOnClickListener(v -> buildBlocker());
        selectedSummary.setOnClickListener(v -> {
            setSelectedOnly(!selectedOnly);
            updateSelectionControls();
        });

        requireActivity().addMenuProvider(new MenuProvider() {
            @Override
            public void onCreateMenu(@NonNull Menu menu, @NonNull MenuInflater menuInflater) {
                menu.clear();
                menuInflater.inflate(R.menu.blocker_drawer, menu);
                BlockerGroup custom = findCustomGroup();
                menu.findItem(R.id.action_blocker_add).setVisible(custom != null
                        && (selectedOnly || !custom.getRules().isEmpty()));
            }

            @Override
            public boolean onMenuItemSelected(@NonNull MenuItem menuItem) {
                int id = menuItem.getItemId();
                if (id == R.id.action_blocker_add) {
                    showSchemeEditor(null);
                    return true;
                } else if (id == R.id.action_blocker_settings) {
                    showBlockerSettingsDialog();
                    return true;
                }
                return false;
            }
        }, getViewLifecycleOwner(), Lifecycle.State.RESUMED);

        scanRules();
    }

    private void scanRules() {
        groups.clear();
        updateSelectionControls();
        progressBar.setVisibility(View.VISIBLE);
        emptyView.setVisibility(View.VISIBLE);
        emptyView.setText(getString(R.string.blocker_loading));

        Context context = requireContext().getApplicationContext();
        String customLabel = getString(R.string.blocker_custom_group);
        View owner = getView();
        int generation = viewGeneration;
        scanTask = worker.submit(() -> {
            try {
                List<BlockerGroup> scannedGroups = ManifestRuleScanner.scan(context);
                if (Thread.currentThread().isInterrupted()) {
                    return;
                }
                BlockerGroup customGroup = new BlockerGroup(CUSTOM_GROUP_PACKAGE,
                        customLabel, true, loadCustomRules(context, customLabel));
                customGroup.toggleExpanded();

                List<BlockerGroup> all = new ArrayList<>();
                all.add(customGroup);
                all.addAll(scannedGroups);
                postToView(owner, generation, () -> {
                    progressBar.setVisibility(View.GONE);
                    groups.clear();
                    groups.addAll(all);
                    adapter.submit(groups);
                    updateEmptyState();
                    updateSelectionControls();
                    requireActivity().invalidateOptionsMenu();
                });
            } catch (Exception e) {
                postToView(owner, generation, () -> {
                    progressBar.setVisibility(View.GONE);
                    updateEmptyState();
                    updateSelectionControls();
                    Toast.makeText(context, e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void postToView(View owner, int generation, Runnable action) {
        mainHandler.post(() -> {
            if (isAdded() && getView() == owner && generation == viewGeneration) {
                action.run();
            }
        });
    }

    @Override
    public void onDestroyView() {
        viewGeneration++;
        if (scanTask != null) {
            scanTask.cancel(true);
            scanTask = null;
        }
        if (buildTask != null) {
            buildTask.cancel(true);
            buildTask = null;
        }
        if (worker != null) {
            worker.shutdownNow();
            worker = null;
        }
        mainHandler.removeCallbacksAndMessages(null);
        for (AlertDialog dialog : new ArrayList<>(dialogs)) {
            dialog.dismiss();
        }
        dialogs.clear();
        if (recyclerView != null) {
            recyclerView.setAdapter(null);
        }
        recyclerView = null;
        progressBar = null;
        emptyView = null;
        buildButton = null;
        selectedSummary = null;
        selectedCount = null;
        selectionAction = null;
        building = false;
        selectedOnly = false;
        unfilteredListPosition = null;
        adapter = null;
        super.onDestroyView();
    }

    private void onRulesChanged() {
        updateSelectionControls();
        BlockerGroup customGroup = findCustomGroup();
        if (customGroup != null) {
            saveCustomRules(customGroup.getRules());
        }
    }

    private void setSelectedOnly(boolean enabled) {
        if (selectedOnly == enabled) return;
        RecyclerView.LayoutManager layout = recyclerView.getLayoutManager();
        if (enabled) unfilteredListPosition = layout.onSaveInstanceState();
        selectedOnly = enabled;
        adapter.setSelectedOnly(enabled);
        if (enabled) {
            recyclerView.scrollToPosition(0);
        } else if (unfilteredListPosition != null) {
            layout.onRestoreInstanceState(unfilteredListPosition);
            unfilteredListPosition = null;
        }
        requireActivity().invalidateOptionsMenu();
    }

    private void updateSelectionControls() {
        int count = selectedSchemes().size();
        if (count == 0) setSelectedOnly(false);
        String summary = getResources().getQuantityString(R.plurals.blocker_selected_count, count, count);
        String action = getString(selectedOnly ? R.string.blocker_show_all_apps : R.string.blocker_show_selected_apps);
        selectedCount.setText(summary);
        selectionAction.setText(action);
        selectionAction.setVisibility(count > 0 ? View.VISIBLE : View.GONE);
        selectedSummary.setContentDescription(count > 0 ? summary + " · " + action : summary);
        selectedSummary.setSelected(selectedOnly);
        selectedSummary.setEnabled(count > 0);
        buildButton.setEnabled(!building && count > 0);
    }

    private void updateEmptyState() {
        boolean hasAnyGroup = !groups.isEmpty();
        if (!hasAnyGroup) {
            emptyView.setVisibility(View.VISIBLE);
            emptyView.setText(getString(R.string.blocker_empty));
        } else {
            emptyView.setVisibility(View.GONE);
        }
    }

    private void showCustomSchemeActions(DeepLinkRule rule) {
        BlockerGroup customGroup = findCustomGroup();
        if (customGroup == null || !customGroup.getRules().contains(rule)) return;

        CharSequence[] actions = {getText(R.string.blocker_edit_scheme), getText(R.string.delete)};
        AlertDialog dialog = AppDialogs.builder(requireContext())
                .setTitle(rule.getScheme())
                .setItems(actions, (choice, which) -> {
                    if (which == 0) {
                        showSchemeEditor(rule);
                    } else {
                        confirmRemoveCustomScheme(customGroup, rule);
                    }
                })
                .create();
        trackDialog(dialog);
        dialog.show();
    }

    private void confirmRemoveCustomScheme(BlockerGroup customGroup, DeepLinkRule rule) {
        AlertDialog dialog = AppDialogs.builder(requireContext())
                .setTitle(R.string.blocker_delete_scheme)
                .setMessage(rule.getScheme())
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.delete, (confirmation, which) -> {
                    if (customGroup.getRules().remove(rule)) refreshCustomRules();
                })
                .create();
        trackDialog(dialog);
        dialog.show();
    }

    private void showSchemeEditor(@Nullable DeepLinkRule original) {
        LinearLayout root = AppDialogs.content(requireContext());
        EditText input = AppDialogs.input(requireContext());
        input.setHint(R.string.blocker_input_scheme);
        input.setSingleLine(true);
        if (original != null) {
            input.setText(original.getScheme());
            input.setSelection(input.length());
        }
        root.addView(input, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        AlertDialog dialog = AppDialogs.builder(requireContext())
                .setTitle(original == null ? R.string.blocker_add_scheme : R.string.blocker_edit_scheme)
                .setView(root)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.ok, null)
                .create();
        trackDialog(dialog);
        // Keep the editor open if the entered scheme cannot be saved.
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String scheme = BlockerScheme.normalize(input.getText().toString());
            if (scheme.isEmpty()) {
                input.setError(getString(R.string.blocker_scheme_invalid));
                return;
            }

            BlockerGroup customGroup = findCustomGroup();
            if (customGroup == null) return;
            List<DeepLinkRule> rules = customGroup.getRules();
            int originalIndex = rules.indexOf(original);
            if (original != null && originalIndex < 0) return;
            for (DeepLinkRule rule : rules) {
                if (rule != original && scheme.equals(rule.getScheme())) {
                    input.setError(getString(R.string.blocker_scheme_duplicate));
                    return;
                }
            }

            if (original == null || !scheme.equals(original.getScheme())) {
                DeepLinkRule edited = new DeepLinkRule(CUSTOM_GROUP_PACKAGE,
                        getString(R.string.blocker_custom_group), scheme);
                edited.setSelected(original == null || original.isSelected());
                if (original == null) rules.add(edited);
                else rules.set(originalIndex, edited);
                refreshCustomRules();
            }
            dialog.dismiss();
        }));
        dialog.show();
    }

    private void refreshCustomRules() {
        adapter.submit(groups);
        onRulesChanged();
        requireActivity().invalidateOptionsMenu();
    }

    private void showBlockerSettingsDialog() {
        LinearLayout root = AppDialogs.content(requireContext());
        TextView packageLabel = new TextView(root.getContext());
        packageLabel.setText(R.string.blocker_package_hint);
        root.addView(packageLabel);
        EditText inputPackage = AppDialogs.input(requireContext());
        inputPackage.setHint(R.string.blocker_package_hint);
        inputPackage.setSingleLine(true);
        inputPackage.setText(getBlockerPackage());
        root.addView(inputPackage, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView labelLabel = new TextView(root.getContext());
        labelLabel.setText(R.string.blocker_label_hint);
        labelLabel.setPadding(0, dp(16), 0, 0);
        root.addView(labelLabel);
        EditText inputLabel = AppDialogs.input(requireContext());
        inputLabel.setHint(R.string.blocker_label_hint);
        inputLabel.setSingleLine(true);
        inputLabel.setText(getBlockerLabel());
        root.addView(inputLabel, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        AlertDialog dialog = AppDialogs.builder(requireContext())
                .setTitle(R.string.blocker_settings)
                .setView(root)
                .setNegativeButton(R.string.cancel, null)
                .setPositiveButton(R.string.ok, null)
                .create();
        dialog.setCanceledOnTouchOutside(true);
        dialog.setCancelable(true);
        trackDialog(dialog);
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String blockerPackage = safe(inputPackage.getText().toString());
            String blockerLabel = safe(inputLabel.getText().toString());

            SharedPreferencesUtils.putStr(
                    requireContext(),
                    Constants.BLOCKER_OUTPUT_PACKAGE,
                    blockerPackage.isEmpty() ? DEFAULT_BLOCKER_PACKAGE : blockerPackage
            );

            SharedPreferencesUtils.putStr(
                    requireContext(),
                    Constants.BLOCKER_OUTPUT_LABEL,
                    blockerLabel.isEmpty() ? DEFAULT_BLOCKER_LABEL : blockerLabel
            );

            Toast.makeText(requireContext(), R.string.blocker_saved, Toast.LENGTH_SHORT).show();
            dialog.dismiss();
        }));
        dialog.show();
    }

    private void buildBlocker() {
        if (!templateExists()) {
            Toast.makeText(requireContext(), R.string.blocker_template_missing, Toast.LENGTH_LONG).show();
            return;
        }

        JSONObject spec;
        try {
            spec = buildSpecJson();
            if (spec == null) {
                Toast.makeText(requireContext(), R.string.blocker_generate_no_rule, Toast.LENGTH_SHORT).show();
                return;
            }
        } catch (Exception e) {
            Toast.makeText(requireContext(), e.getMessage(), Toast.LENGTH_LONG).show();
            return;
        }

        progressBar.setVisibility(View.VISIBLE);
        emptyView.setVisibility(View.VISIBLE);
        emptyView.setText(getString(R.string.blocker_building));
        building = true;
        updateSelectionControls();

        JSONObject finalSpec = spec;
        Context context = requireContext().getApplicationContext();
        View owner = getView();
        int generation = viewGeneration;
        buildTask = worker.submit(() -> {
            try {
                File blockerDir = new File(context.getFilesDir(), "blocker");
                if (!blockerDir.exists()) {
                    blockerDir.mkdirs();
                }

                File specFile = new File(blockerDir, Constants.BLOCKER_SPEC_FILE_NAME);
                writeString(specFile, finalSpec.toString(2));

                File signedApk = BlockerApkBuilder.build(context, finalSpec);
                if (Thread.currentThread().isInterrupted()) {
                    return;
                }
                String diagnose = diagnoseBuiltApk(context, signedApk);

                postToView(owner, generation, () -> {
                    progressBar.setVisibility(View.GONE);
                    building = false;
                    updateSelectionControls();
                    emptyView.setVisibility(View.GONE);

                    showBuildResultDialog(finalSpec, signedApk, diagnose);
                });

            } catch (Exception e) {
                postToView(owner, generation, () -> {
                    progressBar.setVisibility(View.GONE);
                    building = false;
                    updateSelectionControls();
                    updateEmptyState();
                    Toast.makeText(context, e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void showBuildResultDialog(JSONObject builtSpec, File signedApk, String diagnostics) {
        AlertDialog.Builder builder = AppDialogs.builder(requireContext());
        View result = LayoutInflater.from(builder.getContext()).inflate(R.layout.dialog_blocker_result, null);
        TextView appName = result.findViewById(R.id.blocker_result_app_name);
        TextView packageName = result.findViewById(R.id.blocker_result_package);
        TextView rulesSummary = result.findViewById(R.id.blocker_result_rule_count);
        TextView apkPath = result.findViewById(R.id.blocker_result_apk_path);
        TextView buildDiagnostics = result.findViewById(R.id.blocker_result_diagnostics);
        View technicalDetails = result.findViewById(R.id.blocker_result_technical);
        Button toggle = result.findViewById(R.id.blocker_result_details_toggle);

        appName.setText(builtSpec.optString("blockerLabel", DEFAULT_BLOCKER_LABEL));
        packageName.setText(builtSpec.optString("blockerPackage", DEFAULT_BLOCKER_PACKAGE));
        // The build spec contains one rule per selected scheme and is the same snapshot the builder used.
        JSONArray rules = builtSpec.optJSONArray("rules");
        int ruleCount = rules == null ? 0 : rules.length();
        rulesSummary.setText(getResources().getQuantityString(R.plurals.blocker_result_rules, ruleCount, ruleCount));
        apkPath.setText(signedApk.getAbsolutePath());
        buildDiagnostics.setText(diagnostics.trim());
        toggle.setOnClickListener(view -> {
            boolean expand = technicalDetails.getVisibility() != View.VISIBLE;
            technicalDetails.setVisibility(expand ? View.VISIBLE : View.GONE);
            toggle.setText(expand ? R.string.blocker_result_hide_details : R.string.blocker_result_show_details);
        });

        AlertDialog resultDialog = builder.setTitle(R.string.blocker_result_title)
                .setView(result)
                .setPositiveButton(R.string.blocker_result_install, (dialog, which) -> {
                    try {
                        BlockerApkBuilder.install(requireContext(), signedApk);
                    } catch (Exception installError) {
                        Toast.makeText(requireContext(), installError.getMessage(), Toast.LENGTH_LONG).show();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
        trackDialog(resultDialog);
    }

    private Map<String, DeepLinkRule> selectedSchemes() {
        Map<String, DeepLinkRule> selected = new LinkedHashMap<>();
        for (BlockerGroup group : groups) {
            for (DeepLinkRule rule : group.getRules()) {
                if (rule.isSelected()) {
                    selected.putIfAbsent(rule.getScheme(), rule);
                }
            }
        }
        return selected;
    }

    @Nullable
    private JSONObject buildSpecJson() throws Exception {
        Map<String, DeepLinkRule> selected = selectedSchemes();
        if (selected.isEmpty()) {
            return null;
        }
        JSONArray rulesArray = new JSONArray();
        for (DeepLinkRule rule : selected.values()) {
            rulesArray.put(rule.toJson());
        }

        JSONObject root = new JSONObject();
        root.put("blockerPackage", getBlockerPackage());
        root.put("blockerLabel", getBlockerLabel());
        root.put("templateAsset", Constants.BLOCKER_TEMPLATE_ASSET);
        root.put("rules", rulesArray);
        return root;
    }

    private boolean templateExists() {
        try (InputStream ignored = requireContext().getAssets().open(Constants.BLOCKER_TEMPLATE_ASSET)) {
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void writeString(File outFile, String content) throws Exception {
        try (FileOutputStream outputStream = new FileOutputStream(outFile)) {
            outputStream.write(content.getBytes());
            outputStream.flush();
        }
    }

    private BlockerGroup findCustomGroup() {
        for (BlockerGroup group : groups) {
            if (group.isCustom()) {
                return group;
            }
        }
        return null;
    }

    private static List<DeepLinkRule> loadCustomRules(Context context, String customLabel) {
        Map<String, DeepLinkRule> rules = new LinkedHashMap<>();
        String json = SharedPreferencesUtils.getStr(context, Constants.BLOCKER_CUSTOM_RULES);
        if (TextUtils.isEmpty(json)) {
            return new ArrayList<>();
        }

        try {
            JSONArray array = new JSONArray(json);
            for (int i = 0; i < array.length(); i++) {
                JSONObject obj = array.optJSONObject(i);
                if (obj == null) continue;
                String scheme = BlockerScheme.normalize(obj.optString("scheme", ""));
                if (scheme.isEmpty()) continue;
                DeepLinkRule rule = rules.get(scheme);
                if (rule != null) {
                    rule.setSelected(rule.isSelected() || obj.optBoolean("selected", true));
                    continue;
                }
                rule = new DeepLinkRule(CUSTOM_GROUP_PACKAGE, customLabel, scheme);
                rule.setSelected(obj.optBoolean("selected", true));
                rules.put(scheme, rule);
            }
        } catch (Exception ignored) {
        }

        return new ArrayList<>(rules.values());
    }

    private void saveCustomRules(List<DeepLinkRule> rules) {
        Context context = getContext();
        if (context == null) {
            return;
        }
        try {
            JSONArray array = new JSONArray();
            for (DeepLinkRule rule : rules) {
                JSONObject obj = new JSONObject();
                obj.put("scheme", rule.getScheme());
                obj.put("selected", rule.isSelected());
                array.put(obj);
            }
            SharedPreferencesUtils.putStr(context, Constants.BLOCKER_CUSTOM_RULES, array.toString());
        } catch (Exception ignored) {
        }
    }

    private String getBlockerPackage() {
        String saved = SharedPreferencesUtils.getStr(requireContext(), Constants.BLOCKER_OUTPUT_PACKAGE);
        return TextUtils.isEmpty(saved) ? DEFAULT_BLOCKER_PACKAGE : saved;
    }

    private String getBlockerLabel() {
        String saved = SharedPreferencesUtils.getStr(requireContext(), Constants.BLOCKER_OUTPUT_LABEL);
        return TextUtils.isEmpty(saved) ? DEFAULT_BLOCKER_LABEL : saved;
    }

    private String safe(String value) {
        return value == null ? "" : value.trim();
    }
}
