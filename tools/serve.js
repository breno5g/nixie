// Runs the extension's server outside GNOME Shell and prints what the phone sends. Run with: gjs -m tools/serve.js
// For trying the phone side without logging out; stop the extension first or the port is taken.
import GLib from 'gi://GLib';
import {loadIdentity} from '../extension/ao-vivo@breno5g/pairing.js';
import {PORT} from '../extension/ao-vivo@breno5g/protocol.js';
import {Server} from '../extension/ao-vivo@breno5g/server.js';

const server = new Server({
    ...await loadIdentity(),
    name: GLib.get_host_name(),
    onChange: () => {
        const time = GLib.DateTime.new_now_local().format('%T');
        const items = server.items.map(({icon, ...rest}) => ({...rest, icon: `${icon.length} chars`}));
        print(`${time} ${JSON.stringify(items, null, 1)}`);
    },
});
server.start(PORT);
print(`Listening on ${PORT}; Ctrl+C to stop`);
new GLib.MainLoop(null, false).run();
