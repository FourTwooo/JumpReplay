package com.fourtwo.hookintent.service;

import android.app.Application;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(application = Application.class, sdk = 33)
public class MessengerServiceTest {
    @Test public void nullRegistrationCannotCrashGlobalToggleAndDuplicateRegistrationIsReplaced() throws Exception {
        MessengerService service = Robolectric.buildService(MessengerService.class).create().get();
        Messenger receiver = new Messenger(service.onBind(new Intent()));
        receiver.send(Message.obtain(null, MessengerService.MSG_REGISTER_CLIENT));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        service.notifyClients(new Bundle());
        assertTrue(service.getConnectedClients().isEmpty());
        Messenger client = new Messenger(new Handler(Looper.getMainLooper()));
        for (int index = 0; index < 2; index++) {
            Message registration = Message.obtain(null, MessengerService.MSG_REGISTER_CLIENT);
            registration.replyTo = client;
            Bundle info = new Bundle(); info.putString("packageName", "any.scope.or.lspatch.app");
            registration.setData(info); receiver.send(registration);
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(1, service.getConnectedClients().size());
        assertEquals("any.scope.or.lspatch.app", service.getConnectedClients().get(0).getString("packageName"));
        Message unregister = Message.obtain(null, MessengerService.MSG_UNREGISTER_CLIENT); unregister.replyTo = client;
        receiver.send(unregister); Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue(service.getConnectedClients().isEmpty());
        service.onDestroy();
    }

    @Test public void diagnosticsStayWithTheirRegisteredProcessAndReachOpenObservers() throws Exception {
        MessengerService service = Robolectric.buildService(MessengerService.class).create().get();
        Messenger receiver = new Messenger(service.onBind(new Intent()));
        Messenger first = new Messenger(new Handler(Looper.getMainLooper()));
        Messenger second = new Messenger(new Handler(Looper.getMainLooper()));
        try {
            Bundle state = new Bundle();
            state.putString(CaptureDiagnostics.STATE, CaptureDiagnostics.ACTIVE);
            state.putLong(CaptureDiagnostics.LAST_RECEIVED_AT, 123);
            send(receiver, first, MessengerService.MSG_REGISTER_CLIENT, state);
            send(receiver, second, MessengerService.MSG_REGISTER_CLIENT, new Bundle());

            Bundle diagnostics = new Bundle();
            diagnostics.putString(CaptureDiagnostics.STATE, CaptureDiagnostics.PROCESS_PAUSED);
            diagnostics.putString(CaptureDiagnostics.LAST_UPLOAD_ERROR, CaptureDiagnostics.DELIVERY_ERROR);
            diagnostics.putLong(CaptureDiagnostics.LAST_UPLOAD_ERROR_AT, 456);
            send(receiver, first, MessengerService.MSG_CLIENT_DIAGNOSTICS, diagnostics);
            Shadows.shadowOf(Looper.getMainLooper()).idleFor(250, TimeUnit.MILLISECONDS);

            List<Bundle> clients = MessengerService.connectedClients().getValue();
            assertEquals(2, clients.size());
            assertEquals(CaptureDiagnostics.PROCESS_PAUSED, clients.get(0).getString(CaptureDiagnostics.STATE));
            assertEquals(CaptureDiagnostics.DELIVERY_ERROR, clients.get(0).getString(CaptureDiagnostics.LAST_UPLOAD_ERROR));
            assertEquals(456L, clients.get(0).getLong(CaptureDiagnostics.LAST_UPLOAD_ERROR_AT));
            assertFalse(clients.get(0).containsKey(CaptureDiagnostics.LAST_RECEIVED_AT));
            assertFalse(clients.get(1).containsKey(CaptureDiagnostics.STATE));
            assertFalse(clients.get(1).containsKey(CaptureDiagnostics.LAST_UPLOAD_ERROR));

            send(receiver, first, MessengerService.MSG_UNREGISTER_CLIENT, new Bundle());
            send(receiver, first, MessengerService.MSG_REGISTER_CLIENT, diagnostics);
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            assertEquals(CaptureDiagnostics.DELIVERY_ERROR, MessengerService.connectedClients().getValue()
                    .get(1).getString(CaptureDiagnostics.LAST_UPLOAD_ERROR));
        } finally {
            service.onDestroy();
        }
    }

    private static void send(Messenger receiver, Messenger client, int type, Bundle data) throws Exception {
        Message message = Message.obtain(null, type);
        message.replyTo = client;
        message.setData(data);
        receiver.send(message);
    }
}
