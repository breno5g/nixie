# DESIGN.md · Nixie

> If this file and the code disagree, the code wins until the person decides. Note the conflict under Open questions.

## Product

A GNOME Shell extension and an Android app that put the phone's live notifications in the top bar, like
Live Activities in a Mac's menu bar. Live notifications are a delivery on its way, a ride, navigation, a timer or a
download. It's used at the desk, on GNOME 51, with a Galaxy S25 Ultra (and a Tab S9+). Main job: a glance at the top
bar tells how the thing is going, without picking up the phone.

Version 1 surfaces:

- The top-bar indicator and its menu.
- A preferences page: the display mode, and the pairing QR code (replaces `tools/pair.js`).
- The phone app: home (the computer, what's live), a three-step setup, and pairing/forget sheets.

## Audience and voice

- The author first, on their desktop (GNOME 51, Wayland). Public repository (assumed, like Corneta and Tray Order).
- Interface text in English, sentence case; menu items in Title Case, as GNOME's HIG does (carried over from Tray
  Order). The phone app also speaks Portuguese (Brazil), picked in its settings or following the phone.
- What comes from the phone is shown as the app wrote it, in its own language ("Pedido a caminho").

## Mood

Words: native, glanceable (assumed). Never like:

- something that opens or blinks by itself when an item updates (the author);
- something wide that crowds the other top-bar items (the author);
- anything that gives away it's an extension (carried over).

## Brand

The Graticule family's (~/Development/projects/design-system): its strip in the top bar and live cards in the menu,
its tokens and controls in the phone app. GNOME Shell's stock widgets (`PanelMenu.Button`, `PopupMenu`, `St`) and
libadwaita's in the preferences window carry them. Icons come from the phone: in the bar, each app's notification
small icon in the bar's own colour (or, by preference, its own icon in colour); in the menu, the app's launcher icon in colour. Light and dark follow the Shell.

## References

- **iPhone Live Activities in the Mac menu bar** — take: a compact item with the app icon and one short live
  value; timers ticking seconds ("04:51"); details on click. Avoid: opening or expanding by itself on updates;
  taking a lot of width.
- **One UI's Now Bar** (assumed, it's where the data comes from) — take: the same short value and timer the phone
  shows. Avoid: not discussed.
