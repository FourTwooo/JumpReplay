package com.fourtwo.hookintent.replay;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.widget.Toast;

import com.fourtwo.hookintent.R;

import java.net.URISyntaxException;

/** Presents the result of an individual replay attempt with a toast. */
public final class ReplayFeedback {
    private static final int SENT = 1;
    private static final int CONFIRMED = 2;
    private static final int FAILED = 3;

    private ReplayFeedback() {}

    public static Attempt begin(Context context) {
        return new Attempt(context.getApplicationContext());
    }

    private static String label(Context context, int status, String failure) {
        if (status == SENT) return context.getString(R.string.replay_feedback_sent);
        if (status == CONFIRMED) return context.getString(R.string.replay_feedback_confirmed);
        return context.getString(R.string.replay_feedback_failed, failure);
    }

    private static String reason(Context context, Throwable error) {
        if (error instanceof ActivityNotFoundException) return context.getString(R.string.replay_feedback_no_activity);
        String detail = error instanceof URISyntaxException ? ((URISyntaxException) error).getReason()
                : error.getMessage();
        if (detail == null || detail.trim().isEmpty()) return error.getClass().getSimpleName();
        if (error instanceof SecurityException && detail.contains("Intent {")) {
            return context.getString(R.string.replay_feedback_permission_denied);
        }
        detail = detail.replaceAll("[\\p{Cntrl}]+", " ").trim();
        return detail.length() > 180 ? detail.substring(0, 180) + "…" : detail;
    }

    public static final class Attempt {
        private final Context app;
        private int status;
        private String detail = "";

        private Attempt(Context app) {
            this.app = app;
        }

        public void sent() { update(SENT, ""); }

        public void confirmed() { update(CONFIRMED, ""); }

        public void failed(Throwable error) { update(FAILED, reason(app, error)); }

        public synchronized void announce() {
            if (status == 0) return;
            Toast.makeText(app, label(app, status, detail),
                    status == FAILED ? Toast.LENGTH_LONG : Toast.LENGTH_SHORT).show();
        }

        private synchronized void update(int nextStatus, String failure) {
            if (status == CONFIRMED || status == FAILED || status == nextStatus) return;
            status = nextStatus;
            detail = failure;
        }
    }
}
