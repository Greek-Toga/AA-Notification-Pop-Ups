package com.aanotificationpopups.app;

import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArraySet;

/**
 * Receives every change to the notification shade and tells the forwarder, which copies
 * notifications to Android Auto. Bursts of changes are batched into one update. Everything
 * runs on the main thread. While notification access is on, Android keeps this service
 * running, so it is also where the app watches for the car connecting.
 */
public class NotifListener extends NotificationListenerService {

    static final String TAG = "AAPopUps";

    /** Something that wants to hear when the shade changed (the forwarder). */
    interface Watcher { void onShadeChanged(); }

    static volatile NotifListener sInstance;

    private static final long DEBOUNCE_MS = 150;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Set<Watcher> WATCHERS = new CopyOnWriteArraySet<>();

    private static final Runnable NOTIFY = new Runnable() {
        @Override public void run() {
            for (Watcher w : WATCHERS) {
                try {
                    w.onShadeChanged();
                } catch (RuntimeException e) {
                    Log.w(TAG, "update failed", e);
                }
            }
        }
    };

    static void watch(Watcher w) { WATCHERS.add(w); }
    static void unwatch(Watcher w) { WATCHERS.remove(w); }

    /** Schedule an update of everything watching. Safe to call from anywhere. */
    static void changed(boolean immediate) {
        MAIN.removeCallbacks(NOTIFY);
        MAIN.postDelayed(NOTIFY, immediate ? 0 : DEBOUNCE_MS);
    }

    static boolean hasAccess(Context ctx) {
        NotificationManager nm = ctx.getSystemService(NotificationManager.class);
        return nm != null && nm.isNotificationListenerAccessGranted(
                new ComponentName(ctx, NotifListener.class));
    }

    /** Ask the system to reconnect us if access is granted but we are not running. */
    static void ensureConnected(Context ctx) {
        if (sInstance == null && hasAccess(ctx)) {
            try {
                requestRebind(new ComponentName(ctx, NotifListener.class));
            } catch (RuntimeException ignored) {
            }
        }
    }

    /** The live notification with this key, or null if it is gone. */
    static StatusBarNotification findActive(String key) {
        NotifListener l = sInstance;
        if (l == null || key == null) return null;
        try {
            StatusBarNotification[] arr = l.getActiveNotifications(new String[]{key});
            if (arr != null) {
                for (StatusBarNotification s : arr) if (s != null && key.equals(s.getKey())) return s;
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "lookup failed", e);
        }
        return null;
    }

    /** Clear a notification from the phone's shade, as swiping it away there would. */
    static boolean clear(String key) {
        NotifListener l = sInstance;
        if (l == null || key == null) return false;
        try {
            l.cancelNotification(key);
            changed(false);
            return true;
        } catch (RuntimeException e) {
            Log.w(TAG, "clear failed", e);
            return false;
        }
    }

    private void remember(StatusBarNotification[] active) {
        if (active == null) return;
        Set<String> posting = new HashSet<>();
        for (StatusBarNotification sbn : active) {
            if (sbn != null && !ShadeModel.isMedia(sbn.getNotification())) posting.add(sbn.getPackageName());
        }
        Prefs.markSeen(this, posting);
    }

    private CarLink car;

    @Override
    public void onListenerConnected() {
        sInstance = this;
        try {
            remember(getActiveNotifications());
        } catch (RuntimeException ignored) {
        }
        Forwarder f = Forwarder.get(this);
        watch(f);
        f.restart();
        if (car == null) car = new CarLink(this, f::setConnected);
        try {
            car.start();
        } catch (RuntimeException e) {
            Log.w(TAG, "can't watch the car connection", e);
        }
    }

    @Override
    public void onListenerDisconnected() {
        stopWatchingCar();
    }

    @Override
    public void onDestroy() {
        stopWatchingCar();
        super.onDestroy();
    }

    private void stopWatchingCar() {
        if (sInstance == this) sInstance = null;
        if (car != null) car.stop();
        Forwarder f = Forwarder.get(this);
        unwatch(f);
        f.setConnected(false);
    }

    @Override
    public void onNotificationPosted(StatusBarNotification sbn, RankingMap rankingMap) {
        if (sbn != null && !ShadeModel.isMedia(sbn.getNotification())) {
            Set<String> one = new HashSet<>();
            one.add(sbn.getPackageName());
            Prefs.markSeen(this, one);
        }
        changed(false);
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn, RankingMap rankingMap) {
        changed(false);
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification sbn, RankingMap rankingMap, int reason) {
        changed(false);
    }

    @Override
    public void onNotificationRankingUpdate(RankingMap rankingMap) {
        changed(false);
    }
}
