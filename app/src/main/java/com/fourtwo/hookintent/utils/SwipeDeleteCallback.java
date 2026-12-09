package com.fourtwo.hookintent.utils;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.RecyclerView;

import com.fourtwo.hookintent.R;

/** Shared swipe-to-delete appearance for the capture list and overlay. */
public abstract class SwipeDeleteCallback extends ItemTouchHelper.SimpleCallback {
    private final Paint background = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Drawable deleteIcon;
    private final int inset;
    private final int iconSize;

    protected SwipeDeleteCallback(Context context) {
        super(0, ItemTouchHelper.LEFT | ItemTouchHelper.RIGHT);
        background.setColor(context.getColor(R.color.light_red));
        deleteIcon = context.getDrawable(R.drawable.baseline_delete_outline_24).mutate();
        deleteIcon.setTint(context.getColor(R.color.red));
        inset = AppDialogs.dp(context, 12);
        iconSize = AppDialogs.dp(context, 19);
    }

    @Override
    public boolean onMove(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder holder,
                          @NonNull RecyclerView.ViewHolder target) {
        return false;
    }

    @Override
    public void onChildDraw(@NonNull Canvas canvas, @NonNull RecyclerView recyclerView,
                            @NonNull RecyclerView.ViewHolder holder, float dx, float dy,
                            int actionState, boolean active) {
        super.onChildDraw(canvas, recyclerView, holder, dx, dy, actionState, active);
        if (dx == 0 || actionState != ItemTouchHelper.ACTION_STATE_SWIPE) return;

        View row = holder.itemView;
        int saved = canvas.save();
        float exposedLeft = dx > 0 ? row.getLeft() : Math.max(row.getLeft(), row.getRight() + dx);
        float exposedRight = dx < 0 ? row.getRight() : Math.min(row.getRight(), row.getLeft() + dx);
        canvas.clipRect(exposedLeft, row.getTop(), exposedRight, row.getBottom());
        canvas.drawRoundRect(row.getLeft(), row.getTop(), row.getRight(), row.getBottom(),
                inset / 2f, inset / 2f, background);
        if (Math.abs(dx) > inset + iconSize) {
            int left = dx > 0 ? row.getLeft() + inset : row.getRight() - inset - iconSize;
            int top = row.getTop() + (row.getHeight() - iconSize) / 2;
            deleteIcon.setBounds(left, top, left + iconSize, top + iconSize);
            deleteIcon.draw(canvas);
        }
        canvas.restoreToCount(saved);
    }
}
