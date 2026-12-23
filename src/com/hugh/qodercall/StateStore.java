package com.hugh.qodercall;

import android.content.Context;
import android.content.SharedPreferences;

final class StateStore {
    private static final String FILE = "qoder_call_state";
    static final String KEY_REQUEST_AT = "request_at";
    static final String KEY_DONE_AT = "done_at";
    static final String KEY_AWAIT_ACCESSIBILITY = "await_accessibility";

    private StateStore() {}

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    static void requestCall(Context context) {
        long now = System.currentTimeMillis();
        prefs(context).edit().putLong(KEY_REQUEST_AT, now).putLong(KEY_DONE_AT, -1L).apply();
    }

    static void cancelPending(Context context) {
        SharedPreferences p = prefs(context);
        long req = p.getLong(KEY_REQUEST_AT, 0L);
        prefs(context).edit().putLong(KEY_DONE_AT, req).apply();
    }
}
