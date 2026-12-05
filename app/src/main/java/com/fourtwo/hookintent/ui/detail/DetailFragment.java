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
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.StringRes;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import androidx.core.util.Pair;
import androidx.core.view.MenuProvider;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.Lifecycle;
import androidx.lifecycle.ViewModelProvider;
import androidx.recyclerview.widget.DividerItemDecoration;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.fourtwo.hookintent.utils.AppDialogs;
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
import com.fourtwo.hookintent.replay.ExtrasEditorDialog;
import com.fourtwo.hookintent.replay.IntentReplayAvailability;
import com.fourtwo.hookintent.replay.ReplayFeedback;
import com.fourtwo.hookintent.utils.HashUtil;
import com.fourtwo.hookintent.utils.SharedPreferencesUtils;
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
    private static final String PARCEL_ERROR = "intent_parcel_error";
    private static final String EXTRAS_ERROR = "intentExtras_error";
    private RecyclerView recyclerView;
    private TextView urlTextView;
    private TabLayout tabLayout;
    private LocalDatabaseManager dbManager;
    private JSONObject jsonObject;
    private ItemData itemData = null;
    private String payloadToken;
    private String replayFeedbackKey;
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
        tabTextView.setMovementMethod(new ScrollingMovementMethod());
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
                    tabTextView.setVisibility(View.GONE);
                } else if (tab.getPosition() == 1) {
                    recyclerView.setVisibility(View.GONE);
                    tabTextView.setVisibility(View.VISIBLE);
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

            Map<String, String> dataMap = new HashMap<>();
            Bundle bundle = itemData.getAppBundle();

            Map<String, Object> map = JsonHandler.toMap(bundle);
            jsonObject = new JSONObject();
            try {
                jsonObject.put(Constants.SQL_DATA, new JSONObject(map).toString());
                jsonObject.put(Constants.SQL_HASH, HashUtil.hash(map.toString(), "SHA-256"));
                long captureId = itemData.getCaptureId();
                replayFeedbackKey = captureId > 0 ? "capture:" + captureId
                        : "capture:legacy:" + jsonObject.getString(Constants.SQL_HASH);
            } catch (Exception e) {
                Log.e(TAG, "onCreateView: ", e);
            }
            for (String key : bundle.keySet()) {
                Object value = bundle.get(key);
                dataMap.put(key, value != null ? value.toString() : "null");
            }
            String category = itemData.getCategory();
            NavigationCaptureSource source = NavigationCaptureSource.fromRecord(category, bundle);
            Bundle replay = source == null ? null : bundle.getBundle(Constants.NAVIGATION_REPLAY);
            if (source != null && replay == null) {
                dataMap.put("FunctionCall", source.method());
            }

            List<Pair<String, String>> dataList = new ArrayList<>();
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
                        dataList.add(new Pair<>(key, String.valueOf(arguments.get(key))));
                    }
                }
            }

            for (Map.Entry<String, String> entry : dataMap.entrySet()) {
                if (no_print_keys.contains(entry.getKey())) {
                    continue;
                }
                if (Objects.equals(entry.getValue(), "null")){
                    continue;
                }
                dataList.add(new Pair<>(entry.getKey(), entry.getValue()));
            }

            DetailAdapter adapter = new DetailAdapter(dataList);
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

    private void appendCaptureField(List<Pair<String, String>> rows, Map<String, String> fields,
            String key, @StringRes int label) {
        String value = present(fields.remove(key));
        if (value != null) rows.add(new Pair<>(getString(label), value));
    }

    private void appendPagerTransition(List<Pair<String, String>> rows, Bundle descriptor) {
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
        checkingNativeReplay = navigationRecord() != null;
        checkIntentReplay(view);
        updateReplayStatus(view);
        ReplayFeedback.observe(requireContext(), getViewLifecycleOwner(), () -> updateReplayStatus(view));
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
    private boolean checkingNativeReplay;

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
        checkingNativeReplay = true;
        updateReplayStatus(view);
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
                checkingNativeReplay = false;
                updateReplayStatus(view);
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
                updateReplayStatus(view);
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
            return () -> NavigationReplayDialogs.editInApp(requireActivity(), itemData, descriptor, replayFeedbackKey);
        }

        Intent nativeIntent = nativeReplay;
        return nativeIntent == null ? null
                : () -> editIntentAndReplay(itemData, DataConverter.convertIntentToBundle(nativeIntent),
                        nativeIntent.toUri(Intent.URI_INTENT_SCHEME));
    }

    private void updateReplayStatus(View view) {
        TextView status = view.findViewById(R.id.detail_replay_status);
        CharSequence text = ReplayFeedback.summary(view.getContext(), replayFeedbackKey);
        String reason = "";
        if (itemData != null && "Intent".equals(itemData.getCategory())) {
            reason = intentReplayStatus(itemData.getAppBundle());
        } else {
            Bundle record = navigationRecord();
            if (record != null && replayAction() == null) {
                reason = checkingNativeReplay ? getString(R.string.detail_replay_checking)
                        : getString(R.string.detail_replay_unavailable,
                                NavigationReplayDiagnostics.summary(requireContext(), record));
            }
        }
        if (!reason.isEmpty()) text = text.length() == 0 ? reason : reason + "\n" + text;
        status.setText(text);
        status.setVisibility(text.length() == 0 ? View.GONE : View.VISIBLE);
    }

    private String intentReplayStatus(Bundle record) {
        if (IntentCapturePayload.isPendingObservation(record)) return getString(R.string.detail_capture_pending_observation);
        if (intentReplay == null) return getString(R.string.detail_payload_checking);
        String status;
        if (intentReplay.parcel) {
            int uriLabel = intentReplay.uri == null ? R.string.detail_payload_uri_unavailable
                    : intentReplay.lossyUri ? R.string.detail_payload_uri_lossy : R.string.detail_payload_uri_available;
            status = getString(R.string.detail_payload_with_uri, getString(R.string.detail_payload_full), getString(uriLabel));
        } else {
            status = getString(intentReplay.uri == null ? R.string.detail_payload_metadata_only : R.string.detail_payload_uri_only);
            if (intentReplay.uri != null && intentReplay.lossyUri) {
                status = getString(R.string.detail_payload_with_uri, status, getString(R.string.detail_payload_uri_lossy));
            }
        }
        if (intentReplay.badParcel || present(record.getString(PARCEL_ERROR)) != null) {
            status += "\n" + getString(R.string.detail_payload_parcel_unreadable);
        }
        return status;
    }

    private void editIntentAndReplay(ItemData source, Bundle record, String originalUri) {
        ExtrasEditorDialog.show(requireActivity(), record, edited -> {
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
            ReplayTemplateDialogs.showIntent(requireActivity(), nativeReplay, R.string.navigation_replay_native_title,
                    replayFeedbackKey);
            return true;
        }
        ItemData replay = replayableItem();
        if (replay == null) return false;
        Bundle record = replay.getAppBundle();
        if (id == R.id.detail_copy_am_command && intentReplay != null) {
            AmCommandBuilder.CommandResult command = AmCommandBuilder.buildIntentCommand(record);
            boolean partial = command.hasError || intentReplay.lossyUri
                    || record.containsKey(IntentCapturePayload.URI_ERROR) || record.containsKey(EXTRAS_ERROR);
            showAmCommandDialog(command.command, partial ? R.string.detail_payload_am_lossy : 0, "am命令", record);
        } else if (id == R.id.detail_copy_intent_uri && intentReplay != null && intentReplay.uri != null) {
            showAmCommandDialog(intentReplay.uri, intentReplay.lossyUri ? R.string.detail_payload_uri_lossy : 0,
                    "intentUri", record);
        } else if (id == R.id.detail_copy_scheme_uri && "Scheme".equals(replay.getCategory())) {
            showAmCommandDialog(record.getString("scheme_raw_url"), 0, "schemeUri", record);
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

    /**
     * @param amCommand  命令
     * @param hasError   命令是否异常
     * @param optionName 类型
     */
    @SuppressLint("SetTextI18n")
    private void showAmCommandDialog(String amCommand, @StringRes int warning, String optionName, Bundle replayRecord) {
        final String originalText = amCommand;
        // 使用 LayoutInflater 加载自定义视图
        AlertDialog.Builder dialogBuilder = AppDialogs.builder(requireContext());
        LayoutInflater inflater = LayoutInflater.from(dialogBuilder.getContext());
        View dialogView = inflater.inflate(R.layout.dialog_custom_view, null);

        // 获取视图中的元素
        @SuppressLint({"MissingInflatedId", "LocalSuppress"}) EditText commandTextView = dialogView.findViewById(R.id.command_edit_text);
        @SuppressLint({"MissingInflatedId", "LocalSuppress"}) TextView hintTextView = dialogView.findViewById(R.id.hint_text_view);
        @SuppressLint({"MissingInflatedId", "LocalSuppress"}) Button copyButton = dialogView.findViewById(R.id.copy_button);
        @SuppressLint({"MissingInflatedId", "LocalSuppress"}) Button suCodeButton = dialogView.findViewById(R.id.su_code_button);
        CheckBox enableFeatureCheckbox = dialogView.findViewById(R.id.enable_feature_checkbox);
        Spinner dropdownSpinner = dialogView.findViewById(R.id.dropdown_spinner);
        if (Objects.equals(optionName, "am命令") || Objects.equals(optionName, "schemeUri")) {
            dropdownSpinner.setEnabled(false); // 禁用 Spinner
        }
        enableFeatureCheckbox.setChecked(SharedPreferencesUtils.getBoolean(requireContext(), "detailIsRoot"));

        enableFeatureCheckbox.setOnCheckedChangeListener((buttonView, isChecked1) -> {
            // 将复选框状态存入 SharedPreferences
            SharedPreferencesUtils.putBoolean(requireContext(), "detailIsRoot", isChecked1);
        });

        commandTextView.setText(amCommand); // 确保文本足够长以测试滚动
        commandTextView.setMovementMethod(new ScrollingMovementMethod());

        if (warning != 0) {
            hintTextView.setVisibility(View.VISIBLE);
            hintTextView.setText(warning);
        }

        suCodeButton.setOnClickListener(v -> {
            ReplayFeedback.Attempt attempt = ReplayFeedback.begin(requireContext(), replayFeedbackKey);
            if (!Objects.equals(optionName, "am命令")) {
                try {
                    String text = commandTextView.getText().toString();
                    String mode = dropdownSpinner.getSelectedItem().toString();
                    boolean privileged = enableFeatureCheckbox.isChecked();
                    suCodeButton.setEnabled(false);
                    com.fourtwo.hookintent.replay.ReplayTasks.fromText(requireContext(), replayRecord, text,
                            "intentUri".equals(optionName) ? IntentPayloadCodec.decode(replayRecord) : null,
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

        AlertDialog dialog = dialogBuilder
                .setView(dialogView)
                // .setPositiveButton("关闭", null)
                .create();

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
