package com.fourtwo.hookintent.ui.home;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.res.ColorStateList;
import android.os.Bundle;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.core.os.ConfigurationCompat;
import androidx.core.view.ViewCompat;
import androidx.recyclerview.widget.RecyclerView;

import com.fourtwo.hookintent.R;
import com.fourtwo.hookintent.service.CaptureDiagnostics;
import com.fourtwo.hookintent.utils.AppInfoHelper;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

final class ConnectedClientsAdapter extends RecyclerView.Adapter<ConnectedClientsAdapter.AppHolder> {
    private List<AppGroup> groups = Collections.emptyList();
    private final Set<String> expandedProcesses = new HashSet<>();

    @SuppressLint("NotifyDataSetChanged")
    void setConnectedClients(List<Bundle> connectedClients) {
        Map<String, AppGroup> byPackage = new LinkedHashMap<>();
        Set<String> connectedProcesses = new HashSet<>();
        for (Bundle client : connectedClients) {
            String packageName = client.getString("packageName", "");
            AppGroup group = byPackage.computeIfAbsent(packageName, AppGroup::new);
            group.processes.add(client);
            connectedProcesses.add(processKey(client));
        }
        groups = new ArrayList<>(byPackage.values());
        for (AppGroup group : groups) {
            group.processes.sort(Comparator.comparing(client -> !group.packageName.equals(client.getString("processName"))));
        }
        expandedProcesses.retainAll(connectedProcesses);
        notifyDataSetChanged();
    }

