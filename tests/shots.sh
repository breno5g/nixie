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

glib-compile-schemas --strict "$root/extension/ao-vivo@breno5g/schemas"
# Stand-in app icons (a letter on a colour), as the phone would send them: 96 px PNGs.
mkdir -p "$tmp/icons"
for spec in clock:#3d7fd9:C food:#e53935:F maps:#2e9d5b:M ride:#111111:R files:#f29900:D health:#00a3a3:H drive:#7b5cd6:G voice:#c2185b:V; do
    name=${spec%%:*}; rest=${spec#*:}; colour=${rest%%:*}; letter=${rest#*:}
    magick -size 96x96 xc:none -fill "$colour" -draw 'roundrectangle 0,0 95,95 24,24' \
        -fill white -font DejaVu-Sans-Bold -pointsize 48 -gravity center -annotate 0 "$letter" "$tmp/icons/$name.png"
done
# Don't let the test Shell try to mount a phone plugged in for adb.
env GIO_USE_VFS=local DCONF_PROFILE="$tmp/profile" XDG_CONFIG_HOME="$tmp/config" XDG_RUNTIME_DIR="$tmp/runtime" \
    dbus-run-session -- gsettings set org.gnome.desktop.media-handling automount false 2>/dev/null
mkdir -p "$root/tests/shots"
rm -f "$root/tests/shots"/*.png
# The real data dir stays readable (desktop files give apps their names and icons), never written.
env DCONF_PROFILE="$tmp/profile" XDG_CONFIG_HOME="$tmp/config" XDG_DATA_HOME="$tmp/data" \
    XDG_CACHE_HOME="$tmp/cache" XDG_STATE_HOME="$tmp/state" XDG_RUNTIME_DIR="$tmp/runtime" \
    XDG_DATA_DIRS="$HOME/.local/share:${XDG_DATA_DIRS:-/usr/local/share:/usr/share}" \
    G_MESSAGES_DEBUG="${G_MESSAGES_DEBUG:-}" AO_VIVO_ROOT="$root" AO_VIVO_PORT=51790 AO_VIVO_ICONS="$tmp/icons" \
    timeout 180 dbus-run-session -- gnome-shell --headless --no-x11 --virtual-monitor 1280x800 \
    --automation-script="$root/tests/shots.js" > "$root/tests/shots/shell.log" 2>&1 || true

grep -E 'SHOTS|JS ERROR|Ao Vivo|ao-vivo@' "$root/tests/shots/shell.log" || true
if [ "$(gsettings get org.gnome.shell enabled-extensions)" != "$real_enabled" ]; then
    echo "The test changed the real session's enabled extensions! Was: $real_enabled" >&2
    exit 2
fi
grep -q 'SHOTS all checks passed' "$root/tests/shots/shell.log"
