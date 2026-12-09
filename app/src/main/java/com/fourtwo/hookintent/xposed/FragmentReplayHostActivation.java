package com.fourtwo.hookintent.xposed;

import android.app.Activity;
import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Handler;
import android.os.Process;
import android.os.SystemClock;

import com.fourtwo.hookintent.base.DataConverter;

import java.util.Collection;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Brings a verified replay descriptor's Activity to the front in its original app process. */
final class FragmentReplayHostActivation {
    private static final long POLL_MS = 100;
    private static final long FOREGROUND_SETTLE_MS = 120;
    private final Handler main;
    private final Supplier<? extends Collection<Activity>> resumed;
    private Activation pending;

    FragmentReplayHostActivation(Handler main, Supplier<? extends Collection<Activity>> resumed) {
        this.main = main;
        this.resumed = resumed;
    }

    void await(String host, long deadline, Consumer<Exception> complete) {
        pending = new Activation(host, deadline, complete);
        pending.run();
    }

    void foregroundChanged() {
        Activation waiting = pending;
        if (waiting == null) return;
        main.removeCallbacks(waiting);
        main.post(waiting);
    }

    private final class Activation implements Runnable {
        private final String host;
        private final long deadline;
        private final Consumer<Exception> complete;
        private Activity foreground;
        private long foregroundSince;
        private boolean requested;

        Activation(String host, long deadline, Consumer<Exception> complete) {
            this.host = host;
            this.deadline = deadline;
            this.complete = complete;
        }

        @Override public void run() {
            if (pending != this) return;
            long now = SystemClock.uptimeMillis();
            if (now >= deadline) {
                String detail = requested ? "已请求打开 Fragment 宿主，但它未到达前台"
                        : "目标应用未获得前台焦点，无法打开 Fragment 宿主";
                finish(new IllegalStateException(detail + "：" + host));
                return;
            }
            Activity focused = null;
            for (Activity candidate : resumed.get()) {
                if (candidate.isFinishing() || candidate.isDestroyed() || !candidate.hasWindowFocus()) continue;
                if (focused != null) {
                    finish(new IllegalStateException("检测到多个前台 Activity，无法确定 Fragment 重放窗口"));
                    return;
                }
                focused = candidate;
            }
            if (focused != null && host.equals(focused.getClass().getName())) {
                finish(null);
                return;
            }
            if (focused != foreground) {
                foreground = focused;
                foregroundSince = now;
            }
            long nextCheck = Math.min(deadline, now + POLL_MS);
            if (!requested && foreground != null) {
                // Give an intermediate Activity a short chance to hand off to the recorded host.
                long launchAt = foregroundSince + FOREGROUND_SETTLE_MS;
                if (now < launchAt) {
                    nextCheck = Math.min(nextCheck, launchAt);
                } else {
                    requested = true;
                    try {
                        launch(foreground, host);
                    } catch (PackageManager.NameNotFoundException missing) {
                        finish(new IllegalStateException("找不到记录中的 Fragment 宿主 Activity：" + host, missing));
                        return;
                    } catch (RuntimeException error) {
                        finish(new IllegalStateException("目标应用无法打开 Fragment 宿主 Activity：" + host, error));
                        return;
                    }
                }
            }
            main.postAtTime(this, nextCheck);
        }

        private void finish(Exception error) {
            pending = null;
            main.removeCallbacks(this);
            complete.accept(error);
        }
    }

    private static void launch(Activity foreground, String host) throws PackageManager.NameNotFoundException {
        String pkg = foreground.getPackageName();
        ComponentName target = new ComponentName(pkg, host);
        ActivityInfo activity = foreground.getPackageManager().getActivityInfo(target, 0);
        String process = Build.VERSION.SDK_INT >= 28 ? Application.getProcessName()
                : DataConverter.getCurrentProcessName(foreground);
        if (!pkg.equals(activity.packageName) || activity.applicationInfo == null
                || activity.applicationInfo.uid != Process.myUid() || process == null
                || !process.equals(activity.processName)) {
            throw new SecurityException("Fragment 宿主不属于已验证的目标进程");
        }
        foreground.startActivity(new Intent().setComponent(target).addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
    }
}
