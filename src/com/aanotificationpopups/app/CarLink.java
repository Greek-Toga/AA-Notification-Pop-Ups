package com.aanotificationpopups.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Knows whether the phone is connected to Android Auto. Android Auto publishes this through a
 * small content provider and announces every change with a broadcast; this is the same
 * mechanism the Android for Cars App Library's CarConnection class reads, without the library.
 */
final class CarLink {

    interface Listener { void onCarChanged(boolean connected); }

    static final Uri URI = new Uri.Builder().scheme("content").authority("androidx.car.app.connection").build();
    static final String ACTION_UPDATED = "androidx.car.app.connection.action.CAR_CONNECTION_UPDATED";
    private static final String COLUMN = "CarConnectionState";

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();

    private final Context ctx;
    private final Listener listener;
    private boolean registered;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { query(); }
    };

    CarLink(Context ctx, Listener listener) {
        this.ctx = ctx.getApplicationContext();
        this.listener = listener;
    }

    void start() {
        if (!registered) {
            // Android Auto sends this broadcast from its own app, so the receiver must be exported.
            ctx.registerReceiver(receiver, new IntentFilter(ACTION_UPDATED), Context.RECEIVER_EXPORTED);
            registered = true;
        }
        query();
    }

    void stop() {
        if (registered) {
            try { ctx.unregisterReceiver(receiver); } catch (RuntimeException ignored) { }
            registered = false;
        }
    }

    /** Asks Android Auto for its state off the main thread, then reports it on the main thread. */
    void query() {
        IO.execute(() -> {
            boolean connected = false;
            try (Cursor c = ctx.getContentResolver().query(URI, new String[]{COLUMN}, null, null, null)) {
                if (c != null) {
                    int col = c.getColumnIndex(COLUMN);
                    // 0 = not connected, 1 = car with Android built in, 2 = Android Auto (projection).
                    if (col >= 0 && c.moveToNext()) connected = c.getInt(col) != 0;
                }
            } catch (RuntimeException e) {
                Log.w(NotifListener.TAG, "car state query failed", e);
            }
            final boolean result = connected;
            MAIN.post(() -> listener.onCarChanged(result));
        });
    }
}
