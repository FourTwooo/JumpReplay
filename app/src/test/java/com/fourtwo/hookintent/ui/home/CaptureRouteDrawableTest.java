package com.fourtwo.hookintent.ui.home;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.BitmapDrawable;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, application = Application.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class CaptureRouteDrawableTest {
    @Test public void joinsTheOriginalHalvesWithAnOutlinedArrow() {
        Application app = RuntimeEnvironment.getApplication();
        Bitmap row = render(app, icon(app, Color.GREEN, Color.RED), icon(app, Color.BLUE, Color.YELLOW));

        assertEquals(Color.GREEN, row.getPixel(32, 26));
        assertEquals(Color.YELLOW, row.getPixel(68, 26));
        assertEquals(Color.WHITE, row.getPixel(42, 50));
        assertEquals(Color.MAGENTA, row.getPixel(4, 4));
        assertEquals(Color.GREEN, row.getPixel(42, 44));
    }

    @Test public void separatesTheArrowFromBothWhiteAndDarkIconHalves() {
        Application app = RuntimeEnvironment.getApplication();
        Bitmap row = render(app, icon(app, Color.WHITE, Color.WHITE), icon(app, Color.BLACK, Color.BLACK));

        assertEquals(Color.WHITE, row.getPixel(42, 50));
        assertTrue(Color.red(row.getPixel(42, 47)) < 100); // Dark edge across the white half.
        assertEquals(Color.WHITE, row.getPixel(51, 50)); // Light center across the dark half.
        assertTrue(Color.red(row.getPixel(51, 45)) > 160); // Outer highlight across the dark half.
        assertEquals(Color.BLACK, row.getPixel(70, 50));
    }

    private static Bitmap render(Application app, BitmapDrawable caller, BitmapDrawable target) {
        CaptureRouteDrawable route = new CaptureRouteDrawable(app, caller, target);
        route.setBounds(0, 0, 100, 100);
        Bitmap row = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888);
        row.eraseColor(Color.MAGENTA);
        route.draw(new Canvas(row));
        return row;
    }

    private static BitmapDrawable icon(Application app, int left, int right) {
        Bitmap bitmap = Bitmap.createBitmap(20, 20, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(right);
        for (int y = 0; y < 20; y++) {
            for (int x = 0; x < 10; x++) {
                bitmap.setPixel(x, y, left);
            }
        }
        return new BitmapDrawable(app.getResources(), bitmap);
    }
}
