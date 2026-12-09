package com.fourtwo.hookintent.library;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.widget.AppCompatEditText;
import androidx.fragment.app.FragmentActivity;

import com.fourtwo.hookintent.R;
import com.fourtwo.hookintent.ui.replay.ReplayTemplateDialogs;
import com.fourtwo.hookintent.utils.AppDialogs;

/** Shared name, type, and value rows for Intent parameter forms. */
final class IntentParameterTable {
    private final FragmentActivity owner;
    private final Context theme;
    private final LayoutInflater inflater;
    private final LinearLayout form;

    IntentParameterTable(FragmentActivity owner, Context theme, LayoutInflater inflater, LinearLayout form) {
        this.owner = owner;
        this.theme = theme;
        this.inflater = inflater;
        this.form = form;
    }

    AppCompatEditText input(String name, String type, String value, Runnable openDetails) {
        View row = createRow(form);
        bindIdentity(row, name, type, openDetails);
        AppCompatEditText input = row.findViewById(R.id.library_replay_field_input);
        input.setId(View.generateViewId());
        TextView caption = row.findViewById(R.id.library_replay_field_name);
        caption.setLabelFor(input.getId());
        input.setContentDescription(type.isEmpty() ? name : name + " · " + shortType(type));
        input.setText(value);
        form.addView(row);
        return input;
    }

    void readOnly(String name, String type, String value, Runnable openDetails) {
        View row = createRow(form);
        bindReadOnly(row, name, type, value, openDetails, null);
        form.addView(row);
    }

    void expandable(String name, String type, Runnable openDetails, Runnable expand) {
        View row = createRow(form);
        bindReadOnly(row, name, type, "", openDetails, expand);
        form.addView(row);
    }

    View createRow(ViewGroup parent) {
        return inflater.inflate(R.layout.row_library_replay_field, parent, false);
    }

    void bindReadOnly(View row, String name, String type, String value, Runnable openDetails, Runnable expand) {
        bindIdentity(row, name, type, openDetails);
        row.findViewById(R.id.library_replay_field_input).setVisibility(View.GONE);
        TextView display = row.findViewById(R.id.library_replay_field_value);
        display.setText(value);
        display.setVisibility(expand == null ? View.VISIBLE : View.GONE);
        Button button = row.findViewById(R.id.library_parameter_expand);
        button.setVisibility(expand == null ? View.GONE : View.VISIBLE);
        button.setContentDescription(expand == null ? null : theme.getString(R.string.library_parameter_expand_named, name));
        button.setOnClickListener(expand == null ? null : view -> expand.run());
    }

    void addBodyText(CharSequence value) {
        TextView view = new TextView(theme);
        view.setTextAppearance(R.style.TextAppearance_HookIntent_DialogBody);
        view.setText(value);
        view.setPadding(0, AppDialogs.dp(theme, 6), 0, AppDialogs.dp(theme, 6));
        form.addView(view);
    }

    private void bindIdentity(View row, String name, String type, Runnable openDetails) {
        TextView caption = row.findViewById(R.id.library_replay_field_name);
        HorizontalScrollView nameScroll = row.findViewById(R.id.library_replay_field_name_scroll);
        caption.setText(name);
        View arrow = row.findViewById(R.id.library_parameter_open);
        if (openDetails == null) {
            arrow.setVisibility(View.GONE);
            arrow.setOnClickListener(null);
            caption.setContentDescription(null);
            caption.setOnClickListener(view -> showFieldIdentity(R.string.library_parameter_name, name));
        } else {
            arrow.setVisibility(View.VISIBLE);
            arrow.setOnClickListener(view -> openDetails.run());
            caption.setContentDescription(theme.getString(R.string.library_parameter_open, name));
            caption.setOnClickListener(view -> openDetails.run());
        }
        nameScroll.setFillViewport(true);
        nameScroll.scrollTo(0, 0);
        TextView kind = row.findViewById(R.id.library_replay_field_type);
        HorizontalScrollView typeScroll = row.findViewById(R.id.library_replay_field_type_scroll);
        String displayedType = shortType(type);
        kind.setText(displayedType);
        typeScroll.setFillViewport(true);
        typeScroll.setVisibility(type.isEmpty() ? View.INVISIBLE : View.VISIBLE);
        kind.setOnClickListener(type.isEmpty() ? null : view -> showFieldIdentity(R.string.library_replay_type_column, type));
        resetTypeScroll(typeScroll);
        if (displayedType.contains(".")) showTypeTail(typeScroll, kind);
    }

    private void resetTypeScroll(HorizontalScrollView cell) {
        View.OnLayoutChangeListener pending = (View.OnLayoutChangeListener) cell.getTag(R.id.library_replay_field_type_scroll);
        if (pending != null) {
            cell.removeOnLayoutChangeListener(pending);
            cell.setTag(R.id.library_replay_field_type_scroll, null);
        }
        cell.scrollTo(0, 0);
    }

    private void showTypeTail(HorizontalScrollView cell, TextView content) {
        View.OnLayoutChangeListener listener = new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View view, int left, int top, int right, int bottom,
                    int oldLeft, int oldTop, int oldRight, int oldBottom) {
                if (right <= left) return;
                cell.removeOnLayoutChangeListener(this);
                cell.setTag(R.id.library_replay_field_type_scroll, null);
                int overflow = content.getWidth() - cell.getWidth() + cell.getPaddingLeft() + cell.getPaddingRight();
                cell.scrollTo(Math.max(0, overflow), 0);
            }
        };
        cell.setTag(R.id.library_replay_field_type_scroll, listener);
        cell.addOnLayoutChangeListener(listener);
    }

    private void showFieldIdentity(int label, String text) {
        AlertDialog full = AppDialogs.builder(owner).setTitle(label).setMessage(text)
                .setNegativeButton(R.string.library_close, null)
                .setPositiveButton(R.string.copy_am_code,
                        (ignored, which) -> ReplayTemplateDialogs.copy(owner, label, text))
                .show();
        TextView message = full.findViewById(android.R.id.message);
        if (message != null) message.setTextIsSelectable(true);
    }

    private static String shortType(String type) { return type.startsWith("java.lang.") ? type.substring(10) : type; }
}
