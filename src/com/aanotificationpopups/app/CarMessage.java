package com.aanotificationpopups.app;

import android.app.Notification;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.NotificationListenerService.Ranking;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;

import androidx.core.app.NotificationCompat;
import androidx.core.app.Person;
import androidx.core.app.RemoteInput;
import androidx.core.graphics.drawable.IconCompat;

/**
 * Turns one phone notification into the chat-style message notification that Android Auto
 * shows: a MessagingStyle notification with a Reply action and an invisible Mark-as-read action,
 * which is what Android Auto requires before it will show a message in the car.
 */
final class CarMessage {

    static final String CHANNEL_NEW = "car_new";          // pops up in the car
    static final String CHANNEL_EARLIER = "car_earlier";  // goes quietly into the list

    static final String ACTION_REPLY = "com.aanotificationpopups.app.REPLY";
    static final String ACTION_READ = "com.aanotificationpopups.app.READ";
    static final String ACTION_DISMISS = "com.aanotificationpopups.app.DISMISS";
    static final String EXTRA_KEY = "key";
    static final String REPLY_KEY = "reply";

    /** Every forwarded message uses this id; the original notification's key is the tag. */
    static final int ID = 1;

    /**
     * Every copy is in this one group, the way X or Reddit group their own notifications, so the
     * phone's status bar shows one icon for the app from the first copy on, instead of one icon per
     * copy until Android bundles them by itself.
     */
    static final String GROUP = "car";
    /** Tag of the group's summary (with {@link #ID}). Original keys always contain '|', so it can't clash. */
    static final String SUMMARY_TAG = "summary";

    /** A chat with one person carries at most this many of its unread messages. */
    static final int MAX_MESSAGES = 10;

    private static final int AVATAR_PX = 128;

    private CarMessage() {}

    /** The words a card shows and Play reads, without the styling. */
    static final class Words {
        String sender;     // "Reddit · r/AndroidAuto"
        String text;       // newest message, in full
        String[] earlier;  // older unread messages of a one-person chat, oldest first (may be empty)
        boolean[] earlierFromYou;
        long when;
    }

    static Words words(Context ctx, StatusBarNotification sbn, Ranking ranking) {
        NotifContent.Content c = NotifContent.content(sbn, ranking);
        Words w = new Words();
        String app = str(NotifContent.appName(ctx, sbn));
        String title = str(c.title);
        if (title.isEmpty() || title.equals(app)) w.sender = app;
        else w.sender = app + " · " + title;

        Notification n = sbn.getNotification();
        long posted = sbn.getPostTime();
        w.when = (n.when > 0 && n.when <= posted + 1000) ? n.when : posted;

        // A chat with one person: every unread message, so Play reads them all.
        // NotifContent puts those in bigText, one per line, only for one-person chats.
        Bundle ex = n.extras != null ? n.extras : new Bundle();
        Parcelable[] msgs = ex.getParcelableArray(Notification.EXTRA_MESSAGES, Parcelable.class);
        if (c.conversation && msgs != null && msgs.length > 1 && !TextUtils.isEmpty(c.bigText)) {
            int from = Math.max(0, msgs.length - MAX_MESSAGES);
            int count = 0;
            String[] texts = new String[msgs.length - from];
            boolean[] mine = new boolean[msgs.length - from];
            for (int i = from; i < msgs.length; i++) {
                if (!(msgs[i] instanceof Bundle)) continue;
                Bundle m = (Bundle) msgs[i];
                CharSequence t = m.getCharSequence("text");
                if (TextUtils.isEmpty(t)) {
                    if (!m.containsKey("uri")) continue;
                    t = "Photo";
                }
                mine[count] = m.getParcelable("sender_person", android.app.Person.class) == null
                        && m.getCharSequence("sender") == null;
                texts[count++] = t.toString();
            }
            if (count > 1) {
                w.text = texts[count - 1];
                w.earlier = new String[count - 1];
                w.earlierFromYou = new boolean[count - 1];
                System.arraycopy(texts, 0, w.earlier, 0, count - 1);
                System.arraycopy(mine, 0, w.earlierFromYou, 0, count - 1);
                return w;
            }
        }

        // Anything else: one message, with the long text when the app gave one.
        String text = c.conversation ? str(c.text) : str(c.bigText);
        if (text.isEmpty()) text = str(c.text);
        if (text.isEmpty()) text = title.isEmpty() ? "New notification" : title;
        w.text = text;
        w.earlier = new String[0];
        w.earlierFromYou = new boolean[0];
        return w;
    }

    /** Is the newest message of this notification one you sent (an app echoing your reply)? */
    static boolean newestIsYours(StatusBarNotification sbn) {
        Bundle ex = sbn.getNotification().extras;
        if (ex == null) return false;
        Parcelable[] msgs = ex.getParcelableArray(Notification.EXTRA_MESSAGES, Parcelable.class);
        if (msgs == null || msgs.length == 0 || !(msgs[msgs.length - 1] instanceof Bundle)) return false;
        Bundle last = (Bundle) msgs[msgs.length - 1];
        return last.getParcelable("sender_person", android.app.Person.class) == null
                && last.getCharSequence("sender") == null;
    }

