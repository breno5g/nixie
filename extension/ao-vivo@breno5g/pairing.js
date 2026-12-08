import Gio from 'gi://Gio';
import GLib from 'gi://GLib';
import NM from 'gi://NM';

Gio._promisify(Gio.Subprocess.prototype, 'communicate_utf8_async');

export const DATA_DIR = GLib.build_filenamev([GLib.get_user_data_dir(), 'ao-vivo']);

async function run(argv) {
    const proc = Gio.Subprocess.new(argv, Gio.SubprocessFlags.STDOUT_PIPE | Gio.SubprocessFlags.STDERR_PIPE);
    const [stdout, stderr] = await proc.communicate_utf8_async(null, null);
    if (!proc.get_successful())
        throw new Error(`${argv[0]} failed: ${stderr.trim()}`);
    return stdout.trim();
}

/**
 * This desktop's TLS certificate and pairing token, created on first use.
 * The phone pins the certificate's SHA-256 and proves itself with the token; both reach it in the pairing link.
 */
export async function loadIdentity(dir = DATA_DIR) {
    GLib.mkdir_with_parents(dir, 0o700);
    const path = name => GLib.build_filenamev([dir, name]);
    const [cert, key, tokenFile] = [path('cert.pem'), path('key.pem'), path('token')];

    if (!GLib.file_test(cert, GLib.FileTest.EXISTS) || !GLib.file_test(key, GLib.FileTest.EXISTS)) {
        await run(['openssl', 'req', '-x509', '-newkey', 'ec', '-pkeyopt', 'ec_paramgen_curve:prime256v1',
            '-nodes', '-keyout', key, '-out', cert, '-days', '3650', '-subj', '/CN=Ao Vivo']);
        GLib.chmod(key, 0o600);
    }
    if (!GLib.file_test(tokenFile, GLib.FileTest.EXISTS))
        await resetToken(dir);

    const certificate = Gio.TlsCertificate.new_from_files(cert, key);
    const [, tokenBytes] = GLib.file_get_contents(tokenFile);
    return {
        certificate,
        fingerprint: GLib.compute_checksum_for_data(GLib.ChecksumType.SHA256, certificate.certificate),
        token: new TextDecoder().decode(tokenBytes).trim(),
    };
}

/** A new token: phones paired with the old one stop being accepted. */
export async function resetToken(dir = DATA_DIR) {
    const token = await run(['openssl', 'rand', '-hex', '32']);
    GLib.file_set_contents_full(GLib.build_filenamev([dir, 'token']), token,
        GLib.FileSetContentsFlags.CONSISTENT, 0o600);
}

/**
 * IPv4 addresses of this computer's Wi-Fi and wired connections, the default route's first. A phone on the same
 * network reaches one of them; VPNs, bridges and containers are left out.
 */
export function localAddresses(client = NM.Client.new(null)) {
    const primary = client.get_primary_connection();
    const connections = [primary, ...client.get_active_connections().filter(c => c !== primary)]
        .filter(c => c && ['802-11-wireless', '802-3-ethernet'].includes(c.get_connection_type()));
    const addresses = connections.flatMap(c => (c.get_ip4_config()?.get_addresses() ?? []).map(a => a.get_address()));
    return [...new Set(addresses)];
}

/** What the phone opens (from a QR code) to pair: where to connect, which certificate to expect, the token. */
export function pairingLink({fingerprint, token}, hosts, port, name) {
    const q = Object.entries({h: hosts.join(','), p: port, fp: fingerprint, t: token, n: name})
        .map(([k, v]) => `${k}=${encodeURIComponent(v)}`).join('&');
    return `aovivo://pair?${q}`;
}
