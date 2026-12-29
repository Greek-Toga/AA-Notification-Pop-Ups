package com.aanotificationpopups.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Person;
import android.app.RemoteInput;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Looper;
import android.os.Process;
import android.service.notification.NotificationListenerService.RankingMap;
import android.service.notification.StatusBarNotification;

import androidx.core.app.NotificationCompat;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowNotificationManager;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Tests which notifications the app sends to Android Auto, with what words, buttons and
 * channel, and what replying, playing and clearing in the car do. How Android Auto then draws
 * them can only be checked in the car.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 36)
public class ForwarderTest {

    /** A phone whose notifications the test controls. */
    static final class FakePhone implements Forwarder.Phone {
        final Map<String, StatusBarNotification> active = new LinkedHashMap<>();
        final List<String> cleared = new ArrayList<>();
        boolean clearable = true;

        void add(StatusBarNotification s) { active.remove(s.getKey()); active.put(s.getKey(), s); }
        @Override public StatusBarNotification[] active() { return active.values().toArray(new StatusBarNotification[0]); }
        @Override public RankingMap ranking() { return null; }
        @Override public StatusBarNotification find(String key) { return active.get(key); }
        @Override public void clear(String key) {
            cleared.add(key);
            if (clearable) active.remove(key);
        }
    }

    Application ctx;
    FakePhone phone;
    Forwarder fwd;
    ShadowNotificationManager nm;
    long clock = 1_000_000L;

    @Before
    public void setUp() {
        ctx = RuntimeEnvironment.getApplication();
        phone = new FakePhone();
        fwd = new Forwarder(ctx, phone);
        Forwarder.setForTest(fwd);
        nm = shadowOf(ctx.getSystemService(NotificationManager.class));
    }

    // ---- helpers ----

    StatusBarNotification sbn(String pkg, int id, Notification n) {
        clock += 1000;
        n.when = clock;
        return new StatusBarNotification(pkg, pkg, id, null, Process.myUid(), 0, 0, n,
                Process.myUserHandle(), clock);
    }

    Notification.Builder plain(String app, String title, String text) {
        Notification.Builder b = new Notification.Builder(ctx, "x")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle(title)
                .setContentText(text);
        Bundle ex = new Bundle();
        ex.putString("android.substName", app);   // the app name the shade shows
        b.addExtras(ex);
        return b;
    }

    PendingIntent pi(String action) {
        return PendingIntent.getBroadcast(ctx, 0, new Intent(action).setPackage(ctx.getPackageName()),
                PendingIntent.FLAG_MUTABLE);
    }

    Notification chat(String who, String... texts) {
        Person anna = new Person.Builder().setName(who).build();
        Notification.MessagingStyle st = new Notification.MessagingStyle(new Person.Builder().setName("Me").build());
        long t = clock;
        for (String s : texts) st.addMessage(s, t++, anna);
        RemoteInput ri = new RemoteInput.Builder("text").setLabel("Reply").build();
        Notification.Action reply = new Notification.Action.Builder(null, "Reply", pi("test.REPLY"))
                .addRemoteInput(ri).build();
        Notification.Action read = new Notification.Action.Builder(null, "Mark as read", pi("test.READ"))
                .setSemanticAction(Notification.Action.SEMANTIC_ACTION_MARK_AS_READ).build();
        Bundle ex = new Bundle();
        ex.putString("android.substName", "Messages");
        return new Notification.Builder(ctx, "x")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setStyle(st).addAction(reply).addAction(read).addExtras(ex).build();
    }

