<img src="docs/icon.svg" width="96" alt="">

# Nixie

Your Android phone's live notifications (a delivery on its way, a ride, navigation, a timer, a download) in the
GNOME top bar, like iPhone Live Activities on a Mac.

KDE Connect and GSConnect already mirror regular notifications, but they skip ongoing ones on purpose. Those
ongoing notifications are the ones that show something happening right now, and they're what this project sends.

## How it works

```
phone: LiveListener ──TLS, one JSON line per change──▶ desktop: extension (Server) ──▶ top bar
```

- **Android app** (`android/`): a notification listener picks the live notifications. Those are Android 16 Live
  Updates (the Now Bar on One UI), ongoing notifications from apps, and services that show progress, a timer,
  navigation or a call. Media players and "X is running" services are left out. It sends a snapshot of all of
  them on every change (at most every half second), and nothing in between.
- **GNOME extension** (`extension/nixie@breno5g/`): a TLS server on port 51776. It accepts only phones that
  present the pairing token, and forgets a phone when its connection closes or stops answering TCP keepalive
  (about 50 s). A phone asleep with a timer running stays.
- **Pairing**: the desktop makes a self-signed certificate and a random token (`~/.local/share/nixie/`). The
  pairing link carries the address, the certificate's SHA-256 and the token. The phone pins that certificate, so
  nobody else on the network can read or fake the traffic. Any web page can open an `nixie://` link, so the
  app always asks before pairing.

The protocol is described at the top of `extension/nixie@breno5g/protocol.js`.

## Status

The data path works end to end with a Galaxy S25 Ultra (Android 17, One UI 9): pairing, pinned TLS, the Clock
timer counting down, paused and resumed, and cleared when cancelled. The top-bar indicator, its menu and the
preferences page follow the approved design (`DESIGN.md`) and are checked in a headless Shell (`tests/shots.sh`);
they haven't run in the real session yet (that needs a log out).

Samsung's Clock doesn't use Android's Live Updates. It sets One UI's own `android.ongoingActivityNoti.*` extras,
which the Now Bar reads, and puts the timer inside a layout of its own (RemoteViews). The app reads those extras
too, and builds that layout to get the timer.

## Try it

1. Open the port to your network (ufw is on here):
   `sudo ufw allow from 192.168.1.0/24 to any port 51776 proto tcp`
2. Desktop: `./install.sh` and log out and back in, or, without logging out, `gjs -m tools/serve.js` (the
   same server as the extension, printing what arrives instead of showing it).
3. Phone, with USB debugging on:
   ```sh
   cd android && JAVA_HOME=~/.local/share/mise/installs/java/temurin-21 ./gradlew installDebug
   ```
   Open Nixie, allow notification access, and let it run in the background.
4. Pair: Extensions › Nixie › Settings shows a QR code (`gjs -m tools/pair.js` prints the same one in a
   terminal). Scan it with the camera, or run
   `adb shell am start -a android.intent.action.VIEW -d '<link>'`.
   Over the USB cable, with no firewall change: `adb reverse tcp:51776 tcp:51776` and a link with `h=127.0.0.1`.
5. Start a timer, a navigation or a delivery: it shows in the terminal. A timer from adb:
   `adb shell am start -a android.intent.action.SET_TIMER --ei android.intent.extra.alarm.LENGTH 120 --ez android.intent.extra.alarm.SKIP_UI true`

An APK installed from a file (not through adb) needs App info › ⋮ › Allow restricted settings before Android lets
it read notifications.

## Tests

```sh
gjs -m tests/protocol.test.js
gjs -m tests/format.test.js     # what the top bar shows
gjs -m tests/server.test.js     # real TLS server, fake phones
tests/shots.sh                  # headless GNOME Shell: checks + screenshots of every approved state in tests/shots/
cd android && ./gradlew testDebugUnitTest
```

## Install the extension

`./install.sh`, then log out and back in.
