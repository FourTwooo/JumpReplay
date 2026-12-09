package com.fourtwo.hookintent.ui.widget;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.view.ContextThemeWrapper;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.SoundEffectConstants;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.widget.BaseAdapter;
import android.widget.CheckedTextView;
import android.widget.ListPopupWindow;
import android.widget.ListView;
import android.widget.PopupWindow;
import android.widget.Spinner;
import android.widget.SpinnerAdapter;

import androidx.annotation.Nullable;
import androidx.appcompat.widget.AppCompatSpinner;

import com.fourtwo.hookintent.R;
import com.fourtwo.hookintent.utils.AppDialogs;

/** Keeps Spinner selection semantics while presenting an anchored send-mode menu. */
public final class SendModeSpinner extends AppCompatSpinner {
    private final Drawable arrowUp;
    private final Drawable arrowDown;
    private ListPopupWindow popup;
    private Drawable closedBackground;
    private boolean open;

    public SendModeSpinner(Context context, @Nullable AttributeSet attrs) {
        // Match the XML dialog mode to disable both default dropdown touch handlers.
        super(context, attrs, android.R.attr.spinnerStyle, Spinner.MODE_DIALOG);
        TypedArray attributes = context.obtainStyledAttributes(attrs, new int[]{R.attr.sendModeDrawClosedArrow});
        boolean drawClosedArrow = attributes.getBoolean(0, false);
        attributes.recycle();
        arrowUp = context.getDrawable(R.drawable.send_mode_arrow_up);
        arrowDown = drawClosedArrow ? context.getDrawable(R.drawable.send_mode_arrow_down) : null;
    }

    @Override public boolean performClick() {
        SpinnerAdapter choices = getAdapter();
        if (!isEnabled() || !isAttachedToWindow() || choices == null || choices.isEmpty()) return false;
        if (popup != null) {
            popup.dismiss();
            return true;
        }
        playSoundEffect(SoundEffectConstants.CLICK);
        sendAccessibilityEvent(AccessibilityEvent.TYPE_VIEW_CLICKED);
        showChoices(choices);
        return true;
    }

    private void showChoices(SpinnerAdapter choices) {
        Context menuTheme = new ContextThemeWrapper(getContext(), R.style.ThemeOverlay_HookIntent_SendModePopup);
        ListPopupWindow menu = new ListPopupWindow(menuTheme, null, android.R.attr.popupWindowStyle);
        int selected = getSelectedItemPosition();
        menu.setAdapter(new ModeRows(menuTheme, choices, selected));
        menu.setAnchorView(this);
        menu.setDropDownGravity(Gravity.START);
        menu.setBackgroundDrawable(menuTheme.getDrawable(R.drawable.send_mode_popup_background));
        menu.setListSelector(menuTheme.getDrawable(R.drawable.send_mode_row_selected));
        menu.setWidth(getWidth());
        menu.setVerticalOffset(AppDialogs.dp(menuTheme, 1));
        menu.setInputMethodMode(PopupWindow.INPUT_METHOD_NOT_NEEDED);
        menu.setModal(true);
        menu.setOnItemClickListener((parent, child, position, id) -> {
            setSelection(position);
            menu.dismiss();
        });
        menu.setOnDismissListener(() -> {
            if (popup != menu) return;
            popup = null;
            updateOpenAppearance(false);
        });

        popup = menu;
        updateOpenAppearance(true);
        menu.show();
        ListView options = menu.getListView();
        options.setId(R.id.send_mode_list);
        options.setDivider(null);
        options.setChoiceMode(ListView.CHOICE_MODE_SINGLE);
        if (selected != INVALID_POSITION) menu.setSelection(selected);
    }

    private void updateOpenAppearance(boolean expanded) {
        int start = getPaddingStart();
        int top = getPaddingTop();
        int end = getPaddingEnd();
        int bottom = getPaddingBottom();
        open = expanded;
        if (expanded) {
            closedBackground = getBackground();
            setBackgroundResource(R.drawable.send_mode_trigger_open);
        } else {
            setBackground(closedBackground);
            closedBackground = null;
        }
        setPaddingRelative(start, top, end, bottom);
        invalidate();
    }

    @Override protected void dispatchDraw(Canvas canvas) {
        super.dispatchDraw(canvas);
        Drawable arrow = open ? arrowUp : arrowDown;
        if (arrow == null) return;
        int inset = AppDialogs.dp(getContext(), 9);
        int width = arrow.getIntrinsicWidth();
        int height = arrow.getIntrinsicHeight();
        int left = getLayoutDirection() == LAYOUT_DIRECTION_RTL ? inset : getWidth() - inset - width;
        int top = (getHeight() - height) / 2;
        arrow.setBounds(left, top, left + width, top + height);
        arrow.setAlpha(isEnabled() ? 255 : 100);
        arrow.draw(canvas);
    }

    @Override public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        if (!enabled && popup != null) popup.dismiss();
    }

    @Override protected void onDetachedFromWindow() {
        if (popup != null) popup.dismiss();
        super.onDetachedFromWindow();
    }

    private static final class ModeRows extends BaseAdapter {
        private final LayoutInflater inflater;
        private final SpinnerAdapter choices;
        private final int selected;

        ModeRows(Context theme, SpinnerAdapter choices, int selected) {
            inflater = LayoutInflater.from(theme);
            this.choices = choices;
            this.selected = selected;
        }

        @Override public int getCount() { return choices.getCount(); }
        @Override public Object getItem(int position) { return choices.getItem(position); }
        @Override public long getItemId(int position) { return choices.getItemId(position); }

        @Override public View getView(int position, View recycled, ViewGroup parent) {
            CheckedTextView item = recycled == null
                    ? (CheckedTextView) inflater.inflate(R.layout.row_send_mode_option, parent, false)
                    : (CheckedTextView) recycled;
            item.setText(getItem(position).toString());
            item.setChecked(position == selected);
            item.setActivated(position == selected);
            return item;
        }
    }
}