    void settle() { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(30)); }

    /** The copies now on the phone (and so in the car), not counting the bundle's summary. */
    int cards() {
        int n = 0;
        for (StatusBarNotification s : ctx.getSystemService(NotificationManager.class).getActiveNotifications()) {
            if (!CarMessage.SUMMARY_TAG.equals(s.getTag())) n++;
        }
        return n;
    }

    Notification summary() {
        return nm.getNotification(CarMessage.SUMMARY_TAG, CarMessage.ID);
    }

    Notification inCar(StatusBarNotification original) {
        return nm.getNotification(original.getKey(), CarMessage.ID);
    }

    static String sender(Notification n) {
        NotificationCompat.MessagingStyle st = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n);
        List<NotificationCompat.MessagingStyle.Message> m = st.getMessages();
        return String.valueOf(m.get(m.size() - 1).getPerson().getName());
    }

    static String newest(Notification n) {
        NotificationCompat.MessagingStyle st = NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n);
        List<NotificationCompat.MessagingStyle.Message> m = st.getMessages();
        return String.valueOf(m.get(m.size() - 1).getText());
    }

    // ---- tests ----

    @Test
    public void nothingIsSentUntilTheCarConnects() {
        phone.add(sbn("com.reddit.frontpage", 1, plain("Reddit", "r/AndroidAuto", "New reply").build()));
        fwd.onShadeChanged();
        settle();
        assertEquals(0, cards());
    }

    @Test
    public void notificationsAlreadyOnThePhoneGoQuietlyAndNewOnesPopUp() {
        StatusBarNotification a = sbn("com.reddit.frontpage", 1, plain("Reddit", "r/AndroidAuto", "New reply").build());
        StatusBarNotification b = sbn("com.google.android.gm", 2, plain("Gmail", "Bank", "Your statement is ready").build());
        phone.add(a);
        phone.add(b);
        fwd.setConnected(true);
        settle();
        assertEquals(2, cards());
        assertEquals(CarMessage.CHANNEL_EARLIER, inCar(a).getChannelId());
        assertEquals(CarMessage.CHANNEL_EARLIER, inCar(b).getChannelId());
        assertTrue((inCar(a).flags & Notification.FLAG_ONLY_ALERT_ONCE) != 0);

        StatusBarNotification c = sbn("com.whatsapp", 3, plain("WhatsApp", "Nick", "Running late").build());
        phone.add(c);
        fwd.onShadeChanged();
        settle();
        assertEquals(3, cards());
        assertEquals(CarMessage.CHANNEL_NEW, inCar(c).getChannelId());
        assertEquals((inCar(c).flags & Notification.FLAG_ONLY_ALERT_ONCE), 0);
    }

    @Test
    public void popUpChannelAlertsAndEarlierChannelIsSilent() {
        Forwarder.createChannels(ctx);
        NotificationManager m = ctx.getSystemService(NotificationManager.class);
        assertEquals(NotificationManager.IMPORTANCE_HIGH, m.getNotificationChannel(CarMessage.CHANNEL_NEW).getImportance());
        assertNull(m.getNotificationChannel(CarMessage.CHANNEL_EARLIER).getSound());
    }

    @Test
    public void eachNotificationInAGroupIsItsOwnMessageAndTheSummaryIsLeftOut() {
        List<StatusBarNotification> kids = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            StatusBarNotification s = sbn("com.reddit.frontpage", 10 + i,
                    plain("Reddit", "r/sub" + i, "Post " + i).setGroup("reddit").build());
            kids.add(s);
            phone.add(s);
        }
        StatusBarNotification summary = sbn("com.reddit.frontpage", 99,
                plain("Reddit", "3 new", "").setGroup("reddit").setGroupSummary(true).build());
        phone.add(summary);
        fwd.setConnected(true);
        settle();
        assertEquals(3, cards());
        for (StatusBarNotification k : kids) assertNotNull(inCar(k));
        assertNull(inCar(summary));
        assertEquals("Reddit · r/sub2", sender(inCar(kids.get(2))));
        assertEquals("Post 2", newest(inCar(kids.get(2))));
    }

    @Test
    public void messageHasWhatAndroidAutoNeeds() {
        StatusBarNotification a = sbn("com.reddit.frontpage", 1,
                plain("Reddit", "r/AndroidAuto", "New reply").setStyle(new Notification.BigTextStyle()
                        .bigText("New reply: Unknown sources got switched off after the update")).build());
        phone.add(a);
        fwd.setConnected(true);
        settle();
        Notification n = inCar(a);
        assertNotNull(n);
        assertEquals(Notification.CATEGORY_MESSAGE, n.category);
        assertEquals("Reddit · r/AndroidAuto", sender(n));
        // Play reads the long text, not the cut-off one.
        assertEquals("New reply: Unknown sources got switched off after the update", newest(n));

        NotificationCompat.Action reply = null;
        for (int i = 0; i < NotificationCompat.getActionCount(n); i++) {
            NotificationCompat.Action x = NotificationCompat.getAction(n, i);
            if (x.getSemanticAction() == NotificationCompat.Action.SEMANTIC_ACTION_REPLY) reply = x;
        }
        assertNotNull("reply action", reply);
        assertFalse(reply.getShowsUserInterface());
        assertEquals(1, reply.getRemoteInputs().length);

        List<NotificationCompat.Action> invisible = NotificationCompat.getInvisibleActions(n);
        assertEquals(1, invisible.size());
        assertEquals(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ, invisible.get(0).getSemanticAction());
        assertFalse(invisible.get(0).getShowsUserInterface());
        assertNotNull(n.deleteIntent);
    }

    @Test
    public void aChatWithOnePersonCarriesEveryUnreadMessage() {
        StatusBarNotification a = sbn("com.google.android.apps.messaging", 1, chat("Anna", "Hi", "Are you close?", "Call me"));
        phone.add(a);
        fwd.setConnected(true);
        settle();
        NotificationCompat.MessagingStyle st =
                NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(inCar(a));
        assertEquals(3, st.getMessages().size());
        assertEquals("Hi", st.getMessages().get(0).getText().toString());
        assertEquals("Call me", st.getMessages().get(2).getText().toString());
        assertEquals("Messages · Anna", sender(inCar(a)));
    }

    @Test
    public void aChatThatGetsANewMessagePopsUpAgain() {
        StatusBarNotification a = sbn("com.google.android.apps.messaging", 1, chat("Anna", "Hi"));
        phone.add(a);
        fwd.setConnected(true);
        settle();
        assertEquals(CarMessage.CHANNEL_EARLIER, inCar(a).getChannelId());
        StatusBarNotification a2 = sbn("com.google.android.apps.messaging", 1, chat("Anna", "Hi", "Where are you?"));
        phone.add(a2);
        fwd.onShadeChanged();
        settle();
        assertEquals(CarMessage.CHANNEL_NEW, inCar(a2).getChannelId());
        assertEquals("Where are you?", newest(inCar(a2)));
    }

    @Test
    public void ongoingNotificationsDontPopOnEveryUpdate() {
        StatusBarNotification a = sbn("com.example.dl", 1, plain("Files", "Downloading", "10%").setOngoing(true).build());
        phone.add(a);
        fwd.setConnected(true);
        settle();
        Notification first = inCar(a);
        StatusBarNotification a2 = sbn("com.example.dl", 1, plain("Files", "Downloading", "60%").setOngoing(true).build());
        phone.add(a2);
        fwd.onShadeChanged();
        settle();
        assertEquals("10%", newest(inCar(a2)));   // not re-sent for a percentage
        assertEquals(first.getChannelId(), inCar(a2).getChannelId());
    }

    @Test
    public void aQuietUpdateDoesNotChangeTheCardInTheCar() {
        StatusBarNotification a = sbn("com.twitter.android", 1, plain("X", "Someone", "Posted").build());
        phone.add(a);
        fwd.setConnected(true);
        settle();
        Notification first = inCar(a);
        StatusBarNotification a2 = sbn("com.twitter.android", 1,
                plain("X", "Someone", "Posted: the full text of the post").setOnlyAlertOnce(true).build());
        phone.add(a2);
        fwd.onShadeChanged();
        settle();
        assertEquals("Posted", newest(inCar(a2)));
        assertEquals(first.when, inCar(a2).when);   // the same copy, not re-sent
    }

    @Test
    public void anUpdateThatAlertsIsSentAsNew() {
        StatusBarNotification a = sbn("com.twitter.android", 1, plain("X", "Someone", "First post").build());
        phone.add(a);
        fwd.setConnected(true);
        settle();
        StatusBarNotification a2 = sbn("com.twitter.android", 1, plain("X", "Someone", "Second post").build());
        phone.add(a2);
        fwd.onShadeChanged();
        settle();
        assertEquals("Second post", newest(inCar(a2)));
        assertEquals(CarMessage.CHANNEL_NEW, inCar(a2).getChannelId());
    }

    @Test
    public void onlyTheNewest40AreKept() {
        List<StatusBarNotification> all = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            StatusBarNotification s = sbn("com.app" + i, i, plain("App " + i, "Title " + i, "Text " + i).build());
            all.add(s);
            phone.add(s);
        }
        fwd.setConnected(true);
        settle();
        assertEquals(Forwarder.MAX_FORWARDED, cards());
        assertNull(inCar(all.get(19)));
        assertNotNull(inCar(all.get(20)));
        assertNotNull(inCar(all.get(59)));
    }

    @Test
    public void messagesArePostedAQuarterSecondApart() {
        for (int i = 0; i < 12; i++) phone.add(sbn("com.app" + i, i, plain("App", "T" + i, "x").build()));
        fwd.setConnected(true);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1000));
        int afterOneSecond = nm.size();   // every post, the summary included
        assertTrue("posted " + afterOneSecond + " in the first second", afterOneSecond >= 4 && afterOneSecond <= 5);
        settle();
        assertEquals(12, cards());
        assertEquals(13, nm.size());   // and the bundle's summary
    }

    @Test
    public void mediaPlayersOwnAppAndAndroidAutoAreLeftOut() {
        StatusBarNotification own = sbn(ctx.getPackageName(), 1, plain("AA Notification Pop-Ups", "x", "y").build());
        StatusBarNotification aa = sbn(Forwarder.ANDROID_AUTO, 2, plain("Android Auto", "Connected", "y").build());
        Notification media = plain("Spotify", "Song", "Artist")
                .setStyle(new Notification.MediaStyle().setMediaSession(
                        new android.media.session.MediaSession(ctx, "t").getSessionToken())).build();
        StatusBarNotification player = sbn("com.spotify.music", 3, media);
        StatusBarNotification ok = sbn("com.whatsapp", 4, plain("WhatsApp", "Nick", "Hey").build());
        phone.add(own); phone.add(aa); phone.add(player); phone.add(ok);
        fwd.setConnected(true);
        settle();
        assertEquals(1, cards());
        assertNotNull(inCar(ok));
    }

    @Test
    public void appsUncheckedInChooseAppsAreLeftOut() {
        Prefs.setHidden(ctx, "com.reddit.frontpage", true);
        phone.add(sbn("com.reddit.frontpage", 1, plain("Reddit", "r/x", "y").build()));
        StatusBarNotification ok = sbn("com.whatsapp", 2, plain("WhatsApp", "Nick", "Hey").build());
        phone.add(ok);
        fwd.setConnected(true);
        settle();
        assertEquals(1, cards());
        assertNotNull(inCar(ok));
        Prefs.setHidden(ctx, "com.reddit.frontpage", false);
    }

    @Test
    public void clearedOnThePhoneLeavesTheCar() {
        StatusBarNotification a = sbn("com.whatsapp", 1, plain("WhatsApp", "Nick", "Hey").build());
        phone.add(a);
        fwd.setConnected(true);
        settle();
        phone.active.remove(a.getKey());
        fwd.onShadeChanged();
        settle();
        assertEquals(0, cards());
    }

    @Test
    public void clearedInTheCarClearsThePhoneAndStaysGone() {
        StatusBarNotification a = sbn("com.whatsapp", 1, plain("WhatsApp", "Nick", "Hey").build());
        phone.add(a);
        phone.clearable = false;   // even one the phone won't let go of
        fwd.setConnected(true);
        settle();
        ctx.getSystemService(NotificationManager.class).cancel(a.getKey(), CarMessage.ID);   // Android Auto removed it
        fwd.onDismissed(a.getKey());
        assertEquals(1, phone.cleared.size());
        fwd.onShadeChanged();
        settle();
        assertNull(inCar(a));
    }

    @Test
    public void replyGoesThroughTheAppsOwnReplyButtonThenClears() {
        StatusBarNotification a = sbn("com.google.android.apps.messaging", 1, chat("Anna", "Are you close?"));
        phone.add(a);
        fwd.setConnected(true);
        settle();
        fwd.onReply(a.getKey(), "Five minutes");
        assertNull(inCar(a));
        List<Intent> sent = shadowOf(ctx).getBroadcastIntents();
        Intent replyIntent = null;
        for (Intent i : sent) if ("test.REPLY".equals(i.getAction())) replyIntent = i;
        assertNotNull("reply was sent to the app", replyIntent);
        Bundle results = RemoteInput.getResultsFromIntent(replyIntent);
        assertEquals("Five minutes", results.getCharSequence("text").toString());
        assertTrue(phone.cleared.isEmpty());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1500));
        assertEquals(List.of(a.getKey()), phone.cleared);
    }

    @Test
    public void anAppEchoingYourReplyIsClearedNotSentBack() {
        StatusBarNotification a = sbn("com.google.android.apps.messaging", 1, chat("Anna", "Are you close?"));
        phone.add(a);
        phone.clearable = false;
        fwd.setConnected(true);
        settle();
        fwd.onReply(a.getKey(), "Five minutes");
        // The app re-posts with your reply as the newest message.
        Person anna = new Person.Builder().setName("Anna").build();
        Notification.MessagingStyle st = new Notification.MessagingStyle(new Person.Builder().setName("Me").build())
                .addMessage("Are you close?", clock, anna)
                .addMessage("Five minutes", clock + 1, (Person) null);
        StatusBarNotification echo = sbn("com.google.android.apps.messaging", 1,
                new Notification.Builder(ctx, "x").setSmallIcon(android.R.drawable.ic_dialog_info).setStyle(st).build());
        phone.add(echo);
        fwd.onShadeChanged();
        settle();
        assertNull(inCar(echo));
    }

    @Test
    public void replyToAnAppWithoutReplySaysItWasNotSent() {
        StatusBarNotification a = sbn("com.reddit.frontpage", 1, plain("Reddit", "r/AndroidAuto", "New reply").build());
        phone.add(a);
        fwd.setConnected(true);
        settle();
        fwd.onReply(a.getKey(), "hello");
        settle();
        assertTrue(phone.cleared.isEmpty());
        assertEquals("Not sent: Reddit doesn't take replies from notifications.", newest(inCar(a)));
    }

    @Test
    public void playedInTheCarTellsTheAppAndClears() {
        StatusBarNotification a = sbn("com.google.android.apps.messaging", 1, chat("Anna", "Hi"));
        phone.add(a);
        fwd.setConnected(true);
        settle();
        fwd.onMarkRead(a.getKey());
        boolean told = false;
        for (Intent i : shadowOf(ctx).getBroadcastIntents()) if ("test.READ".equals(i.getAction())) told = true;
        assertTrue("app's own mark-as-read was pressed", told);
        assertEquals(List.of(a.getKey()), phone.cleared);
        assertNull(inCar(a));
    }

    @Test
    public void disconnectingRemovesEverythingFromThePhone() {
        phone.add(sbn("com.whatsapp", 1, plain("WhatsApp", "Nick", "Hey").build()));
        phone.add(sbn("com.reddit.frontpage", 2, plain("Reddit", "r/x", "y").build()));
        fwd.setConnected(true);
        settle();
        assertEquals(2, cards());
        fwd.setConnected(false);
        assertEquals(0, cards());
        phone.add(sbn("com.whatsapp", 3, plain("WhatsApp", "Nick", "Again").build()));
        fwd.onShadeChanged();
        settle();
        assertEquals(0, cards());
    }

    @Test
    public void receiverPassesTheSpokenReplyThrough() {
        StatusBarNotification a = sbn("com.google.android.apps.messaging", 1, chat("Anna", "Are you close?"));
        phone.add(a);
        fwd.setConnected(true);
        settle();
        Intent in = new Intent(CarMessage.ACTION_REPLY).putExtra(CarMessage.EXTRA_KEY, a.getKey());
        Bundle r = new Bundle();
        r.putCharSequence(CarMessage.REPLY_KEY, "Two minutes");
        androidx.core.app.RemoteInput.addResultsToIntent(new androidx.core.app.RemoteInput[]{
                new androidx.core.app.RemoteInput.Builder(CarMessage.REPLY_KEY).build()}, in, r);
        new CarActionReceiver().onReceive(ctx, in);
        boolean sent = false;
        for (Intent i : shadowOf(ctx).getBroadcastIntents()) {
            if ("test.REPLY".equals(i.getAction())
                    && "Two minutes".equals(String.valueOf(RemoteInput.getResultsFromIntent(i).getCharSequence("text")))) {
                sent = true;
            }
        }
        assertTrue(sent);
    }

    // ---- one bundle on the phone ----

    @Test
    public void everyCopyIsInOneGroupAndAlertsOnItsOwn() {
        StatusBarNotification a = sbn("com.whatsapp", 1, plain("WhatsApp", "Nick", "Hey").build());
        phone.add(a);
        fwd.setConnected(true);
        settle();
        StatusBarNotification b = sbn("com.twitter.android", 2, plain("X", "Ann", "Liked your post").build());
        phone.add(b);
        fwd.onShadeChanged();
        settle();
        for (StatusBarNotification s : new StatusBarNotification[] {a, b}) {
            Notification n = inCar(s);
            assertEquals(CarMessage.GROUP, n.getGroup());
            assertFalse((n.flags & Notification.FLAG_GROUP_SUMMARY) != 0);
            assertEquals(Notification.GROUP_ALERT_CHILDREN, n.getGroupAlertBehavior());
        }
        assertEquals(CarMessage.CHANNEL_NEW, inCar(b).getChannelId());   // the new one still pops up
    }

    @Test
    public void theBundleHasOneQuietSummaryThatIsNotAMessage() {
        for (int i = 0; i < 5; i++) phone.add(sbn("com.app" + i, i, plain("App " + i, "T" + i, "x").build()));
        fwd.setConnected(true);
        settle();
        assertEquals(5, cards());
        assertEquals(6, nm.size());
        Notification s = summary();
        assertNotNull(s);
        assertEquals(CarMessage.GROUP, s.getGroup());
        assertTrue((s.flags & Notification.FLAG_GROUP_SUMMARY) != 0);
        assertTrue((s.flags & Notification.FLAG_LOCAL_ONLY) != 0);
        assertEquals(Notification.GROUP_ALERT_CHILDREN, s.getGroupAlertBehavior());
        assertEquals(CarMessage.CHANNEL_EARLIER, s.getChannelId());
        assertNull(NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(s));
        assertTrue(s.actions == null || s.actions.length == 0);
    }

    @Test
    public void theSummaryGoesUpInTheSlotRightAfterTheFirstCopy() {
        for (int i = 0; i < 3; i++) phone.add(sbn("com.app" + i, i, plain("App", "T" + i, "x").build()));
        fwd.setConnected(true);
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100));
        assertEquals(1, cards());
        assertNull(summary());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(250));
        assertEquals(1, cards());
        assertNotNull(summary());
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(250));
        assertEquals(2, cards());
    }

    @Test
    public void theSummaryLeavesWithTheLastCopy() {
        StatusBarNotification a = sbn("com.whatsapp", 1, plain("WhatsApp", "Nick", "Hey").build());
        StatusBarNotification b = sbn("com.reddit.frontpage", 2, plain("Reddit", "r/x", "y").build());
        phone.add(a);
        phone.add(b);
        fwd.setConnected(true);
        settle();
        phone.active.remove(a.getKey());
        fwd.onShadeChanged();
        settle();
        assertNotNull(summary());   // one copy left
        fwd.onDismissed(b.getKey());   // cleared in the car
        settle();
        assertEquals(0, nm.size());
    }

    @Test
    public void replacingTheOnlyNotificationKeepsTheSummaryUp() {
        StatusBarNotification a = sbn("com.whatsapp", 1, plain("WhatsApp", "Nick", "Hey").build());
        phone.add(a);
        fwd.setConnected(true);
        settle();
        phone.active.remove(a.getKey());
        StatusBarNotification b = sbn("com.whatsapp", 2, plain("WhatsApp", "Nick", "Second").build());
        phone.add(b);
        fwd.onShadeChanged();
        assertNotNull(summary());   // not taken down in between
        settle();
        assertNotNull(summary());
        assertEquals(1, cards());
        assertNotNull(inCar(b));
    }

    @Test
    public void theSummaryComesBackAfterTheBundleWasSwipedAway() {
        StatusBarNotification a = sbn("com.whatsapp", 1, plain("WhatsApp", "Nick", "Hey").build());
        phone.add(a);
        fwd.setConnected(true);
        settle();
        // Swiping the bundle on the phone removes the summary and every copy; Android then sends each copy's dismiss.
        NotificationManager real = ctx.getSystemService(NotificationManager.class);
        real.cancel(CarMessage.SUMMARY_TAG, CarMessage.ID);
        real.cancel(a.getKey(), CarMessage.ID);
        fwd.onDismissed(a.getKey());
        phone.active.remove(a.getKey());
        fwd.onShadeChanged();
        settle();
        StatusBarNotification b = sbn("com.twitter.android", 2, plain("X", "Ann", "New post").build());
        phone.add(b);
        fwd.onShadeChanged();
        settle();
        assertNotNull(inCar(b));
        assertNotNull(summary());
    }

    @Test
    public void disconnectingRemovesTheSummaryToo() {
        phone.add(sbn("com.whatsapp", 1, plain("WhatsApp", "Nick", "Hey").build()));
        fwd.setConnected(true);
        settle();
        assertNotNull(summary());
        fwd.setConnected(false);
        settle();
        assertEquals(0, nm.size());
    }
}
