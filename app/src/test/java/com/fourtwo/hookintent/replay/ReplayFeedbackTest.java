package com.fourtwo.hookintent.replay;

import android.app.Application;
import android.content.ActivityNotFoundException;
import android.content.Context;

import com.fourtwo.hookintent.R;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowToast;

import java.net.URISyntaxException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 33)
public class ReplayFeedbackTest {
    @Test public void announcesOnlyTheResultOfTheCurrentAttempt() {
        Context context = RuntimeEnvironment.getApplication();
        ReplayFeedback.Attempt first = ReplayFeedback.begin(context);
        first.announce();
        assertNull(ShadowToast.getTextOfLatestToast());
        first.failed(new IllegalStateException("Target did not appear"));
        first.announce();
        assertEquals(context.getString(R.string.replay_feedback_failed, "Target did not appear"),
                ShadowToast.getTextOfLatestToast());

        ReplayFeedback.Attempt next = ReplayFeedback.begin(context);
        next.sent();
        next.announce();
        assertEquals(context.getString(R.string.replay_feedback_sent), ShadowToast.getTextOfLatestToast());

        next.confirmed();
        next.announce();
        assertEquals(context.getString(R.string.replay_feedback_confirmed), ShadowToast.getTextOfLatestToast());
    }

    @Test public void keepsUriInputOutOfFailureReasonsAndRetainsTerminalResult() {
        Context context = RuntimeEnvironment.getApplication();
        ReplayFeedback.Attempt attempt = ReplayFeedback.begin(context);
        attempt.sent();
        attempt.failed(new URISyntaxException("private intent payload", "Malformed intent"));
        attempt.confirmed();
        attempt.announce();
        assertEquals(context.getString(R.string.replay_feedback_failed, "Malformed intent"),
                ShadowToast.getTextOfLatestToast());
    }

    @Test public void localizesMissingTargetAndPermissionFailure() {
        Context context = RuntimeEnvironment.getApplication();
        ReplayFeedback.Attempt missingTarget = ReplayFeedback.begin(context);
        missingTarget.failed(new ActivityNotFoundException("Intent { private intent payload }"));
        missingTarget.announce();
        assertEquals(context.getString(R.string.replay_feedback_failed,
                context.getString(R.string.replay_feedback_no_activity)), ShadowToast.getTextOfLatestToast());

        ReplayFeedback.Attempt permissionDenied = ReplayFeedback.begin(context);
        permissionDenied.failed(new SecurityException("Permission Denial: Intent { private intent payload }"));
        permissionDenied.announce();
        assertEquals(context.getString(R.string.replay_feedback_failed,
                context.getString(R.string.replay_feedback_permission_denied)), ShadowToast.getTextOfLatestToast());
    }
}
