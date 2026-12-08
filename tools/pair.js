// Prints the pairing link and its QR code. Run with: gjs -m tools/pair.js
// The same link and QR code as the extension's preferences, for pairing from a terminal.
import Gio from 'gi://Gio';
import GLib from 'gi://GLib';
import {loadIdentity, localAddresses, pairingLink} from '../extension/ao-vivo@breno5g/pairing.js';
import {PORT} from '../extension/ao-vivo@breno5g/protocol.js';

try {
    const hosts = localAddresses();
    if (!hosts.length)
        throw new Error('no network connection');

    const link = pairingLink(await loadIdentity(), hosts, PORT, GLib.get_host_name());
    print(link);
    Gio.Subprocess.new(['qrencode', '-t', 'ansiutf8', link], Gio.SubprocessFlags.NONE).wait(null);
    print('Scan it with the phone camera, or: adb shell am start -a android.intent.action.VIEW -d "<link>"');
} catch (e) {
    printerr(e.message);
}
