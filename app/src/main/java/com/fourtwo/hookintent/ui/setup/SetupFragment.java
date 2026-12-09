package com.fourtwo.hookintent.ui.setup;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.appcompat.widget.SwitchCompat;
import androidx.core.content.ContextCompat;
import androidx.core.os.LocaleListCompat;
import androidx.core.view.MenuProvider;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.Lifecycle;

import com.fourtwo.hookintent.MainActivity;
import com.fourtwo.hookintent.R;
import com.fourtwo.hookintent.base.JsonHandler;
import com.fourtwo.hookintent.data.Constants;
import com.fourtwo.hookintent.utils.AppDialogs;
import com.fourtwo.hookintent.utils.AppTheme;
import com.fourtwo.hookintent.utils.RootServiceApi;
import com.fourtwo.hookintent.utils.SharedPreferencesUtils;
import com.google.android.material.card.MaterialCardView;
import com.topjohnwu.superuser.Shell;

import java.util.Map;

import rikka.shizuku.Shizuku;
import rikka.shizuku.ShizukuProvider;

public class SetupFragment extends Fragment {
    private static final String TAG = "SetupFragment";
    private static final int REQUEST_CODE_SHIZUKU_PERMISSION = 1;
    private static final String LANGUAGE_SYSTEM = "system";
    private static final String[] LANGUAGE_TAGS = {"system", "zh-CN", "en", "ja"};

    private final Shizuku.OnBinderReceivedListener shizukuReceived = this::updateShizuku;
    private final Shizuku.OnBinderDeadListener shizukuDied = this::updateShizuku;
    private final Shizuku.OnRequestPermissionResultListener shizukuPermission = (requestCode, result) -> {
        if (requestCode == REQUEST_CODE_SHIZUKU_PERMISSION) updateShizuku();
    };

    private PermissionCard shizukuCard;
    private PermissionCard rootCard;
    private PermissionCard xposedCard;
    private Shell metadataShell;
    private String rootVersion;
    private String installedLsposedVersion;
    private boolean requestingRootAccess;

    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_setup, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        shizukuCard = new PermissionCard(view.findViewById(R.id.card_shizuku_status));
        rootCard = new PermissionCard(view.findViewById(R.id.card_root_status));
        xposedCard = new PermissionCard(view.findViewById(R.id.card_xposed_status));
        xposedCard.detail.setMaxLines(1);
        xposedCard.detail.setEllipsize(TextUtils.TruncateAt.END);

        requireActivity().addMenuProvider(new MenuProvider() {
            @Override
            public void onCreateMenu(@NonNull Menu menu, @NonNull MenuInflater menuInflater) {
                menu.clear();
                menuInflater.inflate(R.menu.setup_drawer, menu);
            }

            @Override
            public boolean onMenuItemSelected(@NonNull MenuItem menuItem) {
                if (menuItem.getItemId() == R.id.action_language) {
                    showLanguageDialog();
                    return true;
                }
                return false;
            }
        }, getViewLifecycleOwner(), Lifecycle.State.RESUMED);

