<p align="center"><img src="docs/icon.svg" width="96" alt=""></p>

<h1 align="center">Nixie</h1>

<p align="center">Your Android phone's live notifications in the GNOME top bar.<br>
A delivery on its way, a ride, navigation, a timer, a download: one glance, no phone in hand.</p>

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: light)" srcset="docs/screenshots/menu-light.png">
    <img src="docs/screenshots/menu-dark.png" width="345" alt="The top bar shows one strip with three live activities: 350 m of navigation, a delivery at 50% and a timer at 04:48. The menu below it shows a card for each.">
  </picture>
</p>

KDE Connect and GSConnect mirror your phone's notifications, but they skip ongoing ones on purpose. Those are
exactly the ones that show something happening right now. Nixie sends only those, and keeps them up to date in
the top bar, like Live Activities on a Mac.

Nixie is part of **Graticule**, a family of apps with one design system (its numerals, colours and pet come from
there).

## What you get

### In the top bar

One strip holds everything live. Numbers show as dot-matrix numerals; each app shows its own small icon in the
bar's colour. Pick how much it shows:

| Mode | Looks like |
|---|---|
| **Each activity**: up to three, then "+N" | <img src="docs/screenshots/bar-each.png" width="470" alt="Navigation 350 m, delivery 50%, timer 04:50"> |
| **The newest**, with the rest in the menu | <img src="docs/screenshots/bar-newest.png" width="470" alt="Navigation 350 m, then +2"> |
| **A count** of what's live | <img src="docs/screenshots/bar-count.png" width="470" alt="A phone icon and 3"> |

It follows the Shell's light style too:

<img src="docs/screenshots/bar-light.png" width="470" alt="The same strip on a light top bar">

Prefer each app's own icon, in colour? Pick **Original** under Preferences › App Icons:

<img src="docs/screenshots/bar-original.png" width="470" alt="The same strip with each app's colour icon">

Timers tick on the desktop, worked out from the end time the phone sends, so a running timer costs no traffic.
Nothing opens or blinks by itself: an update only changes the value.

### In the menu

A card per activity, newest first: the app, the value in large numerals, the title, up to two lines of text and the
progress. A card updates in place, so an open menu never reshuffles.

### On the phone

<p>
  <img src="docs/screenshots/phone-home-dark.png" width="240" alt="Nixie on the phone: the computer, connected on Wi-Fi, and a timer live">
  <img src="docs/screenshots/phone-home-light.png" width="240" alt="The same screen in the light theme">
  <img src="docs/screenshots/phone-settings-dark.png" width="240" alt="Settings: theme and language">
</p>

The app shows the paired computer, what it's sending, and a notice only when something needs you (the computer
can't be reached, or Android may pause the app). Settings pick the theme and the language: English or Português.

### Preferences

<img src="docs/screenshots/prefs.png" width="556" alt="Preferences: what the top bar shows and with which icons, two connected phones, and pairing">

Choose the top bar's mode and its icons, see which phones are connected, and pair a new one with a QR code.

## What counts as live

Anything that shows something happening right now: timers and stopwatches, navigation, deliveries and rides,
workouts, recordings, calls, and downloads or uploads with progress. Media players and "X is running" services
stay out.

Confirmed so far on a Galaxy S25 Ultra (Android 17, One UI 9): Clock, Voice Recorder, Samsung Health, iFood and
Mercado Livre. Maps, Uber and 99 haven't been seen yet.

Android 16 Live Updates show up as they are. For apps that draw their own notification (iFood, Mercado Livre,
Samsung's Clock), the phone reads that layout to get the status, the timer or the arrival time.

## Privacy

- Only live notifications leave the phone. Messages, emails and everything else stay on it.
- Phone and computer talk directly over your network: no account, no server, no cloud.
- The connection is TLS with the computer's certificate pinned during pairing, and the phone proves itself with a
  token. Nobody else on the network can read or fake the traffic.
- Any web page can open a `nixie://` link, so the app always asks before it pairs.

## Install

You need GNOME Shell 51, an Android phone on Android 12 or later (the language setting needs 13), both on the same
network, and a JDK 21 to build the app.

1. **Extension.** Run `./install.sh`, then log out and back in.
2. **Firewall.** Let phones reach port 51776, for example with ufw:
   `sudo ufw allow from 192.168.0.0/16 to any port 51776 proto tcp`
3. **App.** With the phone connected over USB debugging:
   ```sh
   cd android && ./gradlew installDebug
   ```
   An APK installed from a file needs App info › ⋮ › Allow restricted settings before Android lets it read
   notifications.
4. **Setup.** Open Nixie on the phone. It walks you through notification access and running in the background.
5. **Pair.** On the computer, open Extensions › Nixie › Settings and scan the QR code with the phone's camera.

Start a timer on the phone: it shows up in the top bar.

### If something's off

- **"Can't reach" on the phone**: check that both are on the same Wi-Fi and that the firewall allows port 51776.
- **A delivery vanished**: One UI's "Clear all" removes ongoing notifications too, and some apps only post again at
  their next status change. Nixie can only show what the phone has.
- **Items stay after the phone leaves**: the computer drops a phone when it stops answering (about 50 s). A phone
  that's only asleep keeps its items.

## How it works

```
phone: LiveListener ──TLS, one JSON line per change──▶ desktop: extension (Server) ──▶ top bar
```

- **Android app** (`android/`): a notification listener picks the live notifications and sends a snapshot of all of
  them on every change (at most every half second), nothing in between.
- **GNOME extension** (`extension/nixie@breno5g/`): a TLS server on port 51776 that accepts only paired phones, and
  forgets a phone when its connection closes or stops answering TCP keepalive.
- **Pairing**: the desktop makes a self-signed certificate and a random token (`~/.local/share/nixie/`). The
  pairing link carries the address, the certificate's SHA-256 and the token.

The protocol is described at the top of `extension/nixie@breno5g/protocol.js`.

## Development

```sh
gjs -m tests/protocol.test.js
gjs -m tests/format.test.js     # what the top bar shows
gjs -m tests/server.test.js     # real TLS server, fake phones
tests/shots.sh                  # headless GNOME Shell: checks and screenshots of every state in tests/shots/
cd android && ./gradlew testDebugUnitTest
```

- **Without logging out**: `gjs -m tools/serve.js` runs the extension's server in a terminal and prints what
  arrives (stop the extension first; it holds the port). `gjs -m tools/pair.js` prints the pairing QR code.
- **Over the USB cable**, with no firewall change: `adb reverse tcp:51776 tcp:51776` and a pairing link with
  `h=127.0.0.1`.
- **A test timer**: `adb shell am start -a android.intent.action.SET_TIMER --ei android.intent.extra.alarm.LENGTH 120 --ez android.intent.extra.alarm.SKIP_UI true`

Design decisions live in `DESIGN.md`. The desktop screenshots come from the headless Shell, with stand-in app icons;
the phone ones from a Galaxy S25 Ultra.

## License

MIT
