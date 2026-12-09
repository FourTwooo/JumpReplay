package com.fourtwo.hookintent.ui.detail;

import android.animation.ValueAnimator;
import android.annotation.SuppressLint;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.text.Layout;
import android.text.TextUtils;
import android.util.SparseBooleanArray;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.util.Pair;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.fourtwo.hookintent.utils.AppDialogs;
import com.fourtwo.hookintent.R;

import java.util.List;

public class DetailAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    private static final int TYPE_NORMAL = 0;
    private static final int TYPE_SEPARATOR = 1;
    private static final int PREVIEW_LINES = 3;

    private final SparseBooleanArray expandedRows = new SparseBooleanArray();

    private final List<? extends Pair<String, ?>> dataList;
    private final int flagsPosition;
    private final DetailIntentFlags flags;

    public DetailAdapter(List<? extends Pair<String, ?>> dataList) {
        this(dataList, null, RecyclerView.NO_POSITION, null);
    }

    DetailAdapter(List<? extends Pair<String, ?>> dataList, int[] restoredRows,
                  int flagsPosition, @Nullable DetailIntentFlags flags) {
        this.dataList = dataList;
        this.flagsPosition = flagsPosition;
        this.flags = flags;
        if (restoredRows != null) {
            for (int row : restoredRows) {
                if (row >= 0 && row < dataList.size() && getItemViewType(row) == TYPE_NORMAL) {
                    expandedRows.put(row, true);
                }
            }
        }
    }

    int[] expandedRows() {
        int[] rows = new int[expandedRows.size()];
        for (int i = 0; i < rows.length; i++) rows[i] = expandedRows.keyAt(i);
        return rows;
    }

    @Override
    public int getItemViewType(int position) {
        Pair<String, ?> item = dataList.get(position);
        if ("separator".equals(item.first)) {
            return TYPE_SEPARATOR;
        } else {
            return TYPE_NORMAL;
        }
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        if (viewType == TYPE_SEPARATOR) {
            View view = new View(parent.getContext());
            view.setLayoutParams(new RecyclerView.LayoutParams(
                    RecyclerView.LayoutParams.MATCH_PARENT,
                    1  // Set height for the separator
            ));
            view.setBackgroundResource(R.color.screen_border);  // Set a different color for separator
            return new SeparatorViewHolder(view);
        } else {
            View view = LayoutInflater.from(parent.getContext()).inflate(R.layout.detail_item_data, parent, false);
            return new DataViewHolder(view);
        }
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        if (holder.getItemViewType() == TYPE_NORMAL) {
            Pair<String, ?> data = dataList.get(position);
            DataViewHolder dataHolder = (DataViewHolder) holder;
            dataHolder.keyTextView.setText(data.first);
            dataHolder.bindValue(DetailValueFormatter.format(data.first, data.second),
                    expandedRows.get(position), position == flagsPosition ? flags : null);

            // Set long press listener for copying data
            dataHolder.itemView.setOnLongClickListener(v -> {
                AlertDialog.Builder builder = AppDialogs.builder(v.getContext());
                builder.setTitle("选择要复制的内容")
                        .setItems(new String[]{"复制 Key", "复制 Value"}, (dialog, which) -> {
                            ClipboardManager clipboard = (ClipboardManager) v.getContext().getSystemService(Context.CLIPBOARD_SERVICE);
                            if (clipboard != null) {
                                String textToCopy = which == 0 ? data.first : String.valueOf(data.second);
                                ClipData clip = ClipData.newPlainText("Detail Data", textToCopy);
                                clipboard.setPrimaryClip(clip);
                                Toast.makeText(v.getContext(), "已复制到剪贴板", Toast.LENGTH_SHORT).show();
                            }
                        });
                builder.show();
                return true;
            });

            // Set touch listener for touch feedback
            dataHolder.itemView.setOnTouchListener(new View.OnTouchListener() {

                @SuppressLint("ClickableViewAccessibility")
                @Override
                public boolean onTouch(View v, MotionEvent event) {
                    int normalColor = androidx.core.content.ContextCompat.getColor(v.getContext(), R.color.screen_bg);
                    int pressedColor = androidx.core.content.ContextCompat.getColor(v.getContext(), R.color.screen_pressed);
                    switch (event.getAction()) {
                        case MotionEvent.ACTION_DOWN:
                            startColorAnimation(dataHolder.itemView, normalColor, pressedColor);
                            break;
                        case MotionEvent.ACTION_UP:
                        case MotionEvent.ACTION_CANCEL:
                            startColorAnimation(dataHolder.itemView, pressedColor, normalColor);
                            break;
                    }
                    return false;
                }
            });
        }
    }

    @Override
    public int getItemCount() {
        return dataList.size();
    }

    final class DataViewHolder extends RecyclerView.ViewHolder {
        private final TextView keyTextView;
        private final TextView valueTextView;
        private final TextView foldToggle;
        private boolean expanded;
        private DetailIntentFlags flagDetails;

        DataViewHolder(@NonNull View itemView) {
            super(itemView);
            keyTextView = itemView.findViewById(R.id.keyTextView);
            valueTextView = itemView.findViewById(R.id.valueTextView);
            foldToggle = itemView.findViewById(R.id.detail_value_toggle);
            itemView.setOnClickListener(view -> openValue());
            valueTextView.addOnLayoutChangeListener((view, left, top, right, bottom,
                    oldLeft, oldTop, oldRight, oldBottom) -> updateToggle());
        }

        void bindValue(String value, boolean expanded, @Nullable DetailIntentFlags flagDetails) {
            this.flagDetails = flagDetails;
            updateDisclosure(false);
            valueTextView.setText(value);
            setExpanded(expanded);
            valueTextView.requestLayout();
        }

        private void setExpanded(boolean expanded) {
            this.expanded = expanded;
            valueTextView.setEllipsize(expanded ? null : TextUtils.TruncateAt.END);
            valueTextView.setMaxLines(expanded ? Integer.MAX_VALUE : PREVIEW_LINES);
        }

        private void openValue() {
            int position = getBindingAdapterPosition();
            if (position == RecyclerView.NO_POSITION || foldToggle.getVisibility() != View.VISIBLE) return;
            if (flagDetails != null) {
                flagDetails.show(itemView.getContext());
                return;
            }
            setExpanded(!expanded);
            if (expanded) expandedRows.put(position, true);
            else expandedRows.delete(position);
            updateDisclosure(true);
        }

        private void updateToggle() {
            Layout layout = valueTextView.getLayout();
            if (layout == null || layout.getLineCount() < PREVIEW_LINES) {
                updateDisclosure(false);
                return;
            }
            int lines = layout.getLineCount();
            boolean overflow = lines > PREVIEW_LINES || layout.getEllipsisCount(lines - 1) > 0
                    || layout.getLineEnd(lines - 1) < valueTextView.length();
            updateDisclosure(overflow);
        }

        private void updateDisclosure(boolean overflow) {
            boolean hasAction = flagDetails != null || overflow;
            boolean wasVisible = foldToggle.getVisibility() == View.VISIBLE;
            if (wasVisible != hasAction) foldToggle.setVisibility(hasAction ? View.VISIBLE : View.GONE);
            if (itemView.isClickable() != hasAction) itemView.setClickable(hasAction);
            AccessibilityNodeInfoCompat.AccessibilityActionCompat action =
                    AccessibilityNodeInfoCompat.AccessibilityActionCompat.ACTION_CLICK;
            if (!hasAction) {
                if (wasVisible) ViewCompat.removeAccessibilityAction(itemView, action.getId());
                return;
            }
            int actionLabel = R.string.detail_intent_flags_explain;
            if (flagDetails == null) {
                actionLabel = expanded ? R.string.detail_collapse_value : R.string.detail_expand_value;
            }
            String label = itemView.getResources().getString(actionLabel);
            if (!wasVisible || !TextUtils.equals(foldToggle.getText(), label)) {
                foldToggle.setText(label);
                ViewCompat.replaceAccessibilityAction(itemView, action, label,
                        (view, unused) -> view.performClick());
            }
        }
    }

    static class SeparatorViewHolder extends RecyclerView.ViewHolder {
        public SeparatorViewHolder(@NonNull View itemView) {
            super(itemView);
        }
    }

    private void startColorAnimation(View view, int startColor, int endColor) {
        ValueAnimator animator = null;
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.LOLLIPOP) {
            animator = ValueAnimator.ofArgb(startColor, endColor);
        }
        assert animator != null;
        animator.setDuration(300); // Animation duration in milliseconds
        animator.addUpdateListener(animation -> view.setBackgroundColor((int) animation.getAnimatedValue()));
        animator.start();
    }
}
