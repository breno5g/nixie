#!/bin/sh
# Checks the extension and screenshots every approved state into tests/shots/, from a headless GNOME Shell
# with fake phones speaking the real protocol. The whole D-Bus session gets its own config, data and runtime dirs: services
# it starts (dconf above all) inherit the bus's environment, not the Shell's.
set -eu
root=$(cd "$(dirname "$0")/.." && pwd)
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT INT TERM
mkdir -p "$tmp/config" "$tmp/data" "$tmp/cache" "$tmp/state" "$tmp/runtime"
chmod 700 "$tmp" "$tmp/runtime"
# Only a user database: the system one (Manjaro) turns on Dash to Dock and others.
echo "user-db:user" > "$tmp/profile"
real_enabled=$(gsettings get org.gnome.shell enabled-extensions)

glib-compile-schemas --strict "$root/extension/nixie@breno5g/schemas"
# Stand-in app icons (a letter on a colour), as the phone would send them: 96 px PNGs.
mkdir -p "$tmp/icons"
for spec in clock:#3d7fd9:C food:#e53935:F maps:#2e9d5b:M ride:#111111:R files:#f29900:D health:#00a3a3:H drive:#7b5cd6:G voice:#c2185b:V; do
    name=${spec%%:*}; rest=${spec#*:}; colour=${rest%%:*}; letter=${rest#*:}
    magick -size 96x96 xc:none -fill "$colour" -draw 'roundrectangle 0,0 95,95 24,24' \
        -fill white -font DejaVu-Sans-Bold -pointsize 48 -gravity center -annotate 0 "$letter" "$tmp/icons/$name.png"
done
# Stand-in small icons, as the phone sends them: white masks, 48 px. The voice recorder sends none (the phone icon shows).
while read -r name path; do
    printf '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 16 16"><path fill="#fff" fill-rule="evenodd" d="%s"/></svg>' "$path" |
        rsvg-convert -w 48 -h 48 -o "$tmp/icons/$name-glyph.png"
done <<'GLYPHS'
clock M3.5 1.5h9V3h-1c0 2.2-1.4 3.6-2.5 5 1.1 1.4 2.5 2.8 2.5 5h1v1.5h-9V13h1c0-2.2 1.4-3.6 2.5-5C5.9 6.6 4.5 5.2 4.5 3h-1zM6 3c0 1.5.9 2.6 2 3.8C9.1 5.6 10 4.5 10 3z
food M3 5.6h10l-1 8.4H4zM5.4 5.6a2.6 2.6 0 0 1 5.2 0H9.2a1.2 1.2 0 0 0-2.4 0z
maps M8 1.4l5.4 13.2L8 11.5l-5.4 3.1z
ride M3.2 7.2L4.6 3.6c.2-.5.6-.8 1.1-.8h4.6c.5 0 .9.3 1.1.8l1.4 3.6c.6.2 1 .8 1 1.4V12h-1.4v1.4h-1.8V12H5.4v1.4H3.6V12H2.2V8.6c0-.6.4-1.2 1-1.4zm1.6-.2h6.4l-1-2.6H5.8zM4.6 10.6a1 1 0 1 0 0-2 1 1 0 0 0 0 2zm6.8 0a1 1 0 1 0 0-2 1 1 0 0 0 0 2z
files M7.2 1.6h1.6v6.8l2.3-2.3 1.1 1.1L8 11.4 3.8 7.2l1.1-1.1 2.3 2.3zM3 12.6h10V14H3z
health M8.6 1.4a1.4 1.4 0 1 1 0 2.8 1.4 1.4 0 0 1 0-2.8zM6.8 5l2.6.4 1.3 2.5 1.9.7-.5 1.3-2.4-.9-.7-1.2-.6 2.3 1.8 1.9v3.2H8.8v-2.6L7.1 11l-.9 3.6H4.8l1.4-6.4-1.1.6v1.8H3.7V7.7z
drive M7.2 14.4h1.6V7.6l2.3 2.3 1.1-1.1L8 4.6 3.8 8.8l1.1 1.1 2.3-2.3zM3 1.4h10v1.4H3z
GLYPHS
# Don't let the test Shell try to mount a phone plugged in for adb.
env GIO_USE_VFS=local DCONF_PROFILE="$tmp/profile" XDG_CONFIG_HOME="$tmp/config" XDG_RUNTIME_DIR="$tmp/runtime" \
    dbus-run-session -- gsettings set org.gnome.desktop.media-handling automount false 2>/dev/null
mkdir -p "$root/tests/shots"
rm -f "$root/tests/shots"/*.png
# The real data dir stays readable (desktop files give apps their names and icons), never written.
env DCONF_PROFILE="$tmp/profile" XDG_CONFIG_HOME="$tmp/config" XDG_DATA_HOME="$tmp/data" \
    XDG_CACHE_HOME="$tmp/cache" XDG_STATE_HOME="$tmp/state" XDG_RUNTIME_DIR="$tmp/runtime" \
    XDG_DATA_DIRS="$HOME/.local/share:${XDG_DATA_DIRS:-/usr/local/share:/usr/share}" \
    G_MESSAGES_DEBUG="${G_MESSAGES_DEBUG:-}" NIXIE_ROOT="$root" NIXIE_PORT=51790 NIXIE_ICONS="$tmp/icons" \
    timeout 180 dbus-run-session -- gnome-shell --headless --no-x11 --virtual-monitor 1280x800 \
    --automation-script="$root/tests/shots.js" > "$root/tests/shots/shell.log" 2>&1 || true

grep -E 'SHOTS|JS ERROR|Nixie|nixie@' "$root/tests/shots/shell.log" || true
if [ "$(gsettings get org.gnome.shell enabled-extensions)" != "$real_enabled" ]; then
    echo "The test changed the real session's enabled extensions! Was: $real_enabled" >&2
    exit 2
fi
grep -q 'SHOTS all checks passed' "$root/tests/shots/shell.log"
