package com.aanotificationpopups.app;

import android.app.ActivityOptions;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.RemoteInput;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.service.notification.NotificationListenerService.Ranking;
import android.service.notification.NotificationListenerService.RankingMap;
import android.service.notification.StatusBarNotification;
import android.util.Log;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Copies the phone's notifications to Android Auto while the car is connected.
 *
 * Which notifications: the same ones the widget shows (same grouping rules, media players,
 * bubbles and Do Not Disturb left out, apps unchecked in "Choose apps" left out), with every
 * notification of a group sent as its own message.
 *
 * When the car connects, the notifications already on the phone go quietly into Android Auto's
 * list, newest last. After that, each new notification (and each update that would make the
 * phone alert again) pops up. A card already in the car is never quietly updated: if an app
 * changes a notification without alerting, the car keeps the earlier words.
 *
 * Android drops notifications from an app that posts more than about five a second, and refuses
 * more than 50 at once from one app. So messages are posted one at a time, a quarter of a second
 * apart, and only the newest {@link #MAX_FORWARDED} are kept in the car.
 *
 * All copies are in one group with a summary, so the phone's status bar shows one icon for this
 * app, the way it does for X or Reddit. The summary goes up in the quarter-second slot right after
 * the first copy (it counts towards the five-a-second limit too), and comes down with the last copy.
 */
final class Forwarder implements NotifListener.Watcher {

    /** Where the phone's notifications come from. In the app this is the notification listener. */
    interface Phone {
        StatusBarNotification[] active();
        RankingMap ranking();
        StatusBarNotification find(String key);
        void clear(String key);
    }

    static final int MAX_FORWARDED = 40;
    static final long GAP_MS = 250;
    /** After you reply, an app that re-posts its notification showing your own reply is cleared, not forwarded. */
    static final long ECHO_MS = 15_000;
    /** Gives the app a moment to take the reply before its notification is cleared. */
    static final long CLEAR_AFTER_REPLY_MS = 1_000;

    static final String ANDROID_AUTO = "com.google.android.projection.gearhead";

    private static Forwarder sInstance;

    static synchronized Forwarder get(Context ctx) {
        if (sInstance == null) sInstance = new Forwarder(ctx.getApplicationContext(), new ListenerPhone());
        return sInstance;
    }

    /** For tests. */
    static synchronized void setForTest(Forwarder f) { sInstance = f; }

    private static final class Sent {
        final String sig;
        final boolean ongoing;
        Sent(String sig, boolean ongoing) { this.sig = sig; this.ongoing = ongoing; }
    }

    private static final class Job {
        final String key;
        boolean pop;
        String note;
        Job(String key, boolean pop) { this.key = key; this.pop = pop; }
    }

    private final Context ctx;
    private final Phone phone;
    private final NotificationManager nm;
    private final Handler main = new Handler(Looper.getMainLooper());

    private boolean connected;
    /** Forwarded messages now in the car, oldest first. */
    private final LinkedHashMap<String, Sent> sent = new LinkedHashMap<>();
    /** Every notification the car has been told about since it connected (even ones past the limit). */
    private final Set<String> known = new HashSet<>();
    private final LinkedHashMap<String, Job> popQueue = new LinkedHashMap<>();
    private final LinkedHashMap<String, Job> quietQueue = new LinkedHashMap<>();
    private final Map<String, Long> repliedAt = new HashMap<>();
    /** Messages you cleared, replied to or played in the car, with what they said then. They stay out until they change. */
    private final Map<String, String> retired = new HashMap<>();
    private boolean pumping;
    /** When the last message was posted (uptime). Starts far in the past, so the first one goes straight away. */
    private long lastPostAt = Long.MIN_VALUE / 2;
    /** A copy is up and the group's summary isn't: post the summary in the next slot. */
    private boolean summaryDue;

    Forwarder(Context ctx, Phone phone) {
        this.ctx = ctx;
        this.phone = phone;
        this.nm = ctx.getSystemService(NotificationManager.class);
    }

    boolean isConnected() { return connected; }
    int forwardedCount() { return sent.size(); }

    static void createChannels(Context ctx) {
        NotificationManager nm = ctx.getSystemService(NotificationManager.class);
        NotificationChannel pop = new NotificationChannel(CarMessage.CHANNEL_NEW,
                "New notifications in the car", NotificationManager.IMPORTANCE_HIGH);
        pop.setDescription("Pops up on the Android Auto screen. Only used while you're connected to the car.");
        NotificationChannel quiet = new NotificationChannel(CarMessage.CHANNEL_EARLIER,
                "Earlier notifications in the car", NotificationManager.IMPORTANCE_DEFAULT);
        quiet.setDescription("Notifications that were already on your phone when the car connected. They go into Android Auto's list without popping up.");
        quiet.setSound(null, null);
        quiet.enableVibration(false);
        nm.createNotificationChannel(pop);
        nm.createNotificationChannel(quiet);
    }

    // ---- Car connection ----

    void setConnected(boolean on) {
        if (on == connected) return;
        connected = on;
        clearAll();
        if (on) {
            createChannels(ctx);
            sync(true);
        }
    }

    /** The notification listener restarted: forget what was sent and start over quietly. */
    void restart() {
        if (!connected) return;
        clearAll();
        sync(true);
    }

    private void clearAll() {
        popQueue.clear();
        quietQueue.clear();
        main.removeCallbacks(pump);
        pumping = false;
        summaryDue = false;
        sent.clear();
        known.clear();
        repliedAt.clear();
        retired.clear();
        try {
            nm.cancelAll();
        } catch (RuntimeException e) {
            Log.w(NotifListener.TAG, "cancelAll failed", e);
        }
    }

    @Override
    public void onShadeChanged() {
        if (connected) sync(false);
    }

    // ---- Deciding what the car should show ----

    void sync(boolean firstLook) {
        StatusBarNotification[] active = phone.active();
        RankingMap rm = phone.ranking();
        List<ShadeModel.TopItem> items = ShadeModel.build(active, rm, Prefs.hiddenApps(ctx));

        // Every group member on its own, the way option A shows them.
        List<ShadeModel.Entry> all = new ArrayList<>();
        for (ShadeModel.TopItem t : items) {
            if (t.isGroup()) all.addAll(t.children);
            else all.add(t.single);
        }
        String own = ctx.getPackageName();
        List<ShadeModel.Entry> wanted = new ArrayList<>();
        for (ShadeModel.Entry e : all) {
            String pkg = e.sbn.getPackageName();
            if (own.equals(pkg) || ANDROID_AUTO.equals(pkg)) continue;
            wanted.add(e);
        }
        // Newest first, then keep the newest MAX_FORWARDED.
        Collections.sort(wanted, (a, b) -> Long.compare(b.recency, a.recency));
        Set<String> allKeys = new HashSet<>();
        for (ShadeModel.Entry e : wanted) allKeys.add(e.key);
        if (wanted.size() > MAX_FORWARDED) wanted = new ArrayList<>(wanted.subList(0, MAX_FORWARDED));
        Map<String, ShadeModel.Entry> keep = new HashMap<>();
        for (ShadeModel.Entry e : wanted) keep.put(e.key, e);

        // Gone from the phone (or pushed past the limit): take it out of the car.
        for (String key : new ArrayList<>(sent.keySet())) {
            if (!keep.containsKey(key)) cancelInCar(key);
        }
        for (String key : new ArrayList<>(popQueue.keySet())) if (!keep.containsKey(key)) popQueue.remove(key);
        for (String key : new ArrayList<>(quietQueue.keySet())) if (!keep.containsKey(key)) quietQueue.remove(key);

        // Oldest first, so the newest ends up on top of Android Auto's list.
        Collections.reverse(wanted);
        long now = SystemClock.elapsedRealtime();
        for (ShadeModel.Entry e : wanted) {
            Notification n = e.sbn.getNotification();
            boolean ongoing = (n.flags & Notification.FLAG_ONGOING_EVENT) != 0;
            Long replied = repliedAt.get(e.key);
            if (replied != null && now - replied < ECHO_MS && CarMessage.newestIsYours(e.sbn)) {
                // The app re-posted its notification to show your reply: clear it, as replying in the car does.
                phone.clear(e.key);
                continue;
            }
            String sig = signature(e, ongoing);
            String gone = retired.get(e.key);
            if (gone != null) {
                if (gone.equals(sig)) continue;
                retired.remove(e.key);   // something new arrived in it: show it again
            }
            Sent before = sent.get(e.key);
            if (before != null && before.sig.equals(sig)) continue;

            boolean isNew = !known.contains(e.key);
            boolean pop;
            if (firstLook) {
                pop = false;
            } else if (isNew) {
                pop = true;
            } else {
                // An update: pops only when the phone itself would alert again for it.
                pop = !ongoing && (n.flags & Notification.FLAG_ONLY_ALERT_ONCE) == 0;
            }
            if (pop && peekSuppressed(e.ranking)) pop = false;   // Do Not Disturb hides pop-ups
            // A card already in the car is never quietly updated: each change makes Android Auto
            // redraw its message list, which can make cards expand, shrink and scroll the screen.
            // It is only re-sent when the phone would alert for the change (a new message).
            if (before != null && !pop) continue;

            sent.remove(e.key);
            sent.put(e.key, new Sent(sig, ongoing));
            enqueue(e.key, pop, null);
        }
        known.clear();
        known.addAll(allKeys);
        retired.keySet().retainAll(allKeys);
        dropSummaryIfEmpty();
        startPump();
    }

    private static boolean peekSuppressed(Ranking r) {
        return r != null && (r.getSuppressedVisualEffects()
                & NotificationManager.Policy.SUPPRESSED_EFFECT_PEEK) != 0;
    }

    /** What has to change for the car's copy to be updated. Ongoing ones (timers, downloads) only on a new title. */
    private String signature(ShadeModel.Entry e, boolean ongoing) {
        CarMessage.Words w = CarMessage.words(ctx, e.sbn, e.ranking);
        if (ongoing) return "ongoing\n" + w.sender;
        StringBuilder sb = new StringBuilder(w.sender).append('\n').append(w.text);
        for (String s : w.earlier) sb.append('\n').append(s);
        return sb.toString();
    }

    // ---- Posting, one at a time ----

    private void enqueue(String key, boolean pop, String note) {
        Job old = popQueue.remove(key);
        if (old == null) old = quietQueue.remove(key);
        Job j = new Job(key, pop || (old != null && old.pop));
        j.note = note;
        if (j.pop) popQueue.put(key, j); else quietQueue.put(key, j);
    }

    private void startPump() {
        if (pumping || (!summaryDue && popQueue.isEmpty() && quietQueue.isEmpty())) return;
        pumping = true;
        long wait = Math.max(0, lastPostAt + GAP_MS - SystemClock.uptimeMillis());
        main.postDelayed(pump, wait);
    }

    private final Runnable pump = new Runnable() {
        @Override public void run() {
            pumping = false;
            if (!connected) return;
            if (summaryDue) {
                summaryDue = false;
                if (!sent.isEmpty()) {
                    postSummary();
                    lastPostAt = SystemClock.uptimeMillis();
                    startPump();
                    return;
                }
            }
            Job j = take(popQueue);
            if (j == null) j = take(quietQueue);
            if (j == null) return;
            if (post(j) && !summaryShown()) summaryDue = true;
            lastPostAt = SystemClock.uptimeMillis();
            startPump();
        }
    };

    private static Job take(LinkedHashMap<String, Job> q) {
        if (q.isEmpty()) return null;
        String k = q.keySet().iterator().next();
        return q.remove(k);
    }

    /** Posts one copy. Returns whether it went up. */
    private boolean post(Job j) {
        StatusBarNotification sbn = phone.find(j.key);
        if (sbn == null || !sent.containsKey(j.key)) return false;
        Ranking r = null;
        RankingMap rm = phone.ranking();
        if (rm != null) {
            Ranking tmp = new Ranking();
            if (rm.getRanking(j.key, tmp)) r = tmp;
        }
        try {
            nm.notify(j.key, CarMessage.ID, CarMessage.build(ctx, sbn, r, j.pop, j.note));
            return true;
        } catch (RuntimeException e) {
            Log.w(NotifListener.TAG, "posting to the car failed", e);
            return false;
        }
    }

    private void postSummary() {
        try {
            nm.notify(CarMessage.SUMMARY_TAG, CarMessage.ID, CarMessage.summary(ctx));
        } catch (RuntimeException e) {
            Log.w(NotifListener.TAG, "posting the group summary failed", e);
        }
    }

    /** Is the group's summary on the phone? (Swiping the bundle away on the phone removes it.) */
    private boolean summaryShown() {
        try {
            for (StatusBarNotification s : nm.getActiveNotifications()) {
                if (s.getId() == CarMessage.ID && CarMessage.SUMMARY_TAG.equals(s.getTag())) return true;
            }
        } catch (RuntimeException ignored) {
        }
        return false;
    }

    private void cancelInCar(String key) {
        sent.remove(key);
        popQueue.remove(key);
        quietQueue.remove(key);
        try {
            nm.cancel(key, CarMessage.ID);
        } catch (RuntimeException ignored) {
        }
    }

    /** The last copy is gone: take the bundle's summary down with it. */
    private void dropSummaryIfEmpty() {
        if (!sent.isEmpty()) return;
        summaryDue = false;
        try {
            nm.cancel(CarMessage.SUMMARY_TAG, CarMessage.ID);
        } catch (RuntimeException ignored) {
        }
    }

    // ---- What you do in the car ----

    /** You replied by voice in the car. Sends it through the app's own Reply button, then clears it. */
    void onReply(String key, CharSequence text) {
        if (key == null) return;
        StatusBarNotification sbn = phone.find(key);
        NotifActions.Act act = null;
        if (sbn != null) {
            for (NotifActions.Act a : NotifActions.list(sbn.getNotification())) {
                if (a.reply != null) { act = a; break; }
            }
        }
        String reply = text == null ? "" : text.toString().trim();
        if (act == null || reply.isEmpty()) {
            if (sbn != null && sent.containsKey(key)) {
                String app = String.valueOf(NotifContent.appName(ctx, sbn));
                String why = reply.isEmpty() ? "Nothing was heard, so nothing was sent."
                        : "Not sent: " + app + " doesn't take replies from notifications.";
                // Android Auto waits for the message to change after a reply; this tells it (and you) why.
                sent.put(key, new Sent("note\n" + SystemClock.elapsedRealtime(), false));
                enqueue(key, false, why);
                startPump();
            }
            return;
        }
        try {
            Intent fill = new Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND);
            Bundle results = new Bundle();
            results.putCharSequence(act.reply.getResultKey(), reply);
            RemoteInput.addResultsToIntent(act.inputs, fill, results);
            RemoteInput.setResultsSource(fill, RemoteInput.SOURCE_FREE_FORM_INPUT);
            ActivityOptions opts = ActivityOptions.makeBasic();
            opts.setPendingIntentBackgroundActivityStartMode(android.os.Build.VERSION.SDK_INT >= 36
                    ? ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
                    : ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED);
            act.intent.send(ctx, 0, fill, null, null, null, opts.toBundle());
        } catch (PendingIntent.CanceledException | RuntimeException e) {
            Log.w(NotifListener.TAG, "reply failed", e);
        }
        repliedAt.put(key, SystemClock.elapsedRealtime());
        retire(key);
        main.postDelayed(() -> phone.clear(key), CLEAR_AFTER_REPLY_MS);
    }

    /** Android Auto marked the message read (after reading it aloud). Tells the app, then clears it. */
    void onMarkRead(String key) {
        if (key == null) return;
        StatusBarNotification sbn = phone.find(key);
        if (sbn != null && sbn.getNotification().actions != null) {
            for (Notification.Action a : sbn.getNotification().actions) {
                if (a != null && a.actionIntent != null
                        && a.getSemanticAction() == Notification.Action.SEMANTIC_ACTION_MARK_AS_READ) {
                    try {
                        a.actionIntent.send();
                    } catch (PendingIntent.CanceledException | RuntimeException e) {
                        Log.w(NotifListener.TAG, "mark as read failed", e);
                    }
                    break;
                }
            }
        }
        retire(key);
        phone.clear(key);
    }

    /** You cleared the message in the car. Clears it from the phone too. */
    void onDismissed(String key) {
        if (key == null || !connected) return;
        retire(key);
        phone.clear(key);
    }

    /**
     * Takes a message out of the car and keeps it out while it says the same thing. (Some
     * notifications can't be cleared from the phone, and an app may take a moment to clear one.)
     */
    private void retire(String key) {
        Sent s = sent.get(key);
        String sig = s != null ? s.sig : null;
        if (sig == null) {
            StatusBarNotification sbn = phone.find(key);
            if (sbn != null) {
                ShadeModel.Entry e = new ShadeModel.Entry();
                e.sbn = sbn;
                e.key = key;
                sig = signature(e, (sbn.getNotification().flags & Notification.FLAG_ONGOING_EVENT) != 0);
            }
        }
        if (sig != null) retired.put(key, sig);
        cancelInCar(key);
        dropSummaryIfEmpty();
    }

    /** The real phone, through the notification listener. */
    static final class ListenerPhone implements Phone {
        @Override public StatusBarNotification[] active() {
            NotifListener l = NotifListener.sInstance;
            if (l == null) return new StatusBarNotification[0];
            try {
                StatusBarNotification[] a = l.getActiveNotifications();
                return a != null ? a : new StatusBarNotification[0];
            } catch (RuntimeException e) {
                return new StatusBarNotification[0];
            }
        }

        @Override public RankingMap ranking() {
            NotifListener l = NotifListener.sInstance;
            try {
                return l != null ? l.getCurrentRanking() : null;
            } catch (RuntimeException e) {
                return null;
            }
        }

        @Override public StatusBarNotification find(String key) { return NotifListener.findActive(key); }
        @Override public void clear(String key) { NotifListener.clear(key); }
    }
}
