package com.fourtwo.hookintent.service;

import android.app.*;
import android.annotation.SuppressLint;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.Insets;
import android.graphics.PixelFormat;
import android.graphics.Point;
import android.graphics.Rect;
import android.os.*;
import android.provider.Settings;
import android.util.Log;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import androidx.core.view.ViewCompat;
import androidx.lifecycle.Observer;
import com.fourtwo.hookintent.MainActivity;
import com.fourtwo.hookintent.R;
import com.fourtwo.hookintent.data.CaptureRepository;
import com.fourtwo.hookintent.data.ItemData;
import com.fourtwo.hookintent.manager.CaptureMonitor;
import com.fourtwo.hookintent.manager.HookStatusManager;
import com.fourtwo.hookintent.utils.AppDialogs;
import com.fourtwo.hookintent.utils.AppTheme;

/** User-started capture session. Binding keeps the receive endpoint alive without a visible Activity. */
public class CaptureSessionService extends Service {
    public static final String STOP = "capture.stop", PAUSE = "capture.pause";
    private static final String RESUME = "capture.resume";
    private static final int NOTIFICATION = 1700;
    private static final int DEFAULT_MONITOR_WIDTH_DP = 232;
    private static final int MIN_MONITOR_WIDTH_DP = 170;
    private static final float MONITOR_ASPECT = 1.6f;
    private static CaptureSessionService instance;
    private static boolean mainVisible;
    private final ServiceConnection receiver = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName name, IBinder binder) { update(); }
        @Override public void onServiceDisconnected(ComponentName name) { update(); }
    };
    private boolean bound;
    private WindowManager windows;
    private CaptureRepository repository;
    private CaptureOverlayPanel overlay;
    private CaptureOverlayResizePreview resizePreview;
    private AlertDialog clearDialog;
    private final Observer<CaptureRepository.MonitorPage> panelObserver = this::renderOverlay;
    private final Observer<CaptureMonitor.Snapshot> recordsObserver = value -> update();
    private final Observer<Boolean> stateObserver = value -> {
        if (!HookStatusManager.hasOpenSession()) {
            hideOverlay();
            stopForeground(true);
            stopSelf();
            return;
        }
        update();
        renderOverlay(repository.monitorItems().getValue());
    };
    private final Observer<Integer> connectionObserver = value -> update();
    private boolean starting = true;
    public static void refresh(Context context) {
        if (HookStatusManager.hasOpenSession()) {
            try { ContextCompat.startForegroundService(context, new Intent(context, CaptureSessionService.class)); }
            catch (RuntimeException error) {
                HookStatusManager.setHook(false);
                Toast.makeText(context, context.getString(R.string.capture_session_error,error.getMessage()), Toast.LENGTH_LONG).show();
            }
        } else context.stopService(new Intent(context, CaptureSessionService.class));
    }
    public static void mainVisible(boolean visible) {
        mainVisible = visible;
        if (instance != null) instance.update();
    }
    public static boolean monitorEnabled(Context context) {
        return context.getSharedPreferences("capture_control", 0).getBoolean("monitor", false);
    }
    public static void monitorEnabled(Context context, boolean enabled) {
        context.getSharedPreferences("capture_control", 0).edit().putBoolean("monitor", enabled).apply();
        if (instance != null) instance.update();
    }
    @Override public void onCreate() {
        super.onCreate(); instance = this;
        HookStatusManager.initialize(this);
        NotificationManager notifications = getSystemService(NotificationManager.class);
        if (Build.VERSION.SDK_INT >= 26) notifications.createNotificationChannel(new NotificationChannel(
                "capture", getString(R.string.capture_channel), NotificationManager.IMPORTANCE_LOW));
        startForeground(NOTIFICATION, notification());
        bound = bindService(new Intent(this, MessengerService.class), receiver, BIND_AUTO_CREATE);
        windows = getSystemService(WindowManager.class);
        repository = CaptureRepository.get(this);
        starting = false;
        CaptureMonitor.changes().observeForever(recordsObserver);
        HookStatusManager.state().observeForever(stateObserver);
        MessengerService.connectionCount.observeForever(connectionObserver);
    }
    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (STOP.equals(action) || PAUSE.equals(action) || !HookStatusManager.hasOpenSession()) {
            HookStatusManager.setHook(false);
            return START_NOT_STICKY;
        }
        if (RESUME.equals(action) && !HookStatusManager.isHook()) {
            HookStatusManager.toggleMonitorCapture();
        }
        update();
        return START_STICKY;
    }
    private PendingIntent control(String action) {
        return PendingIntent.getService(this, action.hashCode(), new Intent(this, CaptureSessionService.class).setAction(action),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
    private PendingIntent open() {
        return PendingIntent.getActivity(this, 1700, new Intent(this, MainActivity.class)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
    private String description() {
        CaptureMonitor.Snapshot value = CaptureMonitor.changes().getValue();
        String text = getString(R.string.capture_session_count,value == null ? 0 : value.count);
        if (value != null && value.time > 0) text += " · " + value.source + " · "
                + android.text.format.DateFormat.format("HH:mm:ss", value.time);
        Integer connected=MessengerService.connectionCount.getValue();
        text += "\n" + getString(R.string.capture_connected_count,connected == null ? 0 : connected);
        return text;
    }
    private Notification notification() {
        boolean capturing = HookStatusManager.isHook();
        int title = R.string.capture_stopped;
        if (capturing) title = R.string.capture_running;
        else if (HookStatusManager.hasOpenSession()) title = R.string.capture_overlay_paused;
        return new NotificationCompat.Builder(this, "capture").setSmallIcon(R.drawable.capture)
                .setContentTitle(getString(title))
                .setContentText(description()).setContentIntent(open()).setOngoing(true).setOnlyAlertOnce(true)
                .addAction(0, getString(capturing ? R.string.capture_pause : R.string.capture_resume),
                        control(capturing ? PAUSE : RESUME))
                .addAction(0, getString(R.string.capture_stop), control(STOP)).build();
    }
    private void update() {
        if (starting) return;
        if (!HookStatusManager.hasOpenSession()) { hideOverlay(); return; }
        boolean monitorAvailable = monitorEnabled(this) && Settings.canDrawOverlays(this);
        if (!monitorAvailable && !HookStatusManager.isHook()) {
            HookStatusManager.setHook(false);
            return;
        }
        getSystemService(NotificationManager.class).notify(NOTIFICATION, notification());
        if (!mainVisible && monitorAvailable) showOverlay();
        else hideOverlay();
    }

    private void renderOverlay(CaptureRepository.MonitorPage page) {
        if (overlay != null && resizePreview == null && page != null) {
            overlay.render(HookStatusManager.isHook(), page.items, page.hasMore);
        }
    }

    private void showOverlay() {
        if (overlay != null || windows == null) return;
        Context themed = AppTheme.selected(this).windowContext(this);
        CaptureOverlayPanel content = new CaptureOverlayPanel(themed, new CaptureOverlayPanel.Actions() {
            @Override public void onToggleCapture() { HookStatusManager.toggleMonitorCapture(); }
            @Override public void onClear() { confirmClear(); }
            @Override public void onOpenDetails(ItemData item) { CaptureOverlayReplay.openDetails(CaptureSessionService.this, item); }
            @Override public void onEdit(ItemData item) { CaptureOverlayReplay.edit(CaptureSessionService.this, item); }
            @Override public void onRemove(ItemData item) { repository.remove(item); }
            @Override public void onLoadMore() { repository.loadMoreMonitorItems(); }
        });
        int logicalWidth = dp(DEFAULT_MONITOR_WIDTH_DP);
        content.setLogicalSize(logicalWidth, heightForWidth(logicalWidth));
        SharedPreferences settings = getSharedPreferences("capture_control", MODE_PRIVATE);
        Rect area = monitorArea();
        int width = monitorWidth(Math.round(settings.getFloat("monitor_width_dp", DEFAULT_MONITOR_WIDTH_DP) * density()),
                area.width(), area.height());
        int height = heightForWidth(width);
        WindowManager.LayoutParams layout = new WindowManager.LayoutParams(width, height,
                overlayType(), WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        layout.gravity = Gravity.TOP | Gravity.LEFT;
        layout.setTitle("JumpReplay capture monitor");
        layout.x = clamp(settings.getInt("monitor_x", dp(12)), area.left, area.right - width);
        layout.y = clamp(settings.getInt("monitor_y", dp(130)), area.top, area.bottom - height);
        installGesture(content, content.dragHandle(), layout, Motion.MOVE);
        installGesture(content, content.resizeHandle(true), layout, Motion.RESIZE_LEFT);
        installGesture(content, content.resizeHandle(false), layout, Motion.RESIZE_RIGHT);
        try {
            windows.addView(content, layout);
            overlay = content;
            repository.monitorItems().observeForever(panelObserver);
        } catch (RuntimeException error) {
            monitorEnabled(this, false);
        }
    }

    private Rect monitorArea() {
        Point space = new Point();
        if (Build.VERSION.SDK_INT >= 30) {
            WindowMetrics metrics = windows.getCurrentWindowMetrics();
            Insets system = metrics.getWindowInsets().getInsetsIgnoringVisibility(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout());
            space.set(metrics.getBounds().width() - system.left - system.right,
                    metrics.getBounds().height() - system.top - system.bottom);
        } else {
            windows.getDefaultDisplay().getSize(space);
            Configuration configuration = getResources().getConfiguration();
            if (configuration.screenWidthDp > 0) space.x = Math.min(space.x, dp(configuration.screenWidthDp));
            if (configuration.screenHeightDp > 0) space.y = Math.min(space.y, dp(configuration.screenHeightDp));
        }
        int margin = dp(8);
        int insetX = Math.min(margin, Math.max(0, (space.x - 1) / 2));
        int insetY = Math.min(margin, Math.max(0, (space.y - 1) / 2));
        return new Rect(insetX, insetY, Math.max(insetX + 1, space.x - insetX),
                Math.max(insetY + 1, space.y - insetY));
    }

    private enum Motion { MOVE, RESIZE_LEFT, RESIZE_RIGHT }

    @SuppressLint("ClickableViewAccessibility")
    private void installGesture(CaptureOverlayPanel content, View handle, WindowManager.LayoutParams layout, Motion motion) {
        boolean movesWindow = motion == Motion.MOVE;
        boolean left = motion == Motion.RESIZE_LEFT;
        int touchSlop = ViewConfiguration.get(content.getContext()).getScaledTouchSlop();
        handle.setOnTouchListener(new View.OnTouchListener() {
            private float downX, downY;
            private Rect area;
            private final Rect start = new Rect();
            private int pointerId;
            private boolean dragging;
            private boolean previewAttempted;

            @Override public boolean onTouch(View view, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        if (resizePreview != null) {
                            discardResizePreview();
                            renderOverlay(repository.monitorItems().getValue());
                        }
                        downX = event.getRawX();
                        downY = event.getRawY();
                        pointerId = event.getPointerId(0);
                        area = monitorArea();
                        start.set(layout.x, layout.y, layout.x + layout.width, layout.y + layout.height);
                        dragging = false;
                        previewAttempted = false;
                        if (!movesWindow) content.setResizeHighlight(left, true);
                        return true;
                    case MotionEvent.ACTION_MOVE:
                    case MotionEvent.ACTION_UP:
                        if (area == null) return false;
                        if (event.getPointerId(0) != pointerId) {
                            cancelGesture();
                            return true;
                        }
                        float dx = event.getRawX() - downX;
                        float dy = event.getRawY() - downY;
                        boolean released = event.getActionMasked() == MotionEvent.ACTION_UP;
                        dragging |= Math.max(Math.abs(dx), Math.abs(dy)) > touchSlop;
                        if (movesWindow) {
                            int x = clamp(start.left + Math.round(dx), area.left, area.right - start.width());
                            int y = clamp(start.top + Math.round(dy), area.top, area.bottom - start.height());
                            setOverlayFrame(content, layout, x, y, start.width(), start.height());
                        } else if (dragging) {
                            updateResize(dx, dy, released);
                        }
                        if (released) {
                            if (!movesWindow) content.setResizeHighlight(left, false);
                            if (layout.x != start.left || layout.y != start.top || layout.width != start.width()) {
                                saveMonitorFrame(layout, layout.width != start.width());
                            }
                            area = null;
                        }
                        return true;
                    case MotionEvent.ACTION_POINTER_UP:
                        if (event.getPointerId(event.getActionIndex()) == pointerId) cancelGesture();
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        cancelGesture();
                        return true;
                    default:
                        return false;
                }
            }

            private void updateResize(float dx, float dy, boolean released) {
                int edge = left ? start.right : start.left;
                int horizontalSpace = left ? edge - area.left : area.right - edge;
                int verticalSpace = area.bottom - start.top;
                int desired = start.width() + Math.round(CaptureOverlayResizePreview.widthDelta(
                        left ? -dx : dx, dy / MONITOR_ASPECT));
                int width = monitorWidth(desired, horizontalSpace, verticalSpace);
                int height = heightForWidth(width);
                if (released) {
                    CaptureOverlayResizePreview active = resizePreview;
                    if (active != null) {
                        active.finish(width, height, () -> {
                            if (resizePreview == active) {
                                resizePreview = null;
                                renderOverlay(repository.monitorItems().getValue());
                            }
                        });
                    }
                    setOverlayFrame(content, layout, left ? edge - width : edge, start.top, width, height);
                    return;
                }
                if (!previewAttempted) {
                    previewAttempted = true;
                    int envelopeWidth = monitorWidth(Integer.MAX_VALUE, horizontalSpace, verticalSpace);
                    try {
                        resizePreview = new CaptureOverlayResizePreview(windows, content, layout, envelopeWidth,
                                heightForWidth(envelopeWidth), left, width, height);
                    } catch (RuntimeException error) {
                        Log.w("CaptureSessionService", "Could not open monitor resize preview", error);
                    }
                }
                if (resizePreview != null) resizePreview.update(width, height);
            }

            private void cancelGesture() {
                if (area == null) return;
                if (movesWindow) {
                    setOverlayFrame(content, layout, start.left, start.top, start.width(), start.height());
                } else {
                    content.setResizeHighlight(left, false);
                    discardResizePreview();
                    renderOverlay(repository.monitorItems().getValue());
                }
                area = null;
            }
        });
        if (!movesWindow) {
            addResizeAction(content, handle, layout, motion, R.string.capture_overlay_enlarge, dp(24));
            addResizeAction(content, handle, layout, motion, R.string.capture_overlay_shrink, -dp(24));
        }
    }

    private void addResizeAction(CaptureOverlayPanel content, View handle, WindowManager.LayoutParams layout,
                                 Motion motion, int action, int delta) {
        ViewCompat.addAccessibilityAction(handle, content.getContext().getString(action), (view, args) -> {
            int originalWidth = layout.width;
            int edge = motion == Motion.RESIZE_LEFT ? layout.x + layout.width : layout.x;
            resizeMonitor(content, layout, monitorArea(), motion, edge, layout.y, layout.width + delta);
            if (layout.width != originalWidth) saveMonitorFrame(layout, true);
            return true;
        });
    }

    private void resizeMonitor(CaptureOverlayPanel content, WindowManager.LayoutParams layout, Rect area,
                               Motion motion, int edge, int top, int requestedWidth) {
        boolean left = motion == Motion.RESIZE_LEFT;
        int space = left ? edge - area.left : area.right - edge;
        int width = monitorWidth(requestedWidth, space, area.bottom - top);
        int x = left ? edge - width : edge;
        setOverlayFrame(content, layout, x, top, width, heightForWidth(width));
    }

    private static int heightForWidth(int width) { return Math.round(width * MONITOR_ASPECT); }

    private int monitorWidth(int requested, int horizontalSpace, int verticalSpace) {
        int max = Math.max(1, Math.min(horizontalSpace, (int) (verticalSpace / MONITOR_ASPECT)));
        return clamp(requested, Math.min(dp(MIN_MONITOR_WIDTH_DP), max), max);
    }

    private static int clamp(int value, int minimum, int maximum) {
        return Math.max(minimum, Math.min(value, maximum));
    }

    private void setOverlayFrame(CaptureOverlayPanel content, WindowManager.LayoutParams layout,
                                 int x, int y, int width, int height) {
        if (overlay != content || (layout.x == x && layout.y == y && layout.width == width && layout.height == height)) return;
        layout.x = x;
        layout.y = y;
        layout.width = width;
        layout.height = height;
        windows.updateViewLayout(content, layout);
    }

    private void saveMonitorFrame(WindowManager.LayoutParams layout, boolean saveWidth) {
        SharedPreferences.Editor change = getSharedPreferences("capture_control", MODE_PRIVATE).edit()
                .putInt("monitor_x", layout.x).putInt("monitor_y", layout.y);
        if (saveWidth) change.putFloat("monitor_width_dp", layout.width / density());
        change.apply();
    }

    private void confirmClear() {
        if (overlay == null || clearDialog != null) return;
        AlertDialog dialog = AppDialogs.builder(AppTheme.selected(this).windowContext(this))
                .setTitle(R.string.capture_overlay_clear_title)
                .setMessage(R.string.capture_overlay_clear_message)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.capture_overlay_clear_title, (unused, which) -> repository.clearMonitorItems())
                .create();
        Window window = dialog.getWindow();
        if (window == null) return;
        window.setType(overlayType());
        dialog.setOnDismissListener(unused -> clearDialog = null);
        try {
            clearDialog = dialog;
            dialog.show();
        } catch (RuntimeException error) {
            clearDialog = null;
        }
    }

    private static int overlayType() {
        return Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY : WindowManager.LayoutParams.TYPE_PHONE;
    }

    private float density() { return getResources().getDisplayMetrics().density; }

    private int dp(int value) { return AppDialogs.dp(this, value); }

    private void hideOverlay() {
        if (clearDialog != null) clearDialog.dismiss();
        discardResizePreview();
        if (overlay == null) return;
        repository.monitorItems().removeObserver(panelObserver);
        CaptureOverlayPanel previous = overlay;
        overlay = null;
        try { windows.removeViewImmediate(previous); } catch (IllegalArgumentException ignored) { }
    }

    private void discardResizePreview() {
        CaptureOverlayResizePreview active = resizePreview;
        resizePreview = null;
        if (active != null) active.dispose();
    }

    @Override public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        hideOverlay();
        update();
    }
    @Override public IBinder onBind(Intent intent) { return null; }
    @Override public void onDestroy() {
        starting=true;
        CaptureMonitor.changes().removeObserver(recordsObserver);
        HookStatusManager.state().removeObserver(stateObserver);
        MessengerService.connectionCount.removeObserver(connectionObserver);
        if (HookStatusManager.hasOpenSession() && !HookStatusManager.isHook()) {
            HookStatusManager.setHook(false);
        }
        hideOverlay();
        if (bound) unbindService(receiver);
        instance=null;
        stopForeground(true);
        super.onDestroy();
    }
}
