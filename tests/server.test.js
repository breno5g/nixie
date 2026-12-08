// Run with: gjs -m tests/server.test.js
// A real TLS server on a free port and fake phones talking to it, the way the Android app does.
import Gio from 'gi://Gio';
import GLib from 'gi://GLib';
import {loadIdentity} from '../extension/ao-vivo@breno5g/pairing.js';
import {VERSION} from '../extension/ao-vivo@breno5g/protocol.js';
import {Server, writeAll} from '../extension/ao-vivo@breno5g/server.js';

Gio._promisify(Gio.SocketClient.prototype, 'connect_to_host_async');
Gio._promisify(Gio.TlsConnection.prototype, 'handshake_async');
Gio._promisify(Gio.InputStream.prototype, 'read_bytes_async');

const eq = (actual, expected, what) => {
    if (JSON.stringify(actual) !== JSON.stringify(expected))
        throw new Error(`${what}: got ${JSON.stringify(actual)}, expected ${JSON.stringify(expected)}`);
};
const sleep = ms => new Promise(resolve => GLib.timeout_add(GLib.PRIORITY_DEFAULT, ms, () => resolve() ?? GLib.SOURCE_REMOVE));

const dir = GLib.dir_make_tmp('ao-vivo-XXXXXX');
const identity = await loadIdentity(dir);
let changes = 0;
const server = new Server({...identity, name: 'desk', onChange: () => changes++});
const port = server.start(0);

/** A fake phone: connects, pins the certificate like the app does, and sends lines. */
async function phone() {
    const tcp = await new Gio.SocketClient().connect_to_host_async('127.0.0.1', port, null);
    const tls = Gio.TlsClientConnection.new(tcp, null);
    let pinned = false;
    tls.connect('accept-certificate', (_c, cert) => {
        pinned = GLib.compute_checksum_for_data(GLib.ChecksumType.SHA256, cert.certificate) === identity.fingerprint;
        return pinned;
    });
    await Gio.TlsConnection.prototype.handshake_async.call(tls, GLib.PRIORITY_DEFAULT, null);
    eq(pinned, true, 'certificate matches the pairing fingerprint');
    const send = async obj => {
        const line = typeof obj === 'string' ? obj : `${JSON.stringify(obj)}\n`;
        await writeAll(tls.get_output_stream(), new TextEncoder().encode(line));
    };
    const read = async () => {
        const bytes = await tls.get_input_stream().read_bytes_async(4096, 0, null);
        return new TextDecoder().decode(bytes.toArray());
    };
    return {send, read, tls};
}

const hello = device => ({type: 'hello', v: VERSION, token: identity.token, device});
// `posted` follows the title, so later-named items are newer.
const posted = {'Pedido a caminho': 1, Timer: 2, Download: 3};
const snapshot = (...titles) => ({type: 'snapshot', items: titles.map((title, i) => ({key: `k${i}`, app: 'iFood', title, posted: posted[title]}))});

// Good phone: welcome, then its items show.
const a = await phone();
await a.send(hello('S25'));
eq(JSON.parse(await a.read()), {type: 'welcome', name: 'desk'}, 'welcome');
await a.send(snapshot('Pedido a caminho'));
await sleep(100);
eq(server.items.map(i => [i.title, i.device]), [['Pedido a caminho', 'S25']], 'items after snapshot');

// Second phone: items merge, newest first.
const b = await phone();
await b.send(hello('Tab'));
await b.read();
await b.send(snapshot('Timer', 'Download'));
await sleep(100);
eq(server.items.map(i => i.title), ['Download', 'Timer', 'Pedido a caminho'], 'two phones merged, newest first');
eq(server.devices, ['S25', 'Tab'], 'connected devices');

// An update re-posts the item (newer `posted`) but doesn't move it: the order is by when it started.
await a.send({type: 'snapshot', items: [{key: 'k0', app: 'iFood', title: 'Pedido entregue', posted: 99}]});
await sleep(100);
eq(server.items.map(i => i.title), ['Download', 'Timer', 'Pedido entregue'], 'update keeps its place');

// The same phone reconnecting replaces its old connection.
const a2 = await phone();
await a2.send(hello('S25'));
await a2.read();
await sleep(100);
eq(server.items.map(i => i.title), ['Download', 'Timer'], 'reconnect drops the old connection');
eq(await a.read(), '', 'old connection closed');

// Wrong token: closed, nothing shown.
const evil = await phone();
await evil.send({...hello('Evil'), token: 'f'.repeat(64)});
eq(await evil.read(), '', 'wrong token closed');

// A stranger can't make the server buffer a huge line before the hello.
const flood = await phone();
await flood.send('x'.repeat(10000));
eq(await flood.read(), '', 'long line before hello closed');

// Garbage after the hello closes the connection.
const junk = await phone();
await junk.send(hello('Junk'));
await junk.read();
await junk.send('{"type":"snapshot","items":"nope"}\n');
eq(await junk.read(), '', 'bad snapshot closed');

// A line split across writes still parses.
await a2.send('{"type":"snapshot","items":[{"key":"z","posted":0,"title":"Spl');
await sleep(50);
await a2.send('it"}]}\n');
await sleep(100);
eq(server.items.map(i => i.title), ['Split', 'Download', 'Timer'], 'split line, and a new item goes first');

// A snapshot full of icons (tens of KB, several TLS records) arrives whole.
await a2.send({type: 'snapshot', items: Array.from({length: 8}, (_, i) => ({key: `big${i}`, title: 'Big', icon: 'A'.repeat(3600)}))});
await sleep(200);
eq(server.items.filter(i => i.device === 'S25').length, 8, 'big snapshot arrives whole');
await a2.send({type: 'snapshot', items: [{key: 'z', posted: 0, title: 'Split'}]});
await sleep(100);

// A quiet phone keeps its items: a sleeping phone sends nothing while its timer runs.
await sleep(2500);
eq(server.items.map(i => i.title), ['Split', 'Download', 'Timer'], 'quiet phones keep their items');

// The kernel probes the connection instead (TCP keepalive), so a phone that left the network is still dropped.
const [, ssOut] = GLib.spawn_command_line_sync(`ss -tno state established "( sport = :${port} )"`);
// ss shows the next probe, e.g. "timer:(keepalive,17sec,0)"; the system default would say "119min".
const probes = [...new TextDecoder().decode(ssOut).matchAll(/timer:\(keepalive,(\d+)sec,/g)].map(m => Number(m[1]));
eq([probes.length, probes.every(s => s <= 20)], [2, true], 'both phone connections are probed every 20 s');

// A connection that closes takes its phone's items.
const before = changes;
a2.tls.close(null);
await sleep(200);
eq(server.items.map(i => i.title), ['Download', 'Timer'], 'closed connection dropped, the other phone kept');
eq(changes > before, true, 'drop reported');

server.stop();
await sleep(50);
eq(server.items, [], 'stop clears everything');
eq(await b.read(), '', 'stop closes connections');

GLib.spawn_command_line_sync(`rm -rf ${GLib.shell_quote(dir)}`);
print('server: ok');
