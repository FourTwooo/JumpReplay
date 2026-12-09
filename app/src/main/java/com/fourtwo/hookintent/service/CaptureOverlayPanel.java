package com.fourtwo.hookintent.service;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.os.LocaleList;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.fourtwo.hookintent.R;
import com.fourtwo.hookintent.base.IntentCapturePayload;
import com.fourtwo.hookintent.data.ItemData;
import com.fourtwo.hookintent.utils.AppDialogs;
import com.fourtwo.hookintent.utils.SwipeDeleteCallback;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class CaptureOverlayPanel extends FrameLayout {
    public interface Actions {
        void onToggleCapture();
        void onClear();
        void onOpenDetails(ItemData item);
        void onEdit(ItemData item);
        void onRemove(ItemData item);
        void onLoadMore();
    }

    private final Actions actions;
    private final boolean preview;
    private final View surface;
    private final View header;
    private final View statusDot;
    private final TextView status;
    private final TextView count;
    private final View empty;
    private final ImageButton toggle;
    private final ImageButton clear;
    private final RecyclerView records;
    private final LinearLayoutManager layout;
    private final RecordAdapter adapter;
    private final Rect previewViewport = new Rect();
    private int logicalWidth;
    private int logicalHeight;
    private boolean hasPreviewViewport;
    private boolean capturing;
    private List<ItemData> submitted = Collections.emptyList();
    private boolean hasMore;
    private int requestedAtSize = -1;

    public CaptureOverlayPanel(@NonNull Context context, @NonNull Actions actions) {
        this(themedContext(context), actions, false);
    }

    private CaptureOverlayPanel(Context themed, Actions actions, boolean preview) {
        super(themed);
        this.actions = actions;
        this.preview = preview;
        setClipChildren(false);
        setElevation(AppDialogs.dp(themed, 8));
        surface = LayoutInflater.from(themed).inflate(R.layout.capture_overlay_panel, this, false);
        surface.setBackgroundResource(R.drawable.capture_overlay_surface);
        surface.setClipToOutline(true);
        surface.setElevation(getElevation());
        surface.setPivotX(0f);
        surface.setPivotY(0f);
        addView(surface, new FrameLayout.LayoutParams(
                LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.TOP | Gravity.LEFT));
        header = findViewById(R.id.capture_overlay_header);
        statusDot = findViewById(R.id.capture_overlay_status_dot);
        status = findViewById(R.id.capture_overlay_status);
        count = findViewById(R.id.capture_overlay_count);
        empty = findViewById(R.id.capture_overlay_empty);
        toggle = findViewById(R.id.capture_overlay_toggle);
        clear = findViewById(R.id.capture_overlay_clear);
        records = findViewById(R.id.capture_overlay_records);
        layout = new LinearLayoutManager(themed);
        adapter = new RecordAdapter();
        records.setLayoutManager(layout);
        records.setAdapter(adapter);
        records.setItemAnimator(null);
        if (preview) {
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
            return;
        }
        toggle.setOnClickListener(view -> actions.onToggleCapture());
        clear.setOnClickListener(view -> actions.onClear());
        new ItemTouchHelper(new SwipeDeleteCallback(themed) {
            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder holder, int direction) {
                ItemData item = ((RecordHolder) holder).item;
                if (item != null) actions.onRemove(item);
            }
        }).attachToRecyclerView(records);
        records.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView view, int dx, int dy) {
                maybeLoadMore();
            }
        });
    }

    public void setLogicalSize(int width, int height) {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Invalid capture panel size");
        if (logicalWidth == width && logicalHeight == height) return;
        logicalWidth = width;
        logicalHeight = height;
        ViewGroup.LayoutParams params = surface.getLayoutParams();
        params.width = width;
        params.height = height;
        surface.setLayoutParams(params);
        applyViewport();
    }

    /** Draws the fixed logical panel within the preview window without relaying out its contents. */
    public void setPreviewViewport(int left, int top, int width, int height) {
        hasPreviewViewport = true;
        previewViewport.set(left, top, left + width, top + height);
        applyViewport();
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        applyViewport();
    }

    private void applyViewport() {
        if (logicalWidth <= 0 || logicalHeight <= 0) return;
        float width = hasPreviewViewport ? previewViewport.width() : getWidth();
        float height = hasPreviewViewport ? previewViewport.height() : getHeight();
        if (width <= 0f || height <= 0f) return;
        surface.setScaleX(width / logicalWidth);
        surface.setScaleY(height / logicalHeight);
        surface.setTranslationX(hasPreviewViewport ? previewViewport.left : 0f);
        surface.setTranslationY(hasPreviewViewport ? previewViewport.top : 0f);
    }

    void setPanelVisible(boolean visible) {
        surface.setAlpha(visible ? 1f : 0f);
    }

    public CaptureOverlayPanel snapshotForResize() {
        records.stopScroll();
        CaptureOverlayPanel snapshot = new CaptureOverlayPanel(getContext(), actions, true);
        snapshot.setLogicalSize(logicalWidth, logicalHeight);
        snapshot.render(capturing, adapter.getCurrentList(), hasMore);
        snapshot.count.setText(count.getText());
        snapshot.count.setContentDescription(count.getContentDescription());
        snapshot.empty.setVisibility(empty.getVisibility());
        snapshot.records.setVisibility(records.getVisibility());
        snapshot.clear.setEnabled(clear.isEnabled());
        snapshot.clear.setAlpha(clear.getAlpha());
        int firstVisible = layout.findFirstVisibleItemPosition();
        View first = layout.findViewByPosition(firstVisible);
        if (first != null) {
            int offset = layout.getDecoratedTop(first) - records.getPaddingTop();
            snapshot.layout.scrollToPositionWithOffset(firstVisible, offset);
        }
        return snapshot;
    }

    private static Context themedContext(Context context) {
        if (Build.VERSION.SDK_INT < 33) {
            String languageTags = AppCompatDelegate.getApplicationLocales().toLanguageTags();
            if (!languageTags.isEmpty()) {
                Configuration overrides = new Configuration();
                overrides.setLocales(LocaleList.forLanguageTags(languageTags));
                context = context.createConfigurationContext(overrides);
            }
        }
        return AppDialogs.context(context);
    }

    public View dragHandle() {
        return header;
    }

    public View resizeHandle(boolean left) {
        return findViewById(left ? R.id.capture_overlay_resize_left : R.id.capture_overlay_resize_right);
    }

    public void setResizeHighlight(boolean left, boolean highlighted) {
        View handle = resizeHandle(left);
        if (handle.isActivated() == highlighted) return;
        handle.setActivated(highlighted);
        View grip = findViewById(left ? R.id.capture_overlay_grip_left : R.id.capture_overlay_grip_right);
        grip.animate().cancel();
        if (highlighted) grip.setAlpha(1f);
        else grip.animate().alpha(0.76f).setDuration(120L).start();
    }

    public void render(boolean capturing, @NonNull List<ItemData> items, boolean hasMore) {
        this.capturing = capturing;
        this.hasMore = hasMore;
        if (!hasMore || submitted.size() != items.size()) requestedAtSize = -1;
        boolean isEmpty = items.isEmpty();
        statusDot.setAlpha(capturing ? 1f : 0.42f);
        status.setText(capturing ? R.string.capture_running : R.string.capture_overlay_paused);
        toggle.setImageResource(capturing ? android.R.drawable.ic_media_pause : android.R.drawable.ic_media_play);
        toggle.setContentDescription(getContext().getText(
                capturing ? R.string.capture_pause : R.string.capture_overlay_start_label));
        clear.setEnabled(!isEmpty);
        clear.setAlpha(isEmpty ? 0.48f : 1f);
        int size = items.size();
        count.setText(hasMore ? getContext().getString(R.string.capture_overlay_count_more, size) : Integer.toString(size));
        count.setContentDescription(hasMore
                ? getContext().getString(R.string.capture_overlay_count_more_description, size)
                : getResources().getQuantityString(R.plurals.capture_overlay_count_description, size, size));
        empty.setVisibility(isEmpty ? View.VISIBLE : View.GONE);
        records.setVisibility(isEmpty ? View.INVISIBLE : View.VISIBLE);
        if (submitted.equals(items)) return;
        boolean followNewest = layout.findFirstVisibleItemPosition() <= 0;
        submitted = new ArrayList<>(items);
        adapter.submitList(submitted, () -> {
            if (preview) return;
            if (followNewest && layout.findFirstVisibleItemPosition() <= 1) records.scrollToPosition(0);
            records.post(this::maybeLoadMore);
        });
    }

    private void maybeLoadMore() {
        int size = adapter.getItemCount();
        int last = layout.findLastVisibleItemPosition();
        if (!hasMore || size != submitted.size() || requestedAtSize == size || last < 0 || last < size - 3) return;
        requestedAtSize = size;
        records.post(() -> {
            if (hasMore && requestedAtSize == size && getWindowToken() != null) actions.onLoadMore();
        });
    }

    private final class RecordAdapter extends ListAdapter<ItemData, RecordHolder> {
        RecordAdapter() {
            super(new DiffUtil.ItemCallback<ItemData>() {
                @Override
                public boolean areItemsTheSame(@NonNull ItemData first, @NonNull ItemData second) {
                    return first.getCaptureId() == second.getCaptureId();
                }

                @Override
                public boolean areContentsTheSame(@NonNull ItemData first, @NonNull ItemData second) {
                    return first.getAppName().equals(second.getAppName())
                            && first.getItem_from().equals(second.getItem_from())
                            && first.getItem_data().equals(second.getItem_data())
                            && first.getTimestamp().equals(second.getTimestamp())
                            && first.getCategory().equals(second.getCategory());
                }
            });
            setHasStableIds(true);
        }

        @Override
        public long getItemId(int position) {
            return getItem(position).getCaptureId();
        }

        @NonNull
        @Override
        public RecordHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            View row = LayoutInflater.from(parent.getContext()).inflate(R.layout.capture_overlay_row, parent, false);
            return new RecordHolder(row);
        }

        @Override
        public void onBindViewHolder(@NonNull RecordHolder holder, int position) {
            holder.bind(getItem(position));
        }
    }

    private final class RecordHolder extends RecyclerView.ViewHolder {
        private final ImageView icon;
        private final TextView name;
        private final TextView preview;
        private final TextView parameters;
        private final TextView category;
        private final TextView timestamp;
        private ItemData item;

        RecordHolder(@NonNull View row) {
            super(row);
            icon = row.findViewById(R.id.capture_overlay_app_icon);
            name = row.findViewById(R.id.capture_overlay_app_name);
            preview = row.findViewById(R.id.capture_overlay_preview);
            parameters = row.findViewById(R.id.capture_overlay_parameters);
            category = row.findViewById(R.id.capture_overlay_category);
            timestamp = row.findViewById(R.id.capture_overlay_timestamp);
            if (CaptureOverlayPanel.this.preview) return;
            row.setOnClickListener(view -> actions.onOpenDetails(item));
            row.setOnLongClickListener(view -> {
                actions.onEdit(item);
                return true;
            });
            ViewCompat.setScreenReaderFocusable(row, true);
            ViewCompat.replaceAccessibilityAction(row, AccessibilityActionCompat.ACTION_CLICK,
                    getContext().getString(R.string.capture_overlay_details_action),
                    (view, arguments) -> view.performClick());
            ViewCompat.replaceAccessibilityAction(row, AccessibilityActionCompat.ACTION_LONG_CLICK,
                    getContext().getString(R.string.capture_overlay_edit_action),
                    (view, arguments) -> view.performLongClick());
            ViewCompat.addAccessibilityAction(row, getContext().getString(R.string.capture_overlay_delete_action),
                    (view, arguments) -> {
                        actions.onRemove(item);
                        return true;
                    });
        }

        void bind(ItemData value) {
            item = value;
            Drawable appIcon = value.getIcon();
            if (CaptureOverlayPanel.this.preview && appIcon != null) {
                Drawable.ConstantState state = appIcon.getConstantState();
                appIcon = state == null ? null : state.newDrawable(icon.getResources()).mutate();
            }
            if (appIcon == null) icon.setImageResource(android.R.drawable.sym_def_app_icon);
            else icon.setImageDrawable(appIcon);
            name.setText(value.getAppName().isEmpty() ? getContext().getString(R.string.capture_overlay_unknown_app) : value.getAppName());
            timestamp.setText(value.getTimestamp());
            category.setText(value.getCategory());
            String target = value.getItem_from();
            String stage = pendingStage(value);
            if (!stage.isEmpty()) target = target.isEmpty() ? stage : stage + " · " + target;
            preview.setText(target);
            String data = value.getItem_data();
            parameters.setVisibility(data.isEmpty() ? View.GONE : View.VISIBLE);
            parameters.setText(data);
        }
    }

    private String pendingStage(ItemData item) {
        Bundle bundle = item.getAppBundle();
        String stage = bundle == null ? null : bundle.getString(IntentCapturePayload.STAGE);
        if (IntentCapturePayload.PENDING_CREATED.equals(stage)) {
            return getContext().getString(R.string.detail_capture_pending_created);
        }
        if (IntentCapturePayload.PENDING_TRIGGERED.equals(stage)) {
            return getContext().getString(R.string.detail_capture_pending_triggered);
        }
        return "";
    }
}
