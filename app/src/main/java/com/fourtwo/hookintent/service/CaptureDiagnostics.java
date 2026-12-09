package com.fourtwo.hookintent.service;

/** Small status snapshot for a registered capture process. */
public final class CaptureDiagnostics {
    public static final String STATE = "capture_state";
    public static final String ACTIVE = "active";
    public static final String GLOBAL_PAUSED = "global_paused";
    public static final String PROCESS_PAUSED = "process_paused";
    public static final String LAST_RECEIVED_AT = "last_capture_received_at";
    public static final String LAST_UPLOAD_ERROR = "last_capture_upload_error";
    public static final String LAST_UPLOAD_ERROR_AT = "last_capture_upload_error_at";
    public static final String DELIVERY_ERROR = "delivery";
    public static final String QUEUE_ERROR = "queue";

    private CaptureDiagnostics() { }
}
