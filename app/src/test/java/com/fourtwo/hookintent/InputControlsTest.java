package com.fourtwo.hookintent;

import android.app.Application;
import android.os.Bundle;
import android.content.Intent;
import android.net.Uri;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AlertDialog;
import com.fourtwo.hookintent.ui.home.HomeFragment;
import com.google.android.material.textfield.TextInputLayout;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 33)
public class InputControlsTest {
    @org.junit.After public void closeRepositoryFixture() throws Exception {
        Class<?> type = com.fourtwo.hookintent.data.CaptureRepository.class;
        java.lang.reflect.Field singleton = type.getDeclaredField("instance"); singleton.setAccessible(true);
        Object repository = singleton.get(null);
        if (repository == null) return;
        java.lang.reflect.Field workerField = type.getDeclaredField("worker"); workerField.setAccessible(true);
        java.util.concurrent.ExecutorService worker = (java.util.concurrent.ExecutorService) workerField.get(repository);
        worker.shutdown(); assertTrue(worker.awaitTermination(30, java.util.concurrent.TimeUnit.SECONDS));
        java.lang.reflect.Field handler = type.getDeclaredField("main"); handler.setAccessible(true);
        ((android.os.Handler) handler.get(repository)).removeCallbacksAndMessages(null);
        java.lang.reflect.Field store = type.getDeclaredField("store"); store.setAccessible(true);
        ((android.database.sqlite.SQLiteOpenHelper) store.get(repository)).close();
        singleton.set(null, null);
    }
    public static class Host extends AppCompatActivity {
        @Override protected void onCreate(Bundle state) {
            setTheme(R.style.Theme_HookIntent_NoActionBar);
            super.onCreate(state);
            FrameLayout frame = new FrameLayout(this); frame.setId(12345); setContentView(frame);
        }
    }
    @Test public void emptyStateExplainsCaptureAndSearchSeparatelyFromModuleStatus() {
        try (ActivityController<Host> controller = Robolectric.buildActivity(Host.class).setup()) {
            Host host = controller.get();
            host.getSupportFragmentManager().beginTransaction().add(12345, new HomeFragment()).commitNow();
            android.widget.TextView title = host.findViewById(R.id.empty_title);
            com.fourtwo.hookintent.viewmodel.MainViewModel model = new androidx.lifecycle.ViewModelProvider(host)
                    .get(com.fourtwo.hookintent.viewmodel.MainViewModel.class);
            model.setIsHook(false);
            assertEquals(host.getString(R.string.home_empty_title), title.getText().toString());
            model.setIsHook(true);
            assertEquals(host.getString(R.string.home_empty_wait_title), title.getText().toString());
            ((EditText) host.findViewById(R.id.searchEditText)).setText("unmatched-query");
            assertEquals(host.getString(R.string.home_empty_search_title), title.getText().toString());
            assertEquals(android.view.View.VISIBLE, host.findViewById(R.id.module_hint).getVisibility());
            assertNotEquals(host.getString(R.string.empty_view_not_xposed_text),
                    ((android.widget.TextView)host.findViewById(R.id.empty_view)).getText().toString());
            model.setIsHook(false);
        }
    }

    @Test public void longDetailValueFoldsExpandsAndCopiesInFull() {
        try (ActivityController<Host> controller = Robolectric.buildActivity(Host.class).setup()) {
            Host host = controller.get();
            String value = "line one\nline two\nline three\nline four\nline five";
            com.fourtwo.hookintent.ui.detail.DetailAdapter adapter = new com.fourtwo.hookintent.ui.detail.DetailAdapter(
                    java.util.Arrays.asList(new androidx.core.util.Pair<>("payload", value),
                            new androidx.core.util.Pair<>("alternate", value.toUpperCase(java.util.Locale.ROOT)),
                            new androidx.core.util.Pair<>("short", "short value")));
            androidx.recyclerview.widget.RecyclerView parent = new androidx.recyclerview.widget.RecyclerView(host);
            parent.setLayoutManager(new androidx.recyclerview.widget.LinearLayoutManager(host));
            parent.setAdapter(adapter);
            layoutDetailList(parent);
            androidx.recyclerview.widget.RecyclerView.ViewHolder holder = parent.findViewHolderForAdapterPosition(0);
            assertNotNull(holder);
            android.widget.TextView text = holder.itemView.findViewById(R.id.valueTextView);
            android.widget.TextView toggle = holder.itemView.findViewById(R.id.detail_value_toggle);

            assertEquals(3, text.getMaxLines());
            assertEquals(android.text.TextUtils.TruncateAt.END, text.getEllipsize());
            assertEquals(android.view.View.VISIBLE, toggle.getVisibility());
            assertEquals(host.getString(R.string.detail_expand_value), toggle.getText().toString());
            assertEquals(value, text.getText().toString());
            assertEquals(android.graphics.Typeface.MONOSPACE, text.getTypeface());
            androidx.recyclerview.widget.RecyclerView.ViewHolder shortHolder = parent.findViewHolderForAdapterPosition(2);
            assertNotNull(shortHolder);
            assertEquals(android.view.View.GONE, shortHolder.itemView.findViewById(R.id.detail_value_toggle).getVisibility());

            assertTrue(holder.itemView.performClick());
            layoutDetailList(parent);
            assertNull(text.getEllipsize());
            assertTrue(text.getLineCount() > 3);
            assertEquals(host.getString(R.string.detail_collapse_value), toggle.getText().toString());
            assertTrue(holder.itemView.performClick());
            layoutDetailList(parent);
            assertEquals(3, text.getMaxLines());
            assertEquals(host.getString(R.string.detail_expand_value), toggle.getText().toString());

            assertTrue(holder.itemView.performLongClick());
            AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            dialog.getListView().performItemClick(null, 1, 1);
            android.content.ClipboardManager clipboard = (android.content.ClipboardManager) host.getSystemService(android.content.Context.CLIPBOARD_SERVICE);
            assertEquals(value, clipboard.getPrimaryClip().getItemAt(0).getText().toString());
            dialog.dismiss();

            androidx.recyclerview.widget.RecyclerView.ViewHolder reused = adapter.createViewHolder(parent, 0);
            android.widget.TextView reusedToggle = reused.itemView.findViewById(R.id.detail_value_toggle);
            for (int position = 0; position < 3; position++) {
                adapter.onBindViewHolder(reused, position);
                reused.itemView.measure(android.view.View.MeasureSpec.makeMeasureSpec(320, android.view.View.MeasureSpec.EXACTLY),
                        android.view.View.MeasureSpec.makeMeasureSpec(0, android.view.View.MeasureSpec.UNSPECIFIED));
                reused.itemView.layout(0, 0, 320, reused.itemView.getMeasuredHeight());
                assertEquals(position == 2 ? android.view.View.GONE : android.view.View.VISIBLE,
                        reusedToggle.getVisibility());
            }
        }
    }