    @NonNull
    @Override
    public AppHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        return new AppHolder(LayoutInflater.from(parent.getContext()).inflate(
                R.layout.dialog_custom_services_list, parent, false));
    }

    @Override
    public void onBindViewHolder(@NonNull AppHolder holder, int position) {
        Context context = holder.itemView.getContext();
        AppGroup group = groups.get(position);
        AppInfoHelper.AppInfo app = AppInfoHelper.getAppInfo(context, group.packageName);
        holder.icon.setImageDrawable(app.getAppIcon());
        holder.name.setText(group.packageName.isEmpty()
                ? context.getString(R.string.connected_apps_app_unknown) : app.getAppName());
        holder.packageName.setText(group.packageName);
        holder.packageName.setVisibility(group.packageName.isEmpty() ? View.GONE : View.VISIBLE);

        while (holder.processViews.size() > group.processes.size()) {
            int last = holder.processViews.size() - 1;
            holder.processes.removeView(holder.processViews.remove(last).row);
        }
        while (holder.processViews.size() < group.processes.size()) {
            View row = LayoutInflater.from(context).inflate(R.layout.item_connected_process, holder.processes, false);
            holder.processViews.add(new ProcessViews(row));
            holder.processes.addView(row);
        }
        for (int index = 0; index < group.processes.size(); index++) {
            bindProcess(holder.processViews.get(index), group.packageName, group.processes.get(index));
        }
    }

    private void bindProcess(ProcessViews views, String packageName, Bundle client) {
        Context context = views.row.getContext();
        String process = client.getString("processName", "");
        if (process.isEmpty()) {
            views.name.setText(R.string.connected_apps_process_unknown);
        } else if (process.equals(packageName)) {
            views.name.setText(R.string.connected_apps_main_process);
        } else {
            views.name.setText(process.startsWith(packageName + ":") ? process.substring(packageName.length()) : process);
        }

        String state = client.getString(CaptureDiagnostics.STATE, "");
        int status;
        switch (state) {
            case CaptureDiagnostics.ACTIVE: status = R.string.connected_apps_capture_active; break;
            case CaptureDiagnostics.GLOBAL_PAUSED: status = R.string.connected_apps_capture_global_paused; break;
            case CaptureDiagnostics.PROCESS_PAUSED: status = R.string.connected_apps_capture_process_paused; break;
            default: status = R.string.connected_apps_capture_unknown;
        }
        boolean active = CaptureDiagnostics.ACTIVE.equals(state);
        views.state.setText(status);
        views.state.setTextColor(ContextCompat.getColor(context,
                active ? R.color.connected_apps_active_text : R.color.dialog_secondary));
        ViewCompat.setBackgroundTintList(views.state, ColorStateList.valueOf(ContextCompat.getColor(context,
                active ? R.color.connected_apps_active_surface : R.color.dialog_surface)));

        long receivedAt = client.getLong(CaptureDiagnostics.LAST_RECEIVED_AT);
        views.received.setText(receivedAt > 0
                ? context.getString(R.string.connected_apps_received, timestamp(context, receivedAt))
                : context.getString(R.string.connected_apps_received_none));

        String error = client.getString(CaptureDiagnostics.LAST_UPLOAD_ERROR, "");
        views.error.setVisibility(error.isEmpty() ? View.GONE : View.VISIBLE);
        if (!error.isEmpty()) {
            int errorLabel;
            switch (error) {
                case CaptureDiagnostics.DELIVERY_ERROR: errorLabel = R.string.connected_apps_error_delivery; break;
                case CaptureDiagnostics.QUEUE_ERROR: errorLabel = R.string.connected_apps_error_queue; break;
                default: errorLabel = R.string.connected_apps_error_unknown;
            }
            String errorText = context.getString(errorLabel);
            long errorAt = client.getLong(CaptureDiagnostics.LAST_UPLOAD_ERROR_AT);
            views.error.setText(errorAt > 0 ? context.getString(R.string.connected_apps_error_with_time,
                    errorText, timestamp(context, errorAt)) : errorText);
        }

        List<String> details = new ArrayList<>();
        if (!process.isEmpty()) details.add(context.getString(R.string.connected_apps_process_full, process));
        int uid = client.getInt("uid", -1);
        if (uid >= 0) details.add(context.getString(R.string.connected_apps_uid, uid));
        String className = client.getString("className", "");
        if (!className.isEmpty()) details.add(context.getString(R.string.connected_apps_class, className));
        if (error.isEmpty()) details.add(context.getString(R.string.connected_apps_error_none));
        views.details.setText(TextUtils.join("\n", details));

        String key = processKey(client);
        views.setExpanded(expandedProcesses.contains(key));
        views.summary.setOnClickListener(view -> {
            boolean expanded = expandedProcesses.add(key);
            if (!expanded) expandedProcesses.remove(key);
            views.setExpanded(expanded);
        });
    }

    private static String processKey(Bundle client) {
        return client.getString("packageName", "") + '/' + client.getInt("uid", -1)
                + '/' + client.getString("processName", "");
    }

    private static String timestamp(Context context, long time) {
        Locale locale = ConfigurationCompat.getLocales(context.getResources().getConfiguration()).get(0);
        if (locale == null) locale = Locale.getDefault();
        DateFormat formatter = DateUtils.isToday(time)
                ? DateFormat.getTimeInstance(DateFormat.MEDIUM, locale)
                : DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM, locale);
        return formatter.format(new Date(time));
    }

    @Override public int getItemCount() { return groups.size(); }

    private static final class AppGroup {
        final String packageName;
        final List<Bundle> processes = new ArrayList<>();
        AppGroup(String packageName) { this.packageName = packageName; }
    }

    static final class AppHolder extends RecyclerView.ViewHolder {
        final ImageView icon;
        final TextView name;
        final TextView packageName;
        final LinearLayout processes;
        final List<ProcessViews> processViews = new ArrayList<>();

        AppHolder(View row) {
            super(row);
            icon = row.findViewById(R.id.connected_app_icon);
            name = row.findViewById(R.id.connected_app_name);
            packageName = row.findViewById(R.id.connected_app_package);
            processes = row.findViewById(R.id.connected_app_processes);
        }
    }

    private static final class ProcessViews {
        final View row;
        final View summary;
        final ImageView chevron;
        final TextView name;
        final TextView state;
        final TextView received;
        final TextView error;
        final TextView details;

        ProcessViews(View row) {
            this.row = row;
            summary = row.findViewById(R.id.connected_process_summary);
            chevron = row.findViewById(R.id.connected_process_chevron);
            name = row.findViewById(R.id.connected_process_name);
            state = row.findViewById(R.id.connected_process_state);
            received = row.findViewById(R.id.connected_process_received);
            error = row.findViewById(R.id.connected_process_error);
            details = row.findViewById(R.id.connected_process_details);
            ViewCompat.setScreenReaderFocusable(summary, true);
        }

        void setExpanded(boolean expanded) {
            details.setVisibility(expanded ? View.VISIBLE : View.GONE);
            chevron.setRotation(expanded ? 180f : 0f);
            ViewCompat.setStateDescription(summary, row.getContext().getString(expanded
                    ? R.string.connected_apps_details_expanded : R.string.connected_apps_details_collapsed));
        }
    }
}
