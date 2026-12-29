# AA Notification Pop-Ups: changes

## Version 2.2

- New name and app ID: AA Notification Pop-Ups (`com.aanotificationpopups.app`). It installs as a new app. Uninstall version 2.1 or earlier first, so the two don't both send every notification to the car.
- The copies on the phone are now one bundle, the way X and Reddit bundle theirs. The status bar shows one icon for the app from the first copy on, instead of two or three until Android bundled them by itself. Each copy still pops up on its own.
- Signed with a new key

## Version 2.1

- A card already in the car is no longer quietly updated when an app changes its notification without alerting. Testing whether those updates make cards expand, shrink and scroll the app's screen in the car. The car keeps the earlier words until a new message arrives or the notification is cleared.

## Version 2.0

- Now sends notifications to Android Auto as messages, shown in Android Auto's own pop-ups and notification list (works with Android Auto's Unknown sources setting)
- Notifications already on the phone go quietly into the list when the car connects (newest 40); new ones pop up
- Every notification in a group is its own message
- Play reads the whole notification; a chat with one person carries all its unread messages
- Reply by voice goes through Android Auto's assistant and the app's own Reply button
- Clearing, replying to or playing a message in the car clears it from the phone
- Removed the map-screen version's car screen, Read aloud, Reply by voice screen and dial controls (Android Auto does these now)
- Removed the microphone permission; added the notification permission

## Version 1.0

- First version: the notification shade on the Android Auto screen, in the widget's style
- Groups, previews, count pills and the chat rule work as in Notification Shade Widget 2.6
- Tap to open a notification in full, with Read aloud, and Reply by voice for chats
- X clears a notification in the car and on the phone
- Up, Down, Open and More buttons for cars with a dial
