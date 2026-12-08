// Wire protocol, phone → desktop: one JSON object per line over TLS.
//   {"type":"hello","v":1,"token":"<hex>","device":"Galaxy S25 Ultra"}   first line, once
//   {"type":"snapshot","items":[Item, ...]}                              on every change
// Desktop → phone: {"type":"welcome","name":"<hostname>"} after a good hello.
// Everything here comes from the network: validate it, cap it, never trust it.

export const VERSION = 1;
export const PORT = 51776;
/** App icons travel inline, so a line can be a few hundred KB; anything past this is an attack or a bug. */
export const MAX_LINE = 1024 * 1024;
const MAX_ITEMS = 20;
const MAX_ICON_CHARS = 128 * 1024;

const str = (v, max) => typeof v === 'string' ? v.slice(0, max) : '';
const isObject = v => typeof v === 'object' && v !== null && !Array.isArray(v);

/** A parsed message object, or null if the line isn't one. */
export function parseLine(line) {
    try {
        const msg = JSON.parse(line);
        return isObject(msg) && typeof msg.type === 'string' ? msg : null;
    } catch {
        return null;
    }
}

/** Compares every character so the time taken doesn't reveal how much of the token matched. */
function sameToken(a, b) {
    if (typeof a !== 'string' || a.length !== b.length)
        return false;
    let diff = 0;
    for (let i = 0; i < a.length; i++)
        diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
    return diff === 0;
}

/** The phone's device name if this is a valid hello carrying our token, else null. */
export function parseHello(msg, token) {
    if (msg?.type !== 'hello' || msg.v !== VERSION || !sameToken(msg.token, token))
        return null;
    return str(msg.device, 60).trim() || 'Phone';
}

function parseProgress(p) {
    if (!isObject(p))
        return null;
    if (p.indeterminate === true)
        return {indeterminate: true};
    const {value, max} = p;
    if (!Number.isSafeInteger(value) || !Number.isSafeInteger(max) || max <= 0)
        return null;
    return {value: Math.min(Math.max(value, 0), max), max};
}

function parseChrono(c) {
    if (!isObject(c) || !Number.isSafeInteger(c.base) || c.base <= 0)
        return null;
    return {base: c.base, down: c.down === true};
}

/** A base64 image (an app's icon or glyph), or '' when it's too long or isn't base64. */
const base64 = v => typeof v === 'string' && v.length <= MAX_ICON_CHARS && /^[A-Za-z0-9+/]*={0,2}$/.test(v) ? v : '';

function parseItem(raw) {
    if (!isObject(raw))
        return null;
    const key = str(raw.key, 256);
    if (!key)
        return null;
    const icon = base64(raw.icon);
    return {
        key,
        app: str(raw.app, 100),
        pkg: str(raw.pkg, 256),
        title: str(raw.title, 300),
        text: str(raw.text, 1000),
        short: str(raw.short, 40),
        progress: parseProgress(raw.progress),
        chrono: parseChrono(raw.chrono),
        color: /^#[0-9a-fA-F]{6}$/.test(raw.color) ? raw.color : '',
        icon,
        // The notification's small icon, a white mask the top bar paints in its own text colour.
        glyph: base64(raw.glyph),
        posted: Number.isSafeInteger(raw.posted) ? raw.posted : 0,
    };
}

/** The snapshot's valid items (at most MAX_ITEMS, keys unique), or null if this isn't a snapshot. */
export function parseSnapshot(msg) {
    if (msg?.type !== 'snapshot' || !Array.isArray(msg.items))
        return null;
    const seen = new Set();
    const items = [];
    for (const raw of msg.items) {
        const item = parseItem(raw);
        if (!item || seen.has(item.key))
            continue;
        seen.add(item.key);
        items.push(item);
        if (items.length === MAX_ITEMS)
            break;
    }
    return items;
}