    private static void layoutDetailList(androidx.recyclerview.widget.RecyclerView parent) {
        parent.measure(android.view.View.MeasureSpec.makeMeasureSpec(320, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(600, android.view.View.MeasureSpec.EXACTLY));
        parent.layout(0, 0, 320, 600);
    }

    @Test @Config(qualifiers = "night") public void nightDetailAndSearchUseReadableDarkSurfaces() {
        try (ActivityController<Host> controller = Robolectric.buildActivity(Host.class).setup()) {
            Host host = controller.get();
            android.view.View detail = host.getLayoutInflater().inflate(R.layout.fragment_detail, null);
            int background = ((android.graphics.drawable.ColorDrawable) detail.getBackground()).getColor();
            android.widget.TextView stack = detail.findViewById(R.id.tabTextView);
            int code = ((android.graphics.drawable.ColorDrawable) detail.findViewById(R.id.stackScrollView)
                    .getBackground()).getColor();
            assertTrue(androidx.core.graphics.ColorUtils.calculateLuminance(background) < 0.1);
            assertTrue(androidx.core.graphics.ColorUtils.calculateContrast(stack.getCurrentTextColor(), code) > 4.5);
            android.view.View home = host.getLayoutInflater().inflate(R.layout.fragment_home, null);
            int input = ((android.graphics.drawable.GradientDrawable)home.findViewById(R.id.home_search_box).getBackground()).getColor().getDefaultColor();
            assertTrue(androidx.core.graphics.ColorUtils.calculateContrast(
                    ((EditText)home.findViewById(R.id.searchEditText)).getCurrentTextColor(), input) > 4.5);
        }
    }

    @Test public void homeDoesNotAutofocusAndRegexCanBeTurnedOffAfterAnError() {
        try (ActivityController<Host> controller = Robolectric.buildActivity(Host.class).setup()) {
            controller.get().getSupportFragmentManager().beginTransaction().add(12345, new HomeFragment()).commitNow();
            EditText input = controller.get().findViewById(R.id.searchEditText);
            assertFalse(input.hasFocus());
            TextInputLayout box = controller.get().findViewById(R.id.home_search_box);
            box.findViewById(com.google.android.material.R.id.text_input_end_icon).performClick();
            input.setText("["); assertNotNull(input.getError());
            box.findViewById(com.google.android.material.R.id.text_input_end_icon).performClick();
            assertNull(input.getError());
        }
    }
    @Test public void dynamicRowsHaveSpacingAndDeletingTheMiddleKeepsOtherValues() {
        Intent incoming = new Intent(Intent.ACTION_VIEW, Uri.parse("demo://preview"));
        try (ActivityController<IntentIntercept> controller = Robolectric.buildActivity(IntentIntercept.class, incoming).setup()) {
            controller.get().SetShortcut();
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            for (int i = 0; i < 3; i++) dialog.findViewById(R.id.add_param_button).performClick();
            LinearLayout rows = dialog.findViewById(R.id.dynamic_params_container);
            for (int i = 0; i < 3; i++) {
                LinearLayout row = (LinearLayout) rows.getChildAt(i);
                assertTrue(((LinearLayout.LayoutParams) row.getLayoutParams()).topMargin > 0);
                ((EditText) row.getChildAt(0)).setText("value" + i);
            }
            ((LinearLayout) rows.getChildAt(1)).getChildAt(1).performClick();
            assertEquals(2, rows.getChildCount());
            assertEquals("value0", ((EditText) ((LinearLayout) rows.getChildAt(0)).getChildAt(0)).getText().toString());
            assertEquals("value2", ((EditText) ((LinearLayout) rows.getChildAt(1)).getChildAt(0)).getText().toString());
            dialog.dismiss();
        }
    }

    @Test public void disabledSchemeOpensAndRegexSwitchWorksInsideTheField() {
        try (ActivityController<DisabledActivity> controller = Robolectric.buildActivity(DisabledActivity.class).setup()) {
            android.view.Menu menu = new android.widget.PopupMenu(controller.get(), new android.view.View(controller.get())).getMenu();
            assertTrue(controller.get().onOptionsItemSelected(menu.add(0, R.id.add_text, 0, "添加")));
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
            android.view.View icon = dialog.findViewById(com.google.android.material.R.id.text_input_end_icon);
            assertNotNull(icon);
            assertEquals(controller.get().getString(R.string.input_regex_off), icon.getContentDescription().toString());
            icon.performClick();
            assertEquals(controller.get().getString(R.string.input_regex_on), icon.getContentDescription().toString());
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            assertTrue(dialog.isShowing());
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        }
    }
}
