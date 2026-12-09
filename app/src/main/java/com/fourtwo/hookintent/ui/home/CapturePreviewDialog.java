package com.fourtwo.hookintent.ui.home;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.fourtwo.hookintent.R;
import com.fourtwo.hookintent.data.ItemData;
import com.fourtwo.hookintent.ui.detail.DetailValueFormatter;
import com.fourtwo.hookintent.utils.AppDialogs;

import org.json.JSONArray;

import java.util.List;

final class CapturePreviewDialog {
    private static final int MAX_SECTION_LENGTH = 16 * 1024;

    private CapturePreviewDialog() { }

    static void show(Context context, ItemData item) {
        AlertDialog.Builder builder = AppDialogs.builder(context);
        View content = LayoutInflater.from(builder.getContext()).inflate(R.layout.dialog_capture_preview, null, false);
        String route = item.getItem_from();
        String data = formattedData(item);
        showSection(content, R.id.capture_preview_route_section, R.id.capture_preview_route, route);
        showSection(content, R.id.capture_preview_data_section, R.id.capture_preview_data, data);
        content.findViewById(R.id.capture_preview_empty).setVisibility(
                route.isEmpty() && data.isEmpty() ? View.VISIBLE : View.GONE);
        content.findViewById(R.id.capture_preview_truncated).setVisibility(
                route.length() > MAX_SECTION_LENGTH || data.length() > MAX_SECTION_LENGTH ? View.VISIBLE : View.GONE);
        builder.setTitle(context.getString(R.string.capture_preview_title, item.getCategory()))
                .setView(content)
                .setPositiveButton(R.string.library_close, null)
                .show();
    }

    static String formattedData(ItemData item) {
        Bundle capture = item.getAppBundle();
        if (capture != null && "Intent".equals(item.getCategory())) {
            Object extras = capture.get("intentExtras");
            if (extras instanceof List && !((List<?>) extras).isEmpty()
                    || extras instanceof JSONArray && ((JSONArray) extras).length() > 0) {
                return DetailValueFormatter.format("intentExtras", extras);
            }
        }
        return DetailValueFormatter.format("data", item.getItem_data());
    }

    private static void showSection(View content, int sectionId, int textId, String text) {
        content.findViewById(sectionId).setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
        TextView textView = content.findViewById(textId);
        if (text.length() > MAX_SECTION_LENGTH) {
            int end = MAX_SECTION_LENGTH;
            if (Character.isHighSurrogate(text.charAt(end - 1))) end--;
            text = text.substring(0, end) + "…";
        }
        textView.setText(text);
    }
}