    /**
     * Builds the car notification.
     * @param pop   true: on the pop-up channel, alerting; false: quietly into the list
     * @param note  an extra line from "You" at the end (used to say a reply couldn't be sent), or null
     */
    static Notification build(Context ctx, StatusBarNotification sbn, Ranking ranking, boolean pop, String note) {
        String key = sbn.getKey();
        Words w = words(ctx, sbn, ranking);
        Bitmap avatar = avatar(ctx, sbn);

        Person you = new Person.Builder().setName("You").setKey("you").build();
        Person.Builder sb = new Person.Builder().setName(w.sender).setKey(key);
        if (avatar != null) sb.setIcon(IconCompat.createWithBitmap(avatar));
        Person sender = sb.build();

        NotificationCompat.MessagingStyle style = new NotificationCompat.MessagingStyle(you);
        style.setGroupConversation(false);
        long t = w.when - w.earlier.length;
        for (int i = 0; i < w.earlier.length; i++) {
            style.addMessage(w.earlier[i], t++, w.earlierFromYou[i] ? null : sender);
        }
        style.addMessage(w.text, w.when, sender);
        if (note != null) style.addMessage(note, System.currentTimeMillis(), (Person) null);

        RemoteInput input = new RemoteInput.Builder(REPLY_KEY).setLabel("Reply").build();
        NotificationCompat.Action reply = new NotificationCompat.Action.Builder(
                R.drawable.ic_reply, "Reply", broadcast(ctx, ACTION_REPLY, key, true))
                .addRemoteInput(input)
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
                .setShowsUserInterface(false)
                .setAllowGeneratedReplies(false)
                .build();
        NotificationCompat.Action read = new NotificationCompat.Action.Builder(
                R.drawable.ic_notif, "Mark as read", broadcast(ctx, ACTION_READ, key, false))
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
                .setShowsUserInterface(false)
                .build();

        NotificationCompat.Builder b = new NotificationCompat.Builder(ctx, pop ? CHANNEL_NEW : CHANNEL_EARLIER)
                .setSmallIcon(R.drawable.ic_notif)
                .setStyle(style)
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setWhen(w.when)
                .setShowWhen(true)
                .setOnlyAlertOnce(!pop)
                .setGroup(GROUP)
                // Each copy alerts on its own (so it still pops up on the phone and in the car); the summary never does.
                .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
                .setPriority(pop ? NotificationCompat.PRIORITY_HIGH : NotificationCompat.PRIORITY_DEFAULT)
                .addAction(reply)
                .addInvisibleAction(read)
                .setDeleteIntent(broadcast(ctx, ACTION_DISMISS, key, false));
        if (avatar != null) b.setLargeIcon(avatar);
        // Tapping the copy on the phone opens the original, as tapping the original would.
        PendingIntent open = sbn.getNotification().contentIntent;
        if (open != null) b.setContentIntent(open);
        return b.build();
    }

    /**
     * The group's summary: what the phone shows for the bundle. It isn't a message (no
     * MessagingStyle, no Reply), so Android Auto doesn't show it in the car, and it never alerts.
     */
    static Notification summary(Context ctx) {
        return new NotificationCompat.Builder(ctx, CHANNEL_EARLIER)
                .setSmallIcon(R.drawable.ic_notif)
                .setContentTitle("Notifications in the car")
                .setContentText("Copies for Android Auto while you're connected")
                .setGroup(GROUP)
                .setGroupSummary(true)
                .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
                .setOnlyAlertOnce(true)
                .setLocalOnly(true)
                .setShowWhen(false)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .build();
    }

    private static PendingIntent broadcast(Context ctx, String action, String key, boolean mutable) {
        Intent i = new Intent(ctx, CarActionReceiver.class)
                .setAction(action)
                // The key in the data keeps each message's intents apart from every other's.
                .setData(new Uri.Builder().scheme("aapopups").opaquePart(key).build())
                .putExtra(EXTRA_KEY, key);
        // The Reply intent must be mutable so Android Auto can add the reply text. It is explicit
        // (it names this app's own receiver), so nothing else can redirect it.
        int flags = PendingIntent.FLAG_UPDATE_CURRENT
                | (mutable ? PendingIntent.FLAG_MUTABLE : PendingIntent.FLAG_IMMUTABLE);
        return PendingIntent.getBroadcast(ctx, 0, i, flags);
    }

    /** The sender's picture if the notification has one, otherwise the app's icon. */
    static Bitmap avatar(Context ctx, StatusBarNotification sbn) {
        Drawable d = null;
        try {
            Icon large = sbn.getNotification().getLargeIcon();
            if (large != null) d = large.loadDrawable(ctx);
        } catch (RuntimeException ignored) {
        }
        if (d == null) {
            try {
                d = ctx.getPackageManager().getApplicationIcon(sbn.getPackageName());
            } catch (Exception ignored) {
            }
        }
        return d == null ? null : toBitmap(d);
    }

    private static Bitmap toBitmap(Drawable d) {
        if (d instanceof BitmapDrawable) {
            Bitmap b = ((BitmapDrawable) d).getBitmap();
            if (b != null && b.getWidth() <= AVATAR_PX * 2 && b.getHeight() <= AVATAR_PX * 2) return b;
        }
        try {
            Bitmap b = Bitmap.createBitmap(AVATAR_PX, AVATAR_PX, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            d.setBounds(0, 0, AVATAR_PX, AVATAR_PX);
            d.draw(c);
            return b;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String str(CharSequence s) {
        return s == null ? "" : s.toString().trim();
    }
}