- **Corneta, Tray Order** (the author's extensions) — take: native look, English text. Avoid: nothing noted.
- **apps.oprimo.dev, "Os que eu uso todo dia"** — the author's taste for a solid visual line: cards with a thin
  border and large radius, app icon tiles, bold name over one muted line cut with "…", an arrow, a cyan accent,
  Clash Display titles on deep navy. On 2026-12-07 the author chose native for now, so nothing is taken from it yet.

## Constraints

- GNOME Shell 51 on Wayland: extension code only reloads at login, so boards are screenshots of a headless Shell
  (as in Tray Order).
- The top bar is shared with tray icons and other indicators: every item has a maximum width and cuts text with "…".
- Motion: a live timer's label changes every second, worked out on the desktop from the end time the phone sends
  (no per-second traffic). Nothing else moves.
- Keyboard and screen reader: stock menu navigation; each item has an accessible name ("iFood, Pedido a caminho").

## Decisions log

- 2026-12-07 — Own Android app and own extension, paired by QR code, pinned TLS, token. Picked by the author over
  changing KDE Connect and GSConnect.
- 2026-12-07 — Three top-bar modes, picked in preferences: one item per live activity; only the newest, with the
  rest in the menu; one icon with a count, everything in the menu. The author wants all three.
- 2026-12-07 — Never opens or blinks by itself: on an update only the text changes; the menu opens on click. The
  author's rule.
- 2026-12-07 — Each item has a maximum width and ends long text with "…". The author's rule.
- 2026-12-07 — Timers tick seconds in the bar ("04:51"), like the Mac. Picked by the author.
- 2026-12-07 — A paused timer shows the phone's text ("5 m / Paused") and doesn't tick. Found on the S25: Samsung's
  Clock sends a stopped timer.
- 2026-12-07 — Port 51776/tcp opened in ufw for 192.168.0.0/16, like the existing KDE Connect rule. The author
  approved.
- 2026-12-07 — DESIGN.md approved by the author.
- 2026-12-07 — No design tool: the Shell's stock widgets and libadwaita are the design system, so there's nothing
  to import or draw elsewhere. Boards are screenshots of a headless Shell and of the real preferences window, as in
  Tray Order.
- 2026-12-07 — Scope of the first design: the top-bar indicator and its menu (three modes), and the preferences
  page. The phone's setup screen comes later. The author confirmed.
- 2026-12-07 — Native for now; apps.oprimo.dev kept as a reference for later. The author's choice.
- 2026-12-07 — Approved states, with the author's answers: nothing live hides the indicator; "each" shows up to
  three, then "+N"; clicking a menu row does nothing (rows don't react to the pointer); a phone that leaves takes
  its items with it after 90 s; a one-time "Pair your phone" notification with Open Settings before the first
  phone connects.
- 2026-12-07 — Default mode "each" (one item per activity, like the Mac).
- 2026-12-07 — The bar value: the timer, else the phone's short text, else the progress ("45%"), else the title;
  about twelve characters (7.5em), then "…". Numbers use tabular figures so a ticking timer doesn't shake the bar.
- 2026-12-07 — Menu rows: app icon (32 px), app name (and the phone's, with two phones) over the bold title, the
  text in up to two lines, and a native progress bar (the Shell's slider look). The corner shows the timer, else
  the percentage. About eight rows before it scrolls.
- 2026-12-07 — Order is by when an activity started, newest on top; an update changes its row in place. Apps
  re-post on every update, so ordering by post time would reshuffle an open menu.
- 2026-12-07 — Count mode: the phone icon with the number tight beside it — found in the self-check: with the
  bar's normal spacing they read as two things.
- 2026-12-07 — The phone icon stands in for a missing or broken app icon, at three quarters of the size — found in
  the self-check: full size it outweighed the colour icons.
- 2026-12-07 — Preferences: Top Bar (Show), Phones (connected now), Pair a Phone (QR code folded once a phone has
  connected, with its addresses, Copy Link and the port/firewall note), Unpair All Phones in red with a
  confirmation. "No phone connected yet" becomes "No phone connected" after the first phone.

- 2026-12-07 — The bar's chips are updated in place and rebuilt only when the mode or the items with a chip
  change. Found in real use: with a timer and a Samsung Health walk, the phone re-sends every second and the
  rebuilt icons blinked. `tests/shots.sh` now checks the icons survive an update.

- 2026-12-07 — A phone that leaves loses its items after about 50 s, when it stops answering TCP keepalive; a
  phone that only sleeps keeps them. Found in real use: items vanished at times, because the 90 s silence rule
  waited for re-sends that Android's timers don't make while the phone sleeps. The author's rule ("somem") holds.

- 2026-12-07 — The bar's "short text" is also One UI's Now Bar chip text, and a menu row's text adds the Now
  Bar's second line ("00:27 · Paused"). Found in real use: Samsung Health's walk has no Chronometer, only its
  duration as text in the chip, so the bar showed "Walking". The author confirmed the fix.

- 2026-12-08 — The app family's identity (design-system/) replaces the native look: the strip in the top bar and
  live cards in the menu, light and dark; the Android setup screen takes the family's colours, fonts and cards. The
  author's choice; the name "Ao Vivo" is to be replaced (the author asked for better names).
- 2026-12-08 — Renamed Ao Vivo → Nixie, as part of the Graticule app family (see
  ~/Development/projects/design-system/DESIGN.md). Extension nixie@breno5g, schema org.gnome.shell.extensions.nixie,
  Android dev.breno5g.nixie, pairing links nixie://, data in ~/.local/share/nixie. The old app had to be replaced
  (new package id), so the phone pairs again.

- 2026-12-08 — Phone app redesigned in the family's look, from three directions (Connection, Mirror, List): the author
  picked "Connection". Home: the computer is the hero (name, a status square, how many are live in dots), live cards
  below (the same as the GNOME menu, updated in place), notices only for problems (can't reach + Try again, refused +
  Pair again, battery), and "Forget <computer>" at the end behind a sheet. A three-step setup (notifications with the
  restricted-settings way out, battery with Skip, pair with the phone's camera) replaces home until done. Pairing and
  forgetting use a bottom sheet instead of the stock dialog. The connection state is now a value (paired, connecting,
  connected, idle, unreachable, refused) instead of a sentence.

- 2026-12-08 — Checked on the S25 (dark, light, every setup step, both sheets, empty, live and unreachable home).
  Fixed in the self-check: sheets reach the bottom edge (they stopped above the navigation bar).

- 2026-12-08 — The phone's home rebuilds only when the screen itself changes (a setup step, home, another
  computer); connection changes update the notices and the status in place. Found in the on-device check: a rebuild
  during a tap could land it on a control that had just moved (the pairing got forgotten once while testing).

- 2026-12-08 — Apps that keep their content in their own layout (iFood, Mercado Livre) are read from it: the phone
  builds the layout and takes its visible texts (buttons skipped) and progress bars. Title falls back to the
  collapsed layout's first line ("Pedido sendo preparado"); the text is its other lines, a "Label:" joined to its
  value, then the expanded layout's own lines (the restaurant and order number); a step bar becomes progress (done
  steps whole, the one in progress half); the value is the latest time it mentions ("11:57 - 12:07" → 12:07,
  "Chegará até as 11:25 h" → 11:25). Found with a real iFood and Mercado Livre order: iFood sent no title, text or
  progress at all, so the card showed only "iFood".
- 2026-12-08 — The Clock's Chronometer shows a second less than its base says (07:40 with 461 s left), so a timer's
  base follows the text it shows (`Live.chronoBase`); the phone and the computer now match the status chip. Coming
  back to the app refreshes the cards and restarts their ticking (it froze after leaving the app). Sheets reach the
  screen's bottom edge (`fitInsetsTypes = 0`): no more band under them.
- 2026-12-08 — One UI's "Clear all" also removes the delivery apps' ongoing notifications (reason CANCEL_ALL); iFood and
  Mercado Livre don't post them again when opened, only on their next status change. Nixie can only mirror what the
  phone has, so that's a gap on the phone, not in Nixie.

- 2026-12-08 — Audit fixes from the family (design-system/DESIGN.md, same date), approved by the author: gem jade
  (`#1fae78`, `#0b6e49` on light) for the dots everywhere; the top bar shows each app's notification small icon, sent by
  the phone as a white mask and tinted with the bar's own text colour (Clutter.ColorizeEffect), the phone icon when there's
  none; cards keep the colour launcher icon. Phone app: the wordmark is the only italic in jade, titles are Newsreader roman
  at 28, no label above a sheet's title, the primary is ink on dark, Forget confirms with the destructive button and is
  reached through a quiet danger link at the bottom of home, notices carry a status square and a bordered action (two can
  show at once), "Live now" only heads a list, and setup's waiting step is the family's empty state with the owl awake.
  Dots stay as they are (the author's call), including the 1x outline look in the GNOME menu.

- 2026-12-08 — Language and theme in the phone app (the author picked A from three: a header button with one sheet,
  over a settings screen and controls inline at the end of home). A faders button beside the wordmark, on home and every
  setup step, opens a sheet with Theme (System, Light, Dark) and Language (System, English, Português) as segmented
  controls, each with a line saying what System resolves to ("Following the phone: English (no Español yet)"). Android
  keeps both (UiModeManager per-app night mode, LocaleManager per-app locales); changes apply at once and the sheet comes
  back after the screen is recreated. Before Android 13 the sheet shows only Theme. Forget stays at the bottom of home.
  All the phone app's text moved to string resources, with a Portuguese (Brazil) translation (the family's brief: English
  first, with Portuguese). Checked on the S25: Português and Claro applied, sheet reopened, back to System, no crash.

- 2026-12-08 — The top bar's app icons are a preference (Top Bar › App Icons): Simplified, the default (each app's
  notification icon in the bar's colour, like GNOME's other icons), or Original (each app's own icon in colour, as the
  cards show it). The author's reason: Nixie will reach Windows and other desktops, whose trays show icons in colour.
  The headless boards check both styles, dark and light (14-bar-original, 15-bar-original-light).

## Open questions

- Show on the lock screen? Assumed no for version 1.
- What Uber, 99 and Maps send hasn't been seen yet (Clock, Health, iFood and Mercado Livre have).
- Not rendered in the boards (the preferences run in another process the test can't click or starve): the
  Unpair dialog and its toast, no network, qrencode missing, openssl failing, and the spinner while the key is
  made. The code paths exist; look at them once by hand.
- The apps.oprimo.dev visual line, when native stops being the goal.

