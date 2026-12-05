package com.fourtwo.hookintent.ui.blocker;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.view.ViewCompat;
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.fourtwo.hookintent.R;
import com.fourtwo.hookintent.utils.AppInfoHelper;
import com.google.android.material.checkbox.MaterialCheckBox;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public class BlockerExpandableAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    public interface Listener {
        void onDataChanged();
    }

    private static final int TYPE_GROUP = 1;
    private static final int TYPE_RULE = 2;
    private static final int TYPE_ADD_CUSTOM = 3;

    private final List<BlockerGroup> groups = new ArrayList<>();
    private final List<RowItem> rows = new ArrayList<>();
    private final Listener listener;
    private final Runnable addCustomScheme;
    private final Consumer<DeepLinkRule> customSchemeActions;
    private boolean selectedOnly;

    public BlockerExpandableAdapter(Listener listener, Runnable addCustomScheme,
                                    Consumer<DeepLinkRule> customSchemeActions) {
        this.listener = listener;
        this.addCustomScheme = addCustomScheme;
        this.customSchemeActions = customSchemeActions;
    }

    public void setSelectedOnly(boolean selectedOnly) {
        if (this.selectedOnly == selectedOnly) return;
        this.selectedOnly = selectedOnly;
        rebuildRows();
    }

    public void submit(List<BlockerGroup> newGroups) {
        groups.clear();
        if (newGroups != null) {
            groups.addAll(newGroups);
        }
        rebuildRows();
    }

    private void rebuildRows() {
        rows.clear();
        for (BlockerGroup group : groups) {
            if (selectedOnly && group.getSelectedCount() == 0) continue;
            if (group.isCustom() && group.getRules().isEmpty()) {
                rows.add(RowItem.addCustom());
                continue;
            }
            rows.add(RowItem.forGroup(group));
            if (group.isExpanded()) {
                for (DeepLinkRule rule : group.getRules()) {
                    if (!selectedOnly || rule.isSelected()) rows.add(RowItem.forRule(group, rule));
                }
            }
        }
        notifyDataSetChanged();
    }

    private void selectionChanged() {
        rebuildRows();
        if (listener != null) {
            listener.onDataChanged();
        }
    }

    @Override
    public int getItemViewType(int position) {
        return rows.get(position).type;
    }

    @Override
    public int getItemCount() {
        return rows.size();
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        LayoutInflater inflater = LayoutInflater.from(parent.getContext());
        if (viewType == TYPE_GROUP) {
            return new GroupHolder(inflater.inflate(R.layout.item_blocker_group, parent, false));
        }
        if (viewType == TYPE_ADD_CUSTOM) {
            View row = inflater.inflate(R.layout.item_blocker_add_custom, parent, false);
            row.setOnClickListener(v -> addCustomScheme.run());
            return new AddCustomHolder(row);
        }
        return new RuleHolder(inflater.inflate(R.layout.item_blocker_rule, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        RowItem item = rows.get(position);
        if (holder instanceof GroupHolder) {
            bindGroup((GroupHolder) holder, item.group);
        } else if (holder instanceof RuleHolder) {
            bindRule((RuleHolder) holder, item.group, item.rule);
        }
    }

    private void bindGroup(@NonNull GroupHolder holder, @NonNull BlockerGroup group) {
        Context context = holder.itemView.getContext();
        int selected = group.getSelectedCount();
        int total = group.getRules().size();
        boolean expanded = group.isExpanded();
        holder.title.setText(group.getAppName());
        holder.subtitle.setText(group.getPackageName());
        holder.subtitle.setVisibility(group.isCustom() ? View.GONE : View.VISIBLE);
        holder.count.setText(context.getString(R.string.blocker_group_count, selected, total));
        holder.itemView.setActivated(selected > 0);

        if (group.isCustom()) {
            holder.icon.setImageResource(R.drawable.blocker);
        } else {
            holder.icon.setImageDrawable(AppInfoHelper.getAppInfo(context, group.getPackageName()).getAppIcon());
        }

        float downRotation = holder.indicator.getLayoutDirection() == View.LAYOUT_DIRECTION_RTL ? -90f : 90f;
        holder.indicator.setRotation(expanded ? downRotation : 0f);

        int checks = MaterialCheckBox.STATE_UNCHECKED;
        if (selected == total) checks = MaterialCheckBox.STATE_CHECKED;
        else if (selected > 0) checks = MaterialCheckBox.STATE_INDETERMINATE;
        holder.checkBox.setOnCheckedChangeListener(null);
        holder.checkBox.setCheckedState(checks);
        holder.checkBox.setContentDescription(context.getString(R.string.blocker_group_selection_description,
                group.getAppName(), selected, total));
        holder.checkBox.setOnCheckedChangeListener((buttonView, isChecked) -> {
            group.setAllSelected(isChecked);
            selectionChanged();
        });

        holder.itemView.setOnClickListener(v -> {
            group.toggleExpanded();
            rebuildRows();
        });
        ViewCompat.replaceAccessibilityAction(holder.itemView, AccessibilityActionCompat.ACTION_CLICK,
                context.getString(expanded ? R.string.blocker_group_collapse : R.string.blocker_group_expand),
                (view, args) -> view.performClick());
    }

    private void bindRule(@NonNull RuleHolder holder, @NonNull BlockerGroup group,
                          @NonNull DeepLinkRule rule) {
        holder.title.setText(rule.getScheme());
        holder.itemView.setActivated(rule.isSelected());
        holder.checkBox.setContentDescription(rule.getScheme());

        holder.checkBox.setOnCheckedChangeListener(null);
        holder.checkBox.setChecked(rule.isSelected());
        holder.checkBox.setOnCheckedChangeListener((buttonView, isChecked) -> {
            rule.setSelected(isChecked);
            selectionChanged();
        });

        holder.itemView.setOnClickListener(v -> {
            rule.setSelected(!rule.isSelected());
            selectionChanged();
        });

        boolean isCustom = group.isCustom();
        View.OnLongClickListener actions = isCustom ? v -> {
            customSchemeActions.accept(rule);
            return true;
        } : null;
        holder.itemView.setOnLongClickListener(actions);
        holder.itemView.setLongClickable(isCustom);
        holder.checkBox.setOnLongClickListener(actions);
        holder.checkBox.setLongClickable(isCustom);
    }

    private static class RowItem {
        final int type;
        final BlockerGroup group;
        final DeepLinkRule rule;

        private RowItem(int type, BlockerGroup group, DeepLinkRule rule) {
            this.type = type;
            this.group = group;
            this.rule = rule;
        }

        static RowItem forGroup(BlockerGroup group) {
            return new RowItem(TYPE_GROUP, group, null);
        }

        static RowItem forRule(BlockerGroup group, DeepLinkRule rule) {
            return new RowItem(TYPE_RULE, group, rule);
        }

        static RowItem addCustom() {
            return new RowItem(TYPE_ADD_CUSTOM, null, null);
        }
    }

    static class AddCustomHolder extends RecyclerView.ViewHolder {
        AddCustomHolder(@NonNull View itemView) {
            super(itemView);
        }
    }

    static class GroupHolder extends RecyclerView.ViewHolder {
        final MaterialCheckBox checkBox;
        final ImageView icon;
        final TextView title;
        final TextView subtitle;
        final TextView count;
        final ImageView indicator;

        GroupHolder(@NonNull View itemView) {
            super(itemView);
            checkBox = itemView.findViewById(R.id.check_group);
            icon = itemView.findViewById(R.id.icon_group);
            title = itemView.findViewById(R.id.text_group_title);
            subtitle = itemView.findViewById(R.id.text_group_subtitle);
            count = itemView.findViewById(R.id.text_group_count);
            indicator = itemView.findViewById(R.id.blocker_group_chevron);
        }
    }

    static class RuleHolder extends RecyclerView.ViewHolder {
        final CheckBox checkBox;
        final TextView title;

        RuleHolder(@NonNull View itemView) {
            super(itemView);
            checkBox = itemView.findViewById(R.id.check_rule);
            title = itemView.findViewById(R.id.text_rule_title);
        }
    }
}