        Shizuku.addBinderReceivedListenerSticky(shizukuReceived);
        Shizuku.addBinderDeadListener(shizukuDied);
        Shizuku.addRequestPermissionResultListener(shizukuPermission);
        RootServiceApi.rootAccess().observe(getViewLifecycleOwner(), granted -> updateRootAndXposed());
        initThemeRow(view);
        initFloatWindowSwitches(view);
    }

    @Override
    public void onResume() {
        super.onResume();
        updateShizuku();
        updateRootAndXposed();
    }

    @Override
    public void onDestroyView() {
        Shizuku.removeBinderReceivedListener(shizukuReceived);
        Shizuku.removeBinderDeadListener(shizukuDied);
        Shizuku.removeRequestPermissionResultListener(shizukuPermission);
        shizukuCard = rootCard = xposedCard = null;
        metadataShell = null;
        rootVersion = installedLsposedVersion = null;
        super.onDestroyView();
    }

    private void initThemeRow(View view) {
        TextView value = view.findViewById(R.id.setup_theme_value);
        value.setText(themeLabel(AppTheme.selected(requireContext())));
        view.findViewById(R.id.setup_theme_row).setOnClickListener(row -> showThemeDialog(value));
    }

    private void showThemeDialog(TextView value) {
        Context context = requireContext();
        AppTheme current = AppTheme.selected(context);
        AppTheme[] choices = {AppTheme.SYSTEM, AppTheme.LIGHT, AppTheme.DARK};
        String[] labels = new String[choices.length];
        int checked = 0;
        for (int i = 0; i < choices.length; i++) {
            labels[i] = getString(themeLabel(choices[i]));
            if (choices[i] == current) checked = i;
        }
        AppDialogs.builder(context)
                .setTitle(R.string.setup_theme)
                .setSingleChoiceItems(labels, checked, (dialog, which) -> {
                    dialog.dismiss();
                    AppTheme next = choices[which];
                    if (next == current) return;
                    value.setText(themeLabel(next));
                    next.apply(context);
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private static int themeLabel(AppTheme theme) {
        switch (theme) {
            case LIGHT: return R.string.setup_theme_light;
            case DARK: return R.string.setup_theme_dark;
            default: return R.string.setup_theme_system;
        }
    }

    private void initFloatWindowSwitches(View view) {
        Map<String, Boolean> config = JsonHandler.strToBoolean(JsonHandler.jsonToMap(
                SharedPreferencesUtils.getStr(requireContext(), Constants.FLOAT_WINDOW_CONFIG)));
        SwitchCompat mainSwitch = view.findViewById(R.id.float_window_main_switch);
        SwitchCompat subSwitch = view.findViewById(R.id.float_window_sub_switch);

        mainSwitch.setChecked(Boolean.TRUE.equals(config.get("float_window")));
        subSwitch.setEnabled(mainSwitch.isChecked());
        subSwitch.setChecked(Boolean.TRUE.equals(config.get("my_float_window")));

        mainSwitch.setOnCheckedChangeListener((button, checked) -> {
            subSwitch.setEnabled(checked);
            config.put("float_window", checked);
            saveFloatWindowConfig(config);
        });
        subSwitch.setOnCheckedChangeListener((button, checked) -> {
            config.put("my_float_window", checked);
            saveFloatWindowConfig(config);
        });
    }

    private void saveFloatWindowConfig(Map<String, Boolean> config) {
        SharedPreferencesUtils.putStr(requireContext(), Constants.FLOAT_WINDOW_CONFIG,
                JsonHandler.mapToJson(JsonHandler.booleanToStr(config)));
    }

    private void updateShizuku() {
        if (shizukuCard == null) return;
        try {
            if (Shizuku.pingBinder() && !Shizuku.isPreV11()) {
                if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) {
                    shizukuCard.render(false, R.string.shizuku_service_unauthorized,
                            getString(R.string.shizuku_request_permission_hint), view -> requestShizuku());
                    return;
                }

                int api = Shizuku.getVersion();
                int uid = Shizuku.getUid();
                String mode = getString(uid == 2000 ? R.string.mode_adb
                        : uid == 0 ? R.string.mode_root : R.string.mode_unknown);
                String detail = api > 0 && uid >= 0 ? getString(R.string.shizuku_status_detail, api, mode, uid)
                        : getString(R.string.setup_runtime_metadata_unavailable);
                shizukuCard.render(true, R.string.shizuku_service_available, detail, view -> openShizukuManager());
                return;
            }
        } catch (RuntimeException disconnected) {
            Log.d(TAG, "Shizuku changed while reading its status", disconnected);
        }
        shizukuCard.render(false, R.string.shizuku_service_unavailable,
                getString(R.string.setup_shizuku_open_manager), view -> requestShizuku());
    }

    private void requestShizuku() {
        try {
            if (Shizuku.pingBinder() && !Shizuku.isPreV11()) {
                if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                    updateShizuku();
                    openShizukuManager();
                    return;
                }
                if (!Shizuku.shouldShowRequestPermissionRationale()) {
                    Shizuku.requestPermission(REQUEST_CODE_SHIZUKU_PERMISSION);
                    return;
                }
            }
        } catch (RuntimeException disconnected) {
            updateShizuku();
        }
        openShizukuManager();
    }

    private void openShizukuManager() {
        Intent manager = requireContext().getPackageManager()
                .getLaunchIntentForPackage(ShizukuProvider.MANAGER_APPLICATION_ID);
        if (manager != null) {
            try {
                startActivity(manager);
                return;
            } catch (ActivityNotFoundException | SecurityException unavailable) {
                Log.d(TAG, "Cannot open Shizuku manager", unavailable);
            }
        }
        AppDialogs.builder(requireContext())
                .setTitle(R.string.shizuku_service_unavailable)
                .setMessage(R.string.setup_shizuku_manager_help)
                .setPositiveButton(android.R.string.ok, null)
                .show();
    }

    private void updateRootAndXposed() {
        if (rootCard == null) return;
        Shell shell = Shell.getCachedShell();
        if (shell != null && !shell.isRoot()) shell = null;
        Bundle framework = MainActivity.isXposed() ? XposedRuntimeInfo.current() : null;
        if (metadataShell != shell) {
            metadataShell = shell;
            rootVersion = installedLsposedVersion = null;
            if (shell != null) {
                Shell authorized = shell;
                boolean lookUpModule = framework != null && "LSPosed".equals(framework.getString(XposedRuntimeInfo.NAME))
                        && framework.getString(XposedRuntimeInfo.VERSION) == null;
                RuntimePermissionDetails.read(authorized, lookUpModule, (root, installed) -> {
                    if (rootCard == null || metadataShell != authorized) return;
                    rootVersion = root;
                    installedLsposedVersion = installed;
                    updateRootAndXposed();
                });
            }
        }

        if (shell != null) {
            rootCard.render(true, R.string.root_service_available,
                    rootVersion == null ? getString(R.string.setup_runtime_metadata_unavailable)
                            : getString(R.string.setup_root_detail, rootVersion),
                    requestingRootAccess ? null : view -> requestRootAccess());
        } else if (requestingRootAccess) {
            rootCard.render(false, R.string.root_service_unavailable,
                    getString(R.string.setup_root_requesting), null);
        } else {
            rootCard.render(false, R.string.root_service_unavailable, getString(R.string.setup_root_check),
                    view -> requestRootAccess());
        }
        updateXposed(framework);
    }

    private void requestRootAccess() {
        requestingRootAccess = true;
        updateRootAndXposed();
        RootServiceApi.requestAccess(requireContext(), error -> {
            requestingRootAccess = false;
            if (rootCard == null) return;
            updateRootAndXposed();
            if (!isResumed()) return;
            if (error == null) {
                Toast.makeText(requireContext(), R.string.root_service_available, Toast.LENGTH_SHORT).show();
            } else {
                String message = error.getLocalizedMessage();
                if (error instanceof SecurityException || message == null) {
                    message = getString(R.string.setup_root_authorization_help);
                }
                Toast.makeText(requireContext(), message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void updateXposed(Bundle framework) {
        if (!MainActivity.isXposed()) {
            xposedCard.render(false, R.string.xposed_framework_unavailable,
                    getString(R.string.partial_features_unavailable_lspatch), null);
            return;
        }

        String name = framework == null ? null : framework.getString(XposedRuntimeInfo.NAME);
        String version = framework == null ? null : framework.getString(XposedRuntimeInfo.VERSION);
        int api = framework == null ? 0 : framework.getInt(XposedRuntimeInfo.API);
        String detail = name == null ? getString(R.string.setup_xposed_name_unknown) : name;
        if (api > 0) detail += " · " + getString(R.string.setup_xposed_api, api);
        String availableVersion = version != null ? version : installedLsposedVersion;
        if (availableVersion != null) detail += " · " + availableVersion;
        xposedCard.render(true, R.string.xposed_framework_available, detail, null);
    }

    private static final class PermissionCard {
        private final MaterialCardView card;
        private final ImageView icon;
        private final TextView title;
        private final TextView detail;
        private final View actionIcon;

        PermissionCard(MaterialCardView card) {
            this.card = card;
            icon = card.findViewById(R.id.permission_status_icon);
            title = card.findViewById(R.id.permission_status_title);
            detail = card.findViewById(R.id.permission_status_detail);
            actionIcon = card.findViewById(R.id.permission_status_action);
        }

        void render(boolean granted, int titleResource, CharSequence statusDetail, View.OnClickListener action) {
            int background = granted ? R.color.light_green : R.color.light_red;
            card.setCardBackgroundColor(ContextCompat.getColor(card.getContext(), background));
            icon.setImageResource(granted ? R.drawable.baseline_check_circle_outline_24 : R.drawable.outline_cancel_24);
            title.setText(titleResource);
            detail.setText(statusDetail);
            card.setOnClickListener(action);
            card.setClickable(action != null);
            card.setFocusable(action != null);
            actionIcon.setVisibility(action == null ? View.GONE : View.VISIBLE);
        }
    }

    private void showLanguageDialog() {
        String[] labels = new String[]{
                getString(R.string.lang_follow_system),
                getString(R.string.lang_simplified_chinese),
                getString(R.string.lang_english),
                getString(R.string.lang_japan),
        };

        int checkedItem = findLanguageIndex(getCurrentLanguageTag());

        AppDialogs.builder(requireContext())
                .setTitle(R.string.dialog_select_language)
                .setSingleChoiceItems(labels, checkedItem, (dialog, which) -> {
                    applyLanguage(LANGUAGE_TAGS[which]);
                    dialog.dismiss();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private String getCurrentLanguageTag() {
        LocaleListCompat locales = AppCompatDelegate.getApplicationLocales();
        if (locales == null || locales.isEmpty()) {
            return LANGUAGE_SYSTEM;
        }

        String tag = locales.toLanguageTags();
        if (tag == null || tag.isEmpty()) {
            return LANGUAGE_SYSTEM;
        }

        if (tag.startsWith("zh")) {
            return "zh-CN";
        }
        if (tag.startsWith("en")) {
            return "en";
        }
        if (tag.startsWith("ja")) {
            return "ja";
        }
        return LANGUAGE_SYSTEM;
    }

    private int findLanguageIndex(String tag) {
        for (int i = 0; i < LANGUAGE_TAGS.length; i++) {
            if (LANGUAGE_TAGS[i].equals(tag)) {
                return i;
            }
        }
        return 0;
    }

    private void applyLanguage(String tag) {
        if (LANGUAGE_SYSTEM.equals(tag)) {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList());
        } else {
            AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag));
        }
    }
}
