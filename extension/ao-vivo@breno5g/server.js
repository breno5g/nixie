import Gio from 'gi://Gio';
import GLib from 'gi://GLib';
import {MAX_LINE, parseHello, parseLine, parseSnapshot} from './protocol.js';

Gio._promisify(Gio.TlsConnection.prototype, 'handshake_async');
Gio._promisify(Gio.InputStream.prototype, 'read_bytes_async');
Gio._promisify(Gio.OutputStream.prototype, 'write_bytes_async');

const NEWLINE = 10;
// Linux TCP keepalive: first probe after 20 s idle, then every 10 s; 3 unanswered probes close the connection.
const [IPPROTO_TCP, TCP_KEEPIDLE, TCP_KEEPINTVL, TCP_KEEPCNT] = [6, 4, 5, 6];
const KEEPALIVE = {[TCP_KEEPIDLE]: 20, [TCP_KEEPINTVL]: 10, [TCP_KEEPCNT]: 3};

/**
 * Writes every byte. One TLS write can take only part of a buffer, and GJS's write_all_async loses larger
 * buffers (a 29 KB snapshot arrived as nothing), so this loops over write_bytes_async.
 */
export async function writeAll(stream, bytes, cancellable = null) {
    for (let offset = 0; offset < bytes.length;)
        offset += await stream.write_bytes_async(new GLib.Bytes(bytes.subarray(offset)), GLib.PRIORITY_DEFAULT, cancellable);
}

/**
 * Accepts phones over TLS and keeps what each one says is live right now, until its connection closes or stops
 * answering TCP keepalive (about 50 s). The phone's kernel answers those without waking the app, so a phone
 * asleep with a timer running keeps it, and one that left the network loses it. (Waiting for the phone to
 * re-send didn't work: Android's timers stop while the phone sleeps, so sleeping phones were dropped.)
 */
export class Server {
    constructor({certificate, token, name, onChange, handshakeSeconds = 10}) {
        Object.assign(this, {certificate, token, name, onChange, handshakeSeconds});
        this._peers = new Set();
    }

    /** Listens on `port`, or on any free port if it's 0. Returns the port. */
    start(port) {
        this._service = new Gio.SocketService();
        if (port)
            this._service.add_inet_port(port, null);
        else
            port = this._service.add_any_inet_port(null);
        this._service.connect('incoming', (_service, connection) => {
            new Peer(this, connection).run();
            return true;
        });
        this._service.start();
        return port;
    }

    stop() {
        this._service?.stop();
        this._service?.close();
        this._service = null;
        for (const peer of [...this._peers])
            peer.close();
    }

    /**
     * Everything live on every connected phone, the most recently started first. Updates don't move an item:
     * apps re-post on every change, so `posted` would reshuffle an open menu.
     */
    get items() {
        return [...this._peers]
            .flatMap(peer => peer.items.map(item => ({...item, device: peer.device})))
            .sort((a, b) => b.since - a.since || b.posted - a.posted);
    }

    /** Names of the phones connected right now. */
    get devices() {
        return [...this._peers].map(peer => peer.device).sort();
    }

    _admit(peer) {
        // A phone that reconnects (new Wi-Fi, desktop restart) replaces its old, possibly dead, connection.
        for (const old of this._peers) {
            if (old.device === peer.device)
                old.close();
        }
        this._peers.add(peer);
        this.onChange();
    }

    _drop(peer) {
        if (this._peers.delete(peer))
            this.onChange();
    }
}

class Peer {
    constructor(server, connection) {
        this.server = server;
        this.connection = connection;
        this.device = null;
        this.items = [];
        this._cancellable = new Gio.Cancellable();
        this._timer = 0;
    }

    async run() {
        try {
            const socket = this.connection.get_socket();
            socket.set_keepalive(true);
            for (const [option, value] of Object.entries(KEEPALIVE))
                socket.set_option(IPPROTO_TCP, Number(option), value);
            this._tls = Gio.TlsServerConnection.new(this.connection, this.server.certificate);
            this._tls.authentication_mode = Gio.TlsAuthenticationMode.NONE;
            // A stranger gets this long to finish the handshake and say a valid hello.
            this._timer = GLib.timeout_add_seconds(GLib.PRIORITY_DEFAULT, this.server.handshakeSeconds, () => {
                this._timer = 0;
                this.close();
                return GLib.SOURCE_REMOVE;
            });
            // GnuTLS connections are DTLS ones too; name the TLS method or GJS picks the DTLS one.
            await Gio.TlsConnection.prototype.handshake_async.call(this._tls, GLib.PRIORITY_DEFAULT, this._cancellable);
            await this._read();
        } catch (e) {
            if (!e.matches?.(Gio.IOErrorEnum, Gio.IOErrorEnum.CANCELLED) && !e.matches?.(Gio.TlsError, Gio.TlsError.EOF))
                console.debug(`Ao Vivo: connection ended: ${e.message}`);
        } finally {
            this.close();
        }
    }

    async _read() {
        const input = this._tls.get_input_stream();
        const decoder = new TextDecoder();
        let buffer = new Uint8Array(0);
        for (;;) {
            const bytes = await input.read_bytes_async(64 * 1024, GLib.PRIORITY_DEFAULT, this._cancellable);
            if (bytes.get_size() === 0)
                return;
            const chunk = bytes.toArray();
            const joined = new Uint8Array(buffer.length + chunk.length);
            joined.set(buffer);
            joined.set(chunk, buffer.length);
            buffer = joined;

            let end;
            while ((end = buffer.indexOf(NEWLINE)) !== -1) {
                const line = decoder.decode(buffer.subarray(0, end));
                buffer = buffer.slice(end + 1);
                if (!await this._handle(parseLine(line)))
                    return;
            }
            // Before the hello, only a hello-sized line is allowed: strangers don't get to fill memory.
            if (buffer.length > (this.device ? MAX_LINE : 4096))
                return;
        }
    }

    /** False closes the connection. */
    async _handle(msg) {
        if (!this.device) {
            this.device = parseHello(msg, this.server.token);
            if (!this.device)
                return false;
            GLib.source_remove(this._timer);
            this._timer = 0;
            this.server._admit(this);
            const welcome = `${JSON.stringify({type: 'welcome', name: this.server.name})}\n`;
            await writeAll(this._tls.get_output_stream(), new TextEncoder().encode(welcome), this._cancellable);
            return true;
        }
        const items = parseSnapshot(msg);
        if (!items)
            return false;
        const since = new Map(this.items.map(item => [item.key, item.since]));
        const now = Date.now();
        this.items = items.map(item => ({...item, since: since.get(item.key) ?? now}));
        this.server.onChange();
        return true;
    }

    close() {
        if (this._timer)
            GLib.source_remove(this._timer);
        this._timer = 0;
        this._cancellable.cancel();
        try {
            (this._tls ?? this.connection).close(null);
        } catch {
            // Already closed: nothing to release.
        }
        this.server._drop(this);
    }
}
