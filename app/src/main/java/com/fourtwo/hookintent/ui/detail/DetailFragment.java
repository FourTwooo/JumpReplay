package com.fourtwo.hookintent.ui.detail;

import android.annotation.SuppressLint;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.method.ScrollingMovementMethod;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.core.content.ContextCompat;
import androidx.core.util.Pair;
import androidx.core.view.MenuProvider;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.DividerItemDecoration;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.fourtwo.hookintent.IntentIntercept;
import com.fourtwo.hookintent.R;
import com.fourtwo.hookintent.base.AmCommandBuilder;
import com.fourtwo.hookintent.base.DataConverter;
import com.fourtwo.hookintent.base.IntentCapturePayload;
import com.fourtwo.hookintent.base.IntentPayloadCodec;
import com.fourtwo.hookintent.base.DetailPayloadStore;
import com.fourtwo.hookintent.base.JsonHandler;
import com.fourtwo.hookintent.base.LocalDatabaseManager;
import com.fourtwo.hookintent.data.Constants;
import com.fourtwo.hookintent.data.ItemData;
import com.fourtwo.hookintent.data.NavigationCaptureSource;
import com.fourtwo.hookintent.library.ObservedFragmentIntent;
import com.fourtwo.hookintent.ui.replay.ReplayTemplateDialogs;
import com.fourtwo.hookintent.manager.PermissionManager;
import com.fourtwo.hookintent.library.FullIntentParameterDialog;
import com.fourtwo.hookintent.replay.IntentReplayAvailability;
import com.fourtwo.hookintent.replay.ReplayFeedback;
import com.fourtwo.hookintent.utils.HashUtil;
import com.fourtwo.hookintent.utils.SharedPreferencesUtils;
import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.tabs.TabLayout;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class DetailFragment extends Fragment {

    private String TAG = "DetailFragment";
    private static final String ARG_ITEM_DATA = "itemData";
    private static final String EXPANDED_ROWS = "expanded_detail_rows";
    private static final String PARCEL_ERROR = "intent_parcel_error";
    private static final String EXTRAS_ERROR = "intentExtras_error";
    private RecyclerView recyclerView;
    private TextView urlTextView;
    private TabLayout tabLayout;
    private LocalDatabaseManager dbManager;
    private JSONObject jsonObject;
    private ItemData itemData = null;
    private String payloadToken;
    private IntentReplayAvailability intentReplay;
    @Override
    public void onResume() {
        super.onResume();

        // 初始化数据库管理类
        if (dbManager == null) dbManager = new LocalDatabaseManager(requireContext());
        // 打开数据库
        dbManager.openDatabase(Constants.STAR_DB_NAME);
        loadNativeReplay();
        requireActivity().invalidateOptionsMenu();
    }
    @SuppressLint("MissingInflatedId")
    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle savedInstanceState) {
        View view = inflater.inflate(R.layout.fragment_detail, container, false);

        // 初始化 View
        urlTextView = view.findViewById(R.id.urlTextView);
        recyclerView = view.findViewById(R.id.dataRecyclerView);
        tabLayout = view.findViewById(R.id.tabLayout);
        TextView tabTextView = view.findViewById(R.id.tabTextView);
        urlTextView.setMovementMethod(ScrollingMovementMethod.getInstance());
        View stackScrollView = view.findViewById(R.id.stackScrollView);
        enableFullCopy(urlTextView);
        enableFullCopy(tabTextView);

        // 设置 TabLayout 的选项卡
        tabLayout.addTab(tabLayout.newTab().setText(R.string.detail_fields));
        tabLayout.addTab(tabLayout.newTab().setText(R.string.detail_stack));

        loadItemData();

        // 设置选项卡选择监听器
        ItemData finalItemData = itemData; // 确保 finalItemData 被正确初始化
        tabLayout.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                if (tab.getPosition() == 0) {
                    recyclerView.setVisibility(View.VISIBLE);
                    stackScrollView.setVisibility(View.GONE);
                } else if (tab.getPosition() == 1) {
                    recyclerView.setVisibility(View.GONE);
                    stackScrollView.setVisibility(View.VISIBLE);
                    if (finalItemData != null) {
                        tabTextView.setText(finalItemData.getStackTrace()); // 显示 stack trace
                    }
                }
            }

            @Override
            public void onTabUnselected(TabLayout.Tab tab) {
            }

            @Override
            public void onTabReselected(TabLayout.Tab tab) {
            }
        });

        // 初始化 RecyclerView 数据
        if (itemData != null) {
            urlTextView = view.findViewById(R.id.urlTextView);
            urlTextView.setText(itemData.getItem_from());

            List<String> keys = Arrays.asList("time", "FunctionCall", "packageName", "processName", "from", "component", "scheme_raw_url");

            Map<String, Object> dataMap = new HashMap<>();
            Bundle bundle = itemData.getAppBundle();

            Map<String, Object> map = JsonHandler.toMap(bundle);
            jsonObject = new JSONObject();
            try {
                jsonObject.put(Constants.SQL_DATA, new JSONObject(map).toString());
                jsonObject.put(Constants.SQL_HASH, HashUtil.hash(map.toString(), "SHA-256"));
            } catch (Exception e) {
                Log.e(TAG, "onCreateView: ", e);
            }
            for (String key : bundle.keySet()) {
                dataMap.put(key, bundle.get(key));
            }
            String category = itemData.getCategory();
            NavigationCaptureSource source = NavigationCaptureSource.fromRecord(category, bundle);
            Bundle replay = source == null ? null : bundle.getBundle(Constants.NAVIGATION_REPLAY);
            if (source != null && replay == null) {
                dataMap.put("FunctionCall", source.method());
            }

            List<Pair<String, Object>> dataList = new ArrayList<>();
            int stageLabel = captureStageLabel(bundle.getString(IntentCapturePayload.STAGE));
            if (stageLabel != 0) {
                dataList.add(new Pair<>(getString(R.string.detail_capture_stage), getString(stageLabel)));
            }

            for (String key : keys) {
                if (dataMap.containsKey(key)) {
                    dataList.add(new Pair<>(key, dataMap.get(key)));
                    dataMap.remove(key);
                }
            }

            appendPagerTransition(dataList, replay);
            dataList.add(new Pair<>("separator", ""));
            if (source != null && replay == null) {
                NavigationReplayDiagnostics.append(requireContext(), dataList, bundle);
            }

            appendCaptureField(dataList, dataMap, "pending_intent_preview", R.string.detail_capture_pending_preview);
            appendCaptureField(dataList, dataMap, PARCEL_ERROR, R.string.detail_payload_parcel_error);
            appendCaptureField(dataList, dataMap, IntentCapturePayload.URI_ERROR, R.string.detail_payload_uri_error);
            appendCaptureField(dataList, dataMap, EXTRAS_ERROR, R.string.detail_payload_extras_error);
            List<String> no_print_keys = Arrays.asList("stack_trace", "category", "uri", "title", "data",
                    "componentClassName", IntentPayloadCodec.KEY, IntentCapturePayload.STAGE,
                    IntentCapturePayload.URI_LOSSY, Constants.NAVIGATION_ARGUMENTS,
                    Constants.NAVIGATION_REPLAY, Constants.NAVIGATION_REPLAY_DIAGNOSTICS,
                    ObservedFragmentIntent.NUMERIC_ARGUMENT_TYPES_KEY);
            if (source != null || NavigationCaptureSource.isHistoricalRecord(category, bundle)) {
                Bundle arguments = bundle.getBundle(Constants.NAVIGATION_ARGUMENTS);
                if (arguments != null) {
                    List<String> argumentKeys = new ArrayList<>(arguments.keySet());
                    Collections.sort(argumentKeys);
                    for (String key : argumentKeys) {
                        dataList.add(new Pair<>(key, arguments.get(key)));
                    }
                }
            }

            DetailIntentFlags flags = DetailIntentFlags.from(category, bundle);
            int flagsPosition = RecyclerView.NO_POSITION;
            for (Map.Entry<String, Object> entry : dataMap.entrySet()) {
                if (no_print_keys.contains(entry.getKey())) {
                    continue;
                }
                if (entry.getValue() == null || entry.getValue() == JSONObject.NULL || "null".equals(entry.getValue())) {
                    continue;
                }
                if (flags != null && "flags".equals(entry.getKey())) flagsPosition = dataList.size();
                dataList.add(new Pair<>(entry.getKey(), entry.getValue()));
            }

            int[] expandedRows = savedInstanceState == null ? null : savedInstanceState.getIntArray(EXPANDED_ROWS);
            DetailAdapter adapter = new DetailAdapter(dataList, expandedRows, flagsPosition, flags);
            recyclerView.setLayoutManager(new LinearLayoutManager(getContext()));
            recyclerView.setAdapter(adapter);

            DividerItemDecoration dividerItemDecoration = new DividerItemDecoration(recyclerView.getContext(), DividerItemDecoration.VERTICAL);
            dividerItemDecoration.setDrawable(Objects.requireNonNull(ContextCompat.getDrawable(requireContext(), R.drawable.divider)));
            recyclerView.addItemDecoration(dividerItemDecoration);
        }


        return view;
    }

    @StringRes
    private static int captureStageLabel(String stage) {
        if (stage == null) return 0;
        switch (stage) {
            case "requested": return R.string.detail_capture_requested;
            case IntentCapturePayload.DELIVERED: return R.string.detail_capture_delivered;
            case IntentCapturePayload.PENDING_CREATED: return R.string.detail_capture_pending_created;
            case IntentCapturePayload.PENDING_TRIGGERED: return R.string.detail_capture_pending_triggered;
            default: return 0;
        }
    }

    private void appendCaptureField(List<Pair<String, Object>> rows, Map<String, Object> fields,
            String key, @StringRes int label) {
        Object value = fields.remove(key);
        if (present(value == null ? null : value.toString()) != null) rows.add(new Pair<>(getString(label), value));
    }

    private void appendPagerTransition(List<Pair<String, Object>> rows, Bundle descriptor) {
        if (descriptor == null || !"view_pager".equals(descriptor.getString("mechanism"))) return;
        Bundle arguments = descriptor.getBundle("arguments");
        int source = descriptor.getInt("source_position", -1);
        int target = arguments == null ? -1 : arguments.getInt("position", -1);
        if (source >= 0 && target >= 0) {
            rows.add(new Pair<>(getString(R.string.navigation_replay_pager_transition),
                    getString(R.string.navigation_replay_page_range, source, target)));
        }
    }

    private void enableFullCopy(TextView textView) {
        androidx.appcompat.widget.TooltipCompat.setTooltipText(textView, getString(R.string.detail_copy_full));
        textView.setOnLongClickListener(view -> {
            ClipboardManager clipboard = (ClipboardManager) requireContext().getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null) {
                clipboard.setPrimaryClip(ClipData.newPlainText("Detail", textView.getText()));
                Toast.makeText(requireContext(), R.string.detail_copied, Toast.LENGTH_SHORT).show();
            }
            return true;
        });
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (recyclerView != null && recyclerView.getAdapter() instanceof DetailAdapter) {
            outState.putIntArray(EXPANDED_ROWS, ((DetailAdapter) recyclerView.getAdapter()).expandedRows());
        }
        // 保存当前Tab的状态
        if (tabLayout != null) {
            outState.putInt("selected_tab", tabLayout.getSelectedTabPosition());
        }
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // 初始化数据库管理类
        dbManager = new LocalDatabaseManager(requireContext());

    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        DetailViewModel viewModel = new ViewModelProvider(this).get(DetailViewModel.class);

        if (viewModel.getItemData().getValue() == null) viewModel.setItemData(itemData);

        viewModel.getItemData().observe(getViewLifecycleOwner(), itemData -> {
            if (itemData != null) {
                // 更新UI组件
                urlTextView.setText(itemData.getItem_from());
                // 更新RecyclerView等
            }
        });

        // 恢复Tab的状态
        if (savedInstanceState != null) {
            int selectedTab = savedInstanceState.getInt("selected_tab", 0);
            TabLayout.Tab tab = tabLayout.getTabAt(selectedTab);
            if (tab != null) {
                tab.select();
            }
        }

        nativeReplay = null;
        checkIntentReplay(view);
        requireActivity().addMenuProvider(new MenuProvider() {
            boolean isStarred = false; // 是否已收藏的状态

            @Override
            public void onCreateMenu(@NonNull Menu menu, @NonNull MenuInflater menuInflater) {
                menu.clear(); // 清除现有菜单项，避免重复
                menuInflater.inflate(R.menu.detail_drawer, menu); // 加载菜单
                MenuItem replayActionItem = menu.findItem(R.id.detail_replay_action);
                replayActionItem.setVisible(replayAction() != null);
                ItemData replay = replayableItem();
                boolean intent = replay != null && "Intent".equals(replay.getCategory());
                boolean scheme = replay != null && "Scheme".equals(replay.getCategory());
                boolean hasIntentUri = intent && intentReplay.uri != null;
                boolean direct = intent && intentReplay.openWithoutEditing;
                if (direct) replayActionItem.setTitle(R.string.detail_open_interceptor);
                menu.findItem(R.id.action_save).setVisible(hasIntentUri || scheme);
                menu.findItem(R.id.detail_copy_intent_uri).setVisible(hasIntentUri);
                menu.findItem(R.id.detail_copy_scheme_uri).setVisible(scheme);
                menu.findItem(R.id.detail_copy_am_command).setVisible(intent);
                menu.findItem(R.id.detail_open_interceptor).setVisible(replay != null && !direct);
                menu.findItem(R.id.detail_generate_replay_intent).setVisible(localReplayDescriptor() != null);
                menu.findItem(R.id.detail_generate_native_intent).setVisible(nativeReplay != null);

                // 动态设置收藏按钮图标
                try {
                    String _hash = jsonObject.getString(Constants.SQL_HASH); // 获取 _hash
                    dbManager.createTable(Constants.STAR_TABLE_NAME); // 确保表存在

                    // 检查数据库中是否存在该 _hash
                    isStarred = dbManager.is_exists(Constants.STAR_TABLE_NAME, _hash);

                    // 根据状态设置收藏图标
                    MenuItem starMenuItem = menu.findItem(R.id.star);
                    if (isStarred) {
                        starMenuItem.setIcon(R.drawable.star_filled); // 已收藏图标
                    } else {
                        starMenuItem.setIcon(R.drawable.star_outline); // 未收藏图标
                    }
                } catch (Exception e) {
                    Log.e(TAG, "onCreateMenu: ", e);
                }
            }

            @Override
            public boolean onMenuItemSelected(@NonNull MenuItem menuItem) {
                int itemId = menuItem.getItemId();
                if (itemId == R.id.action_save) {
                    ItemData replay = replayableItem();
                    if (replay == null || ("Intent".equals(replay.getCategory()) && intentReplay.uri == null)) {
                        return false;
                    }
                    try {
                        String token = replayToken(replay);
                        startActivity(new Intent(requireContext(), com.fourtwo.hookintent.actions.ActionEditorActivity.class)
                                .putExtra(DetailPayloadStore.EXTRA_TOKEN, token));
                    } catch (Exception error) {
                        Toast.makeText(requireContext(), error.getMessage(), Toast.LENGTH_LONG).show();
                    }
                    return true;
                } else if (itemId == R.id.star) {
                    try {
                        String _hash = jsonObject.getString(Constants.SQL_HASH); // 获取 _hash
                        dbManager.createTable(Constants.STAR_TABLE_NAME); // 确保表存在

                        // 切换收藏状态
                        if (isStarred) {
                            // 如果已收藏，执行取消收藏操作
                            boolean isDeleted = dbManager.deleteData(Constants.STAR_TABLE_NAME, _hash);
                            if (isDeleted) {
                                isStarred = false;
                                menuItem.setIcon(R.drawable.star_outline); // 更新图标为未收藏
                                Toast.makeText(requireContext(), "取消收藏成功", Toast.LENGTH_SHORT).show();
                            } else {
                                Toast.makeText(requireContext(), "取消收藏失败", Toast.LENGTH_SHORT).show();
                            }
                        } else {
                            // 如果未收藏，执行收藏操作
                            if (!dbManager.insertOrUpdateData(Constants.STAR_TABLE_NAME, jsonObject)) {
                                Toast.makeText(requireContext(), "收藏保存失败，请检查存储空间", Toast.LENGTH_LONG).show();
                                return true;
                            }
                            isStarred = true;
                            menuItem.setIcon(R.drawable.star_filled); // 更新图标为已收藏
                            Toast.makeText(requireContext(), "收藏成功", Toast.LENGTH_SHORT).show();
                        }
                    } catch (Exception e) {
                        e.printStackTrace();
                        Toast.makeText(requireContext(), "操作失败", Toast.LENGTH_SHORT).show();
                    }
                    return true;
                }
                return handleReplayMenu(itemId);
            }
        }, getViewLifecycleOwner(), Lifecycle.State.RESUMED);

    }

    private static final java.util.concurrent.Executor REPLAY_LOOKUP =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private Intent nativeReplay;
    private int nativeLookupRequest;

    private Bundle navigationRecord() {
        if (itemData == null) return null;
        Bundle record = itemData.getAppBundle();
        return NavigationCaptureSource.fromRecord(itemData.getCategory(), record) == null ? null : record;
    }

    private Bundle localReplayDescriptor() {
        Bundle record = navigationRecord();
        if (record == null) return null;
        Bundle descriptor = record.getBundle(Constants.NAVIGATION_REPLAY);
        return descriptor != null && descriptor.getBundle("arguments") != null ? descriptor : null;
    }

    private void loadNativeReplay() {
        Bundle record = navigationRecord();
        View view = getView();
        if (record == null || view == null) return;
        int request = ++nativeLookupRequest;
        nativeReplay = null;
        Context context = requireContext().getApplicationContext();
        android.app.Activity host = requireActivity();
        REPLAY_LOOKUP.execute(() -> {
            Intent match = null;
            try {
                match = ObservedFragmentIntent.lookup(context, record);
            } catch (Exception ignored) {
                // A native route is optional and may be invalidated by an app update.
            }
            final Intent result = match;
            host.runOnUiThread(() -> {
                if (getView() != view || request != nativeLookupRequest) return;
                nativeReplay = result;
                if (result != null) host.invalidateOptionsMenu();
            });
        });
    }

    private void checkIntentReplay(View view) {
        intentReplay = null;
        ItemData capture = itemData;
        if (capture == null || !"Intent".equals(capture.getCategory())
                || IntentCapturePayload.isPendingObservation(capture.getAppBundle())) return;
        Context context = requireContext().getApplicationContext();
        REPLAY_LOOKUP.execute(() -> {
            IntentReplayAvailability available = IntentReplayAvailability.inspect(capture);
            ContextCompat.getMainExecutor(context).execute(() -> {
                if (getView() != view) return;
                intentReplay = available;
                requireActivity().invalidateOptionsMenu();
            });
        });
    }

    private Runnable replayAction() {
        ItemData replay = replayableItem();
        if (replay != null) {
            if ("Intent".equals(replay.getCategory()) && !intentReplay.openWithoutEditing) {
                return () -> editIntentAndReplay(replay, replay.getAppBundle(), replay.getUri());
            }
            return () -> openInterceptor(replay);
        }

        Bundle descriptor = localReplayDescriptor();
        if (descriptor != null) {
            return () -> NavigationReplayDialogs.editInApp(requireActivity(), itemData, descriptor);
        }

        Intent nativeIntent = nativeReplay;
        return nativeIntent == null ? null
                : () -> editIntentAndReplay(itemData, DataConverter.convertIntentToBundle(nativeIntent),
                        nativeIntent.toUri(Intent.URI_INTENT_SCHEME));
    }

    private void editIntentAndReplay(ItemData source, Bundle record, String originalUri) {
        FullIntentParameterDialog.show(requireActivity(), record,
                R.string.intercept_full_edit_title, R.string.detail_open_interceptor, edited -> {
            ItemData draft = new ItemData(source.getIcon(), source.getAppName(), source.getItem_from(),
                    source.getItem_data(), source.getTimestamp(), source.getDataSize(), edited,
                    "Intent", source.getStackTrace(), edited.getString("uri", originalUri));
            try {
                launchInterceptor(draft);
            } catch (Exception error) {
                throw new IllegalStateException("无法打开重放：" + error.getMessage(), error);
            }
        });
    }

    private boolean handleReplayMenu(int id) {
        if (id == R.id.detail_replay_action) {
            Runnable action = replayAction();
            if (action == null) return false;
            action.run();
            return true;
        }
        if (id == R.id.detail_generate_replay_intent) {
            Bundle descriptor = localReplayDescriptor();
            if (descriptor == null) return false;
            NavigationReplayDialogs.generateIntent(requireActivity(), itemData, descriptor);
            return true;
        }
        if (id == R.id.detail_generate_native_intent && nativeReplay != null) {
            ReplayTemplateDialogs.showIntent(requireActivity(), nativeReplay, R.string.navigation_replay_native_title);
            return true;
        }
        ItemData replay = replayableItem();
        if (replay == null) return false;
        Bundle record = replay.getAppBundle();
        if (id == R.id.detail_copy_am_command && intentReplay != null) {
            AmCommandBuilder.CommandResult command = AmCommandBuilder.buildIntentCommand(record);
            boolean partial = command.hasError || intentReplay.lossyUri
                    || record.containsKey(IntentCapturePayload.URI_ERROR) || record.containsKey(EXTRAS_ERROR);
            showExportDialog(command.command, partial ? R.string.detail_payload_am_lossy : 0, ExportFormat.AM, record);
        } else if (id == R.id.detail_copy_intent_uri && intentReplay != null && intentReplay.uri != null) {
            showExportDialog(intentReplay.uri, intentReplay.lossyUri ? R.string.detail_payload_uri_lossy : 0,
                    ExportFormat.INTENT_URI, record);
        } else if (id == R.id.detail_copy_scheme_uri && "Scheme".equals(replay.getCategory())) {
            showExportDialog(record.getString("scheme_raw_url"), 0, ExportFormat.SCHEME, record);
        } else if (id == R.id.detail_open_interceptor) {
            openInterceptor(replay);
        } else {
            return false;
        }
        return true;
    }

    private void loadItemData() {
        if (itemData != null) return;
        Bundle arguments = getArguments();
        if (arguments == null) return;
        try {
            payloadToken = arguments.getString(DetailPayloadStore.ARG_TOKEN);
            itemData = payloadToken == null ? arguments.getParcelable(ARG_ITEM_DATA)
                    : DetailPayloadStore.load(requireContext(), payloadToken);
            // Legacy callers may still pass a Parcelable. Future state uses only its small token.
            if (itemData != null && payloadToken == null) {
                payloadToken = DetailPayloadStore.save(requireContext(), itemData);
                arguments.putString(DetailPayloadStore.ARG_TOKEN, payloadToken);
                arguments.remove(ARG_ITEM_DATA);
            }
        } catch (Exception error) {
            Log.e(TAG, "Cannot load detail record", error);
            Toast.makeText(requireContext(), "详情读取失败：" + error.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private ItemData replayableItem() {
        if (itemData == null) return null;
        String category = itemData.getCategory();
        if ("Intent".equals(category)) return intentReplay == null ? null : intentReplay.item;
        return "Scheme".equals(category) ? itemData : null;
    }

    private static String present(String value) {
        return value == null || value.trim().isEmpty() || "null".equals(value) ? null : value;
    }

    private String replayToken(ItemData replay) {
        if (replay != itemData) return DetailPayloadStore.save(requireContext(), replay);
        if (payloadToken == null) payloadToken = DetailPayloadStore.save(requireContext(), replay);
        return payloadToken;
    }

    private void launchInterceptor(ItemData replay) {
        Intent intent = new Intent(requireContext(), IntentIntercept.class);
        intent.putExtra(DetailPayloadStore.EXTRA_TOKEN, replayToken(replay));
        startActivity(intent);
    }

    private void openInterceptor(ItemData replay) {
        try {
            launchInterceptor(replay);
        } catch (Exception error) {
            Toast.makeText(requireContext(), "无法打开拦截器：" + error.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private enum ExportFormat {
        INTENT_URI(R.string.detail_export_intent_title, R.string.detail_export_send),
        AM(R.string.detail_export_am_title, R.string.detail_export_run),
        SCHEME(R.string.detail_export_scheme_title, R.string.detail_export_send_scheme);

        @StringRes final int title;
        @StringRes final int action;

        ExportFormat(@StringRes int title, @StringRes int action) {
            this.title = title;
            this.action = action;
        }
    }

    private void showExportDialog(String originalText, @StringRes int warning, ExportFormat format, Bundle replayRecord) {
        BottomSheetDialog dialog = new BottomSheetDialog(requireContext(), R.style.Theme_HookIntent_CaptureExportSheet);
        View dialogView = dialog.getLayoutInflater().inflate(R.layout.sheet_capture_export, null);
        dialog.setContentView(dialogView);
        TextView title = dialogView.findViewById(R.id.detail_export_title);
        title.setText(format.title);
        dialogView.findViewById(R.id.detail_export_close).setOnClickListener(view -> dialog.dismiss());
        dialog.getBehavior().setSkipCollapsed(true);
        dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        }
        dialogView.requestFocus();

        EditText commandTextView = dialogView.findViewById(R.id.command_edit_text);
        TextView hintTextView = dialogView.findViewById(R.id.hint_text_view);
        Button copyButton = dialogView.findViewById(R.id.copy_button);
        Button suCodeButton = dialogView.findViewById(R.id.su_code_button);
        suCodeButton.setText(format.action);
        CheckBox enableFeatureCheckbox = dialogView.findViewById(R.id.enable_feature_checkbox);
        Spinner dropdownSpinner = dialogView.findViewById(R.id.dropdown_spinner);
        dropdownSpinner.setEnabled(format == ExportFormat.INTENT_URI);
        enableFeatureCheckbox.setChecked(SharedPreferencesUtils.getBoolean(requireContext(), "detailIsRoot"));

        enableFeatureCheckbox.setOnCheckedChangeListener((buttonView, isChecked1) -> {
            // 将复选框状态存入 SharedPreferences
            SharedPreferencesUtils.putBoolean(requireContext(), "detailIsRoot", isChecked1);
        });

        commandTextView.setText(originalText);

        if (warning != 0) {
            hintTextView.setVisibility(View.VISIBLE);
            hintTextView.setText(warning);
        }

        suCodeButton.setOnClickListener(v -> {
            ReplayFeedback.Attempt attempt = ReplayFeedback.begin(requireContext());
            if (format != ExportFormat.AM) {
                try {
                    String text = commandTextView.getText().toString();
                    String mode = dropdownSpinner.getSelectedItem().toString();
                    boolean privileged = enableFeatureCheckbox.isChecked();
                    suCodeButton.setEnabled(false);
                    com.fourtwo.hookintent.replay.ReplayTasks.fromText(requireContext(), replayRecord, text,
                            format == ExportFormat.INTENT_URI ? IntentPayloadCodec.decode(replayRecord) : null,
                            originalText, (target, error) -> {
                                if (!isAdded() || !suCodeButton.isAttachedToWindow()) return;
                                suCodeButton.setEnabled(true);
                                if (error != null) {
                                    attempt.failed(error);
                                    attempt.announce();
                                } else PermissionManager.startActivity(requireContext(), target, privileged, mode, failure -> {
                                    if (failure == null) attempt.sent();
                                    else attempt.failed(failure);
                                    attempt.announce();
                                });
                            });
                } catch (Exception e) {
                    attempt.failed(e);
                    attempt.announce();
                }
            } else {
                PermissionManager.executeCommand(String.valueOf(commandTextView.getText()),
                        enableFeatureCheckbox.isChecked(), error -> {
                            if (error == null) attempt.sent();
                            else attempt.failed(error);
                            attempt.announce();
                        });
            }
        });

        copyButton.setOnClickListener(v -> {
            ClipboardManager clipboard = (ClipboardManager) requireContext().getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData clip = ClipData.newPlainText("amCommand", commandTextView.getText());
            clipboard.setPrimaryClip(clip);
            Toast.makeText(requireContext(), "已复制到剪贴板", Toast.LENGTH_SHORT).show();
        });

        dialog.show();
    }

    @Override
    public void onPause() {
        super.onPause();
        if (dbManager != null) {
            dbManager.closeDatabase();
        }
    }
}
