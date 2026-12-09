package com.fourtwo.hookintent.ui.home;

import android.app.Application;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;
import android.widget.FrameLayout;

import com.fourtwo.hookintent.IntentIntercept;
import com.fourtwo.hookintent.R;
import com.fourtwo.hookintent.base.IntentCapturePayload;
import com.fourtwo.hookintent.base.JsonHandler;
import com.fourtwo.hookintent.data.ItemData;
import com.fourtwo.hookintent.utils.DataProcessor;

import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30, application = Application.class)
public class CaptureAppRouteTest {
    private static final String SOURCE = "test.route.source";
    private static final String TARGET = "test.route.target";
    private static final String OTHER = "test.route.other";
    private static final String LINK = "test-activity-link://host/details";
    private PackageManager packages;

    @Before public void installApps() {
        packages = RuntimeEnvironment.getApplication().getPackageManager();
        install(SOURCE, "Source");
        install(TARGET, "Target");
        install(OTHER, "Other");
    }

    @Test public void resolvesArchivedExplicitComponentWithCallerOnLeft() {
        Bundle record = capture(SOURCE);
        record.putString("componentClassName", TARGET + "/.Landing");
        CaptureAppRoute route = CaptureAppRoute.resolve(packages, item(record, "Intent"));
        assertNotNull(route);
        assertEquals("Source", route.callerName.toString());
        assertEquals("Target", route.targetName.toString());
    }

    @Test public void restoredFavoriteUsesSplitIconWithDefaultAdapter() throws Exception {
        shadowOf(packages).setApplicationIcon(SOURCE, new ColorDrawable(Color.BLUE));
        shadowOf(packages).setApplicationIcon(TARGET, new ColorDrawable(Color.GREEN));
        Bundle original = capture(SOURCE);
        original.putString("category", "Intent");
        original.putString("componentPackageName", TARGET);
        original.putString("componentClassName", TARGET + "/.Landing");
        Bundle restored = JsonHandler.toBundle(new JSONObject(JsonHandler.toMap(original)));
        Application app = RuntimeEnvironment.getApplication();
        List<ItemData> favorites = new ArrayList<>();
        new DataProcessor(app).processBundle(restored, favorites::add);

        HomeAdapter adapter = new HomeAdapter(favorites);
        HomeAdapter.ViewHolder holder = adapter.createViewHolder(new FrameLayout(app), 0);
        adapter.bindViewHolder(holder, 0);

        Field field = HomeAdapter.ViewHolder.class.getDeclaredField("routeLookup");
        field.setAccessible(true);
        Future<?> lookup = (Future<?>) field.get(holder);
        assertNotNull(lookup);
        lookup.get(5, TimeUnit.SECONDS);
        shadowOf(Looper.getMainLooper()).idle();

        assertTrue(holder.icon.getDrawable() instanceof CaptureRouteDrawable);
        assertEquals(app.getString(R.string.capture_icon_route_direction, "Source", "Target"),
                holder.icon.getContentDescription());
    }

    @Test public void sameAppAndReceiverOnlyCapturesKeepSingleIcon() {
        Bundle record = capture(SOURCE);
        record.putString("componentPackageName", SOURCE);
        assertNull(CaptureAppRoute.resolve(packages, item(record, "Intent")));

        record.putString("componentPackageName", TARGET);
        record.putString("FunctionCall", "Activity.performCreate");
        assertNull(CaptureAppRoute.resolve(packages, item(record, "Intent")));
        record.remove("FunctionCall");
        record.putString(IntentCapturePayload.STAGE, IntentCapturePayload.PENDING_CREATED);
        assertNull(CaptureAppRoute.resolve(packages, item(record, "Intent")));
    }

    @Test public void schemeUsesUniqueAppAcrossMultipleActivitiesButSkipsAmbiguousApps() {
        Bundle record = capture(SOURCE);
        record.putString("scheme_raw_url", LINK);
        Intent link = new Intent(Intent.ACTION_VIEW, Uri.parse(LINK));
        assertNull(CaptureAppRoute.resolve(packages, item(record, "Scheme")));

        shadowOf(packages).addResolveInfoForIntent(link, handler(TARGET, "One"));
        shadowOf(packages).addResolveInfoForIntent(link, handler(TARGET, "Two"));
        CaptureAppRoute route = CaptureAppRoute.resolve(packages, item(record, "Scheme"));
        assertNotNull(route);
        assertEquals("Target", route.targetName.toString());

        shadowOf(packages).addResolveInfoForIntent(link, handler(OTHER, "One"));
        assertNull(CaptureAppRoute.resolve(packages, item(record, "Scheme")));
    }

    @Test public void legacyIntentSchemeReadsExplicitDestinationWithoutInstalledFilter() {
        Bundle record = capture(SOURCE);
        record.putString("scheme_raw_url", "#Intent;component=" + TARGET + "/.Landing;end");
        assertEquals("Target", CaptureAppRoute.resolve(packages, item(record, "Scheme")).targetName.toString());
    }

    @Test public void syntheticInterceptorIsIgnoredForImplicitDestination() {
        ResolveInfo synthetic = handler(RuntimeEnvironment.getApplication().getPackageName(), "Synthetic");
        synthetic.activityInfo.name = IntentIntercept.class.getName();
        synthetic.filter = new IntentFilter(Intent.ACTION_VIEW);
        assertEquals(TARGET, CaptureAppRoute.uniqueTargetPackage(Arrays.asList(synthetic, handler(TARGET, "One"))));
    }

    private void install(String name, String label) {
        PackageInfo info = new PackageInfo();
        info.packageName = name;
        info.applicationInfo = new ApplicationInfo();
        info.applicationInfo.packageName = name;
        info.applicationInfo.nonLocalizedLabel = label;
        shadowOf(packages).installPackage(info);
    }

    private static ResolveInfo handler(String name, String activity) {
        ResolveInfo info = new ResolveInfo();
        info.activityInfo = new ActivityInfo();
        info.activityInfo.packageName = name;
        info.activityInfo.name = name + "." + activity;
        info.activityInfo.enabled = true;
        info.activityInfo.exported = true;
        info.activityInfo.applicationInfo = new ApplicationInfo();
        info.activityInfo.applicationInfo.packageName = name;
        return info;
    }

    private static Bundle capture(String source) {
        Bundle record = new Bundle();
        record.putString("packageName", source);
        return record;
    }

    private static ItemData item(Bundle record, String type) {
        return new ItemData(null, "", "", "", "", "", record, type, "", "");
    }
}
