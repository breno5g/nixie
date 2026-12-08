#!/bin/sh
# Link the extension from this repo into place, so edits here take effect
# without copying. Safe to run again.
set -eu
repo=$(cd "$(dirname "$0")" && pwd)
ext=ao-vivo@breno5g
ext_dir="${XDG_DATA_HOME:-$HOME/.local/share}/gnome-shell/extensions"

target="$ext_dir/$ext"
if [ -e "$target" ] && [ ! -L "$target" ]; then
    echo "$target exists and isn't a symlink; move it away first" >&2
    exit 1
fi
mkdir -p "$ext_dir"
glib-compile-schemas "$repo/extension/$ext/schemas"
ln -sfn "$repo/extension/$ext" "$target"
echo "$target -> $repo/extension/$ext"
if ! gnome-extensions enable "$ext" 2>/dev/null; then
    # The running Shell only finds new extensions at login: turn it on for then.
    enabled=$(gsettings get org.gnome.shell enabled-extensions)
    case "$enabled" in
        *"'$ext'"*) ;;
        *) gsettings set org.gnome.shell enabled-extensions \
            "$(echo "$enabled" | sed "s/]\$/, '$ext']/; s/^@as \[, /[/; s/^\[, /[/")" ;;
    esac
fi
echo "Log out and back in to load extension changes (GNOME on Wayland can't reload them)."
