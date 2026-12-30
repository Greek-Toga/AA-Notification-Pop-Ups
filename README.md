# AA Notification Pop-Ups

Every notification on your phone, on your Android Auto screen.

Works on Android 14 and newer. Built for Android 17 and the current version of Android Auto.

[Download the latest version](https://github.com/Greek-Toga/AA-Notification-Pop-Ups/releases/latest) · [All releases](https://github.com/Greek-Toga/AA-Notification-Pop-Ups/releases) · [What's changed](CHANGELOG.md)

Android Auto shows calls, maps, music and messages from a short list of supported chat apps. Everything else stays on the phone. The doorbell camera, the bank alert, the package that just landed on the porch, the reply to your post: none of it reaches the dashboard. So the phone lights up in the cupholder, and you either ignore it or pick it up.

AA Notification Pop-Ups closes that gap. It turns each notification on your phone into a message that Android Auto already knows how to show. It pops up on the car's screen, Android Auto can read it aloud, and you can answer it by voice.

## Pictures

<p align="center"><img src="docs/images/hero.png" alt="Android Auto showing a notification pop-up from a doorbell app over the map, with a phone beside it" width="800"></p>

| | | |
|:-:|:-:|:-:|
| <img src="docs/images/car-popup.png" width="230" alt="Android Auto heads-up card for a team chat message over the map"> | <img src="docs/images/car-list.png" width="230" alt="Android Auto notification list with a separate card for each notification, each with Play aloud and Reply buttons"> | <img src="docs/images/car-voice.png" width="230" alt="Android Auto voice reply overlay with the spoken reply text"> |
| A new notification pops up<br>in the car | Every notification in<br>Android Auto's list | Replying by voice |

<p align="center"><img src="docs/images/phone-setup.png" width="413" alt="AA Notification Pop-Ups setup screen, connected, showing six notifications in the car">&nbsp;&nbsp;<img src="docs/images/phone-choose-apps.png" width="149" alt="Choose apps screen with a checkbox for each app">&nbsp;&nbsp;<img src="docs/images/phone-shade.png" width="207" alt="Phone notification shade with the app's copies bundled as one group"><br>On the phone: the setup screen, choosing which apps go to the car, and one bundle for the copies</p>

These pictures are drawings of the app made for this page. The apps, people and messages in them are made up. Android Auto draws the car screen in its own style, so details can differ by car and Android Auto version.

## What it does

- New notifications pop up over whatever is on the car screen, maps and music included, then settle into Android Auto's notification list.
- Play reads the whole notification aloud, not only the first line. A chat with one person reads every unread message.
- Reply by voice. Your reply goes out through the original app's own Reply button, the same way it would from the phone's notification shade. If an app doesn't take replies, the car tells you so instead of quietly dropping what you said.
- Clear a message in the car and it's cleared on the phone. Replying to it or playing it does the same.
- Notifications already on the phone when you connect go quietly into the list. You don't get a flood of pop-ups as you back out of the driveway.
- Choose apps lets you leave out anything you don't want in the car. Media players, bubbles and anything Do Not Disturb is holding back stay out on their own.
- On the phone, the copies sit in one bundle with a single status bar icon, and they're gone the moment you disconnect.

## Why it exists

It started with one car and one phone: a 2021 Nissan Rogue Sport and a Pixel 10 Pro. Calls and texts worked fine in Android Auto. Most of what actually buzzed the phone during a drive never made it to the screen.

The first version drew its own notification screen on the car display. It looked great — and Android Auto refused to list it, because Google only lets that kind of app onto the car screen when it comes from the Play Store. So the app changed approach. Android Auto already has a well-tested way to show messages from phone apps, with layouts made for driving, voice playback and voice replies. Instead of building a new screen, AA Notification Pop-Ups hands Android Auto everything else in that same message format.

That choice is why it works with a sideloaded APK and why the car screen looks native. Android Auto draws every card itself.

## Who it's for

- Commuters who want the phone face down and still want to know what's coming in.
- Delivery and rideshare drivers juggling work apps that alert constantly and have no Android Auto support.
- Small business owners waiting on booking requests, payment alerts or messages from the shop while they're on the road.
- Parents who depend on school, family location and carpool apps.
- Anyone with a smart doorbell, security camera or smart home system that sends alerts.
- Anyone whose main chat app has no Android Auto support yet.

## Requirements

- Android 14 or newer. Built for Android 17 and the current version of Android Auto.
- A car or head unit with Android Auto, wired or wireless.
- AA Notification Pop-Ups isn't on the Play Store. You install it from the APK and turn on one Android Auto developer setting, explained below.

## Install

Before you start, disconnect from the car.

1. On your phone, download the APK from the [latest release](https://github.com/Greek-Toga/AA-Notification-Pop-Ups/releases/latest), open it and tap Install. Android may first ask you to allow installs from your browser or Files app; allow it. If Play Protect warns about an unknown app, choose to install anyway.
2. Open AA Notification Pop-Ups. If the notification access switch is greyed out, tap "Open App info", tap the ⋮ menu in the top right, choose "Allow restricted settings" and confirm.
3. Tap "Open notification access" and turn it on.
4. Tap "Allow notifications" and allow them.
5. Turn on Android Auto's developer settings: open Settings, search for Android Auto and open it, scroll to the bottom and tap Version about 10 times until it offers developer settings, then tap OK.
6. In Android Auto, tap ⋮ (top right), open Developer settings and turn on "Unknown sources".
7. Back in Android Auto settings, make sure "Show message notifications" is on.
8. Optional: open Choose apps in AA Notification Pop-Ups and uncheck anything you don't want in the car. Every app starts checked.

There's no AA Notification Pop-Ups icon on the car screen. The app works in the background, and your notifications show up in Android Auto's own pop-ups and notification list.

### Updating

Install the newer APK over the old one. Your settings stay.

## Good to know

- Android Auto draws the cards in its own style: its fonts, its colors, one line per message while you drive.
- While you're connected, the copies also show on your phone, bundled as one group. They can't be hidden there, because Android Auto only shows what's in the phone's notification list.
- The car gets the newest 40 notifications at most.
- Android Auto updates sometimes switch Unknown sources off. If messages stop showing, check that first.
- If an app quietly changes a notification without alerting, the car keeps the earlier words. That stops the car's list from redrawing every few seconds.

### Driving safety

Android Auto stays in charge of the car screen. It decides how much text a card shows while the car is moving. Cards expand when you stop and shrink when you pull away, and no app can change that. It also decides how long a pop-up stays up and what you can touch. Use Play and voice replies rather than reading long messages on the move.

## Privacy

The app has no internet permission. It reads your notifications only to repost them on the same phone for Android Auto, and nothing leaves the phone except what Android Auto shows on the car's screen. It can see your list of installed apps, which it needs for Choose apps.

Only install the APK from a source you trust.

## Building from source

`build.sh` builds the APK with Android build-tools 37 (`aapt2`, `d8`, `zipalign`, `apksigner`) and `javac`, without Gradle. It expects:

- build-tools in `/opt/asdk/bt/` and the Android 17 platform jar at `/opt/asdk/android-37.jar`, both from dl.google.com/android/repository
- a signing keystore, passed through `SIGN_KS`, `SIGN_PASS` and `SIGN_ALIAS`. The release key isn't in this repository, so a build of your own installs as a separate copy and can't update the released APK.

On the first build, `tools/resolve.py` downloads AndroidX Core (`androidx.core:core:1.13.1`) and its dependencies into `libs/`. `test/run.sh` runs the Robolectric tests of the forwarding logic after a build.

## How it works

- `NotifListener` hears every notification change and watches the car connection through `CarLink`, which reads Android Auto's connection provider.
- `Forwarder` decides what goes to the car and posts one message every quarter second. Android drops an app's notifications above about five a second and caps it at 50 at once.
- `CarMessage` builds each message: a MessagingStyle notification with a Reply action and an invisible Mark-as-read action, which is what Android Auto requires before it shows a message. All copies share one group with a quiet summary, so the phone shows a single status bar icon.
- `CarActionReceiver` takes Reply, Mark as read and dismiss back from Android Auto and passes them to the original notification.

## My other apps

- [Notification Shade Widget](https://github.com/Greek-Toga/Notification-Shade-Widget): your notification shade on your phone's home screen.
- [AA Notification Shade](https://github.com/Greek-Toga/AA-Notification-Shade): your notification shade as large, full cards on the Android Auto screen.

## Credits

- AndroidX Core by Google (Apache-2.0).

AA Notification Pop-Ups is an independent project and isn't affiliated with or endorsed by Google. Android and Android Auto are trademarks of Google LLC.
