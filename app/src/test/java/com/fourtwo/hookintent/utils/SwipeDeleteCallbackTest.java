package com.fourtwo.hookintent.utils;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.view.View;

import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.RecyclerView;

import com.fourtwo.hookintent.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, application = Application.class, qualifiers = "mdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class SwipeDeleteCallbackTest {
    @Test public void revealsDeleteBehindTheRowInBothDirections() {
        Application app = RuntimeEnvironment.getApplication();
        int background = app.getColor(R.color.light_red);
        int delete = app.getColor(R.color.red);

        Bitmap right = render(app, 60, ItemTouchHelper.ACTION_STATE_SWIPE);
        assertEquals(background, right.getPixel(50, 30));
        assertEquals(Color.TRANSPARENT, right.getPixel(175, 30));
        assertTrue(containsColor(right, delete, 22, 41));

        Bitmap left = render(app, -60, ItemTouchHelper.ACTION_STATE_SWIPE);
        assertEquals(background, left.getPixel(160, 30));
        assertEquals(Color.TRANSPARENT, left.getPixel(50, 30));
        assertTrue(containsColor(left, delete, 179, 198));
    }

    @Test public void drawsNothingWhenIdleOrDragging() {
        Application app = RuntimeEnvironment.getApplication();
        assertEquals(Color.TRANSPARENT, render(app, 0, ItemTouchHelper.ACTION_STATE_SWIPE).getPixel(50, 30));
        assertEquals(Color.TRANSPARENT, render(app, 60, ItemTouchHelper.ACTION_STATE_DRAG).getPixel(50, 30));
    }

    private static Bitmap render(Application app, float dx, int action) {
        RecyclerView list = new RecyclerView(app);
        View row = new View(app);
        row.layout(10, 10, 210, 70);
        RecyclerView.ViewHolder holder = new RecyclerView.ViewHolder(row) { };
        SwipeDeleteCallback callback = new SwipeDeleteCallback(app) {
            @Override public void onSwiped(RecyclerView.ViewHolder item, int direction) {
                throw new AssertionError("Drawing a swipe must not delete its item");
            }
        };
        Bitmap bitmap = Bitmap.createBitmap(220, 80, Bitmap.Config.ARGB_8888);
        callback.onChildDraw(new Canvas(bitmap), list, holder, dx, 0, action, false);
        return bitmap;
    }

    private static boolean containsColor(Bitmap bitmap, int color, int left, int right) {
        for (int y = 25; y < 55; y++) {
            for (int x = left; x < right; x++) {
                if (bitmap.getPixel(x, y) == color) return true;
            }
        }
        return false;
    }
}
