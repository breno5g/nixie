// Checks and screenshots of the approved states, inside a headless GNOME Shell.
// Run through tests/shots.sh, which keeps it away from the running session.
import Gio from 'gi://Gio';
import GLib from 'gi://GLib';
import Shell from 'gi://Shell';
import * as Main from 'resource:///org/gnome/shell/ui/main.js';
import {ExtensionState, ExtensionType} from 'resource:///org/gnome/shell/misc/extensionUtils.js';

const ROOT = GLib.getenv('NIXIE_ROOT');
const PORT = Number(GLib.getenv('NIXIE_PORT'));
const ICONS = GLib.getenv('NIXIE_ICONS');
const OUT = `${ROOT}/tests/shots`;
const UUID = 'nixie@breno5g';


Gio._promisify(Gio.SocketClient.prototype, 'connect_to_host_async');
Gio._promisify(Gio.TlsConnection.prototype, 'handshake_async');

let writeAll;
const say = (...a) => console.log('SHOTS', ...a);
const sleep = ms => new Promise(r => GLib.timeout_add(GLib.PRIORITY_DEFAULT, ms, () => {
    r();
    return GLib.SOURCE_REMOVE;
}));

let failures = 0;
/** The bar segment's glyph carries the tint, in the colour the bar gives its text right now. */
const tinted = segment => {
    const effect = segment._icon.get_effect('nixie-tint');
    return Boolean(effect) && effect.tint.to_string() === segment._icon.get_theme_node().get_foreground_color().to_string();
};

function check(what, actual, expected) {
    const ok = JSON.stringify(actual) === JSON.stringify(expected);
    failures += ok ? 0 : 1;
    say(ok ? 'PASS' : 'FAIL', what, ok ? '' : `got ${JSON.stringify(actual)}, expected ${JSON.stringify(expected)}`);
}

async function shot(name, area = 'panel') {
    await sleep(700);
    const stream = Gio.File.new_for_path(`${OUT}/${name}.png`).replace(null, false, Gio.FileCreateFlags.NONE, null);
    const shooter = new Shell.Screenshot();
    if (area === 'panel')
        await shooter.screenshot_area(global.stage.width - 700, 0, 700, Main.panel.height, stream);
    else if (area === 'menu')
        await shooter.screenshot_area(global.stage.width - 700, 0, 700, 640, stream);
    else
        await shooter.screenshot(false, stream);
    stream.close(null);
    say('saved', name);
}

const icon = name => GLib.base64_encode(GLib.file_get_contents(`${ICONS}/${name}.png`)[1]);
const glyph = name => GLib.base64_encode(GLib.file_get_contents(`${ICONS}/${name}-glyph.png`)[1]);

/** A fake phone: pins nothing (it's our own server), says hello with the real token, sends snapshots. */
async function phone(device, identity) {
    const tcp = await new Gio.SocketClient().connect_to_host_async('127.0.0.1', PORT, null);
    const tls = Gio.TlsClientConnection.new(tcp, null);
    tls.connect('accept-certificate', () => true);
    await Gio.TlsConnection.prototype.handshake_async.call(tls, GLib.PRIORITY_DEFAULT, null);
    const write = obj => writeAll(tls.get_output_stream(), new TextEncoder().encode(`${JSON.stringify(obj)}\n`));
    await write({type: 'hello', v: 1, token: identity.token, device});
    return {
        send: async items => {
            await write({type: 'snapshot', items});
            await sleep(300);
        },
        close: () => tls.close(null),
    };
}

// Realistic, messy live items, as the phones send them.
const now = () => Date.now();
const timer = () => ({key: 'clock', app: 'Clock', icon: icon('clock'), glyph: glyph('clock'), title: 'Timer', text: '5 m / 22:41',
    chrono: {base: now() + 291_500, down: true}, posted: 1});
const food = (title = 'Pedido a caminho') => ({key: 'food', app: 'iFood', icon: icon('food'), glyph: glyph('food'), title,
    text: 'Nonna Maria Cucina Italiana & Pizzeria · chega entre 22:40 e 22:50', progress: {value: 2, max: 4}, posted: 2});
const maps = () => ({key: 'maps', app: 'Maps', icon: icon('maps'), glyph: glyph('maps'), title: 'Vire à direita na Av. Deputado Esteves Rodrigues',
    short: '350 m', text: 'Chegada 22:58 · 12 min', progress: {value: 35, max: 100}, posted: 3});
const extra = () => [
    {key: 'ride', app: 'Uber', icon: icon('ride'), glyph: glyph('ride'), title: 'Motorista a caminho', text: 'Toyota Corolla prata · ABC1D23',
        progress: {indeterminate: true}},
    {key: 'files', app: 'Chrome', icon: icon('files'), glyph: glyph('files'), title: 'relatorio-anual-2026-versao-final-revisada.pdf',
        text: '12,4 MB de 27,5 MB', progress: {value: 45, max: 100}},
    {key: 'health', app: 'Samsung Health', icon: icon('health'), glyph: glyph('health'), title: 'Corrida ao ar livre', text: '2,41 km · 6\'12"/km',
        chrono: {base: now() - 935_000, down: false}},
    {key: 'drive', app: 'Drive', icon: icon('drive'), glyph: glyph('drive'), title: 'Enviando 3 arquivos', text: '', progress: {value: 7, max: 10}},
    {key: 'voice', app: 'Voice Recorder', icon: icon('voice'), title: 'Gravando', text: 'Reunião de planejamento',
        chrono: {base: now() - 64_000, down: false}},
];

async function main() {
    await sleep(1500);
    Main.overview.hide();
    const manager = Main.extensionManager;
    await manager.loadExtension(manager.createExtensionObject(UUID, Gio.File.new_for_path(`${ROOT}/extension/${UUID}`),
        ExtensionType.PER_USER));
    manager.enableExtension(UUID);
    for (let i = 0; i < 50 && !manager.lookup(UUID).stateObj?._server; i++)
        await sleep(100);
    const ext = manager.lookup(UUID);
    say('loaded', ext.state === ExtensionState.ACTIVE ? 'active' : `state ${ext.state} ${ext.error ?? ''}`);
    const settings = ext.stateObj._settings;
    const indicator = Main.panel.statusArea[UUID];
    // Any error while showing items would otherwise only close the phone's connection.
    const setItems = indicator.setItems.bind(indicator);
    indicator.setItems = items => {
        try {
            setItems(items);
        } catch (e) {
            failures++;
            logError(e, 'SHOTS FAIL setItems threw');
            throw e;
        }
    };
    const {loadIdentity} = await import(`file://${ROOT}/extension/${UUID}/pairing.js`);
    ({writeAll} = await import(`file://${ROOT}/extension/${UUID}/server.js`));
    const identity = await loadIdentity();

    check('nothing live: hidden', indicator.visible, false);
    await shot('00-hint-notification', 'full');
    check('the hint is shown once', settings.get_boolean('pair-hint-shown'), true);
    // Nobody is there to let the banner time out; it would cover the windows in later boards.
    ext.stateObj._notificationSource?.destroy();

    manager.openExtensionPrefs(UUID, '', {});
    await sleep(5000);
    await shot('20-prefs-first-time', 'full');

    // Default: three activities on the S25.
    const s25 = await phone('Breno\'s S25 Ultra', identity);
    await s25.send([timer(), food(), maps()]);
    check('visible with items', indicator.visible, true);
    check('each: three segments in one strip', indicator._segments.length, 3);
    const chip = key => indicator._segments.find(c => c.item.key === key).valueText;
    check('same start: the latest posted first', indicator._segments.map(c => c.item.key), ['maps', 'food', 'clock']);
    const first = chip('clock');
    await sleep(1100);
    check('the timer ticks', chip('clock') !== first && /^0\d:\d\d$/.test(chip('clock')), true);
    check('short text and progress values', [chip('maps'), chip('food')], ['350 m', '50%']);
    check('phone listed for the preferences', settings.get_strv('connected'), ['Breno\'s S25 Ultra']);
    check('the bar paints each glyph in its text colour', indicator._segments.map(tinted), [true, true, true]);
    await shot('01-bar-each');
    settings.set_string('bar-icons', 'original');
    await sleep(300);
    check("original: the apps' own icons, untinted", indicator._segments.map(c => Boolean(c._icon.gicon) && !c._icon.get_effect('nixie-tint')), [true, true, true]);
    await shot('14-bar-original');
    settings.set_string('bar-icons', 'simple');
    await sleep(300);
    check('simple again: tinted glyphs', indicator._segments.map(tinted), [true, true, true]);
    await shot('21-prefs-phone-connected', 'full');

    indicator.menu.open(false);
    await shot('02-menu', 'menu');
    // An update while the menu is open changes the row in place: same row, same order.
    const rowBefore = indicator._cards.get('food').actor;
    const iconsBefore = new Map(indicator._segments.map(c => [c.item.key, c._icon]));
    await s25.send([timer(), food('Pedido saiu para entrega'), maps()]);
    check('update in place', indicator._cards.get('food').actor === rowBefore, true);
    check('the bar keeps its icons on an update (no blink)', indicator._segments.map(c => c._icon === iconsBefore.get(c.item.key)), [true, true, true]);
    check('order is by start, not by update', [...indicator._list.get_children()].map(a => a === rowBefore), [false, true, false]);
    check('the timer ticks in the menu too', /^0\d:\d\d$/.test(indicator._cards.get('clock').valueText), true);
    check('menu stays open', indicator.menu.isOpen, true);
    indicator.menu.close(false);

    settings.set_string('mode', 'newest');
    await sleep(300);
    check('newest: one segment and +2', [indicator._segments.length, indicator._tail.text, indicator._tail.visible], [1, '+2', true]);
    await shot('03-bar-newest');
    settings.set_string('mode', 'count');
    await sleep(300);
    check('count: icon and 3 in dots', indicator._count.text, '3');
    await shot('04-bar-count');
    settings.set_string('mode', 'each');

    // Many: eight activities.
    const many = [timer(), food(), maps(), ...extra()];
    await s25.send(many);
    check('each: three segments and +5', [indicator._segments.length, indicator._tail.text], [3, '+5']);
    await shot('05-bar-many');
    indicator.menu.open(false);
    await shot('06-menu-many', 'menu');
    indicator.menu.close(false);

    // Long text, alone.
    const long = {key: 'long', app: 'iFood Restaurantes e Mercados', icon: icon('food'), glyph: glyph('food'),
        title: 'Pedido a caminho · Nonna Maria Cucina Italiana & Pizzeria Forno a Lenha',
        short: 'Chega em 12 min', text: 'Seu pedido saiu do restaurante às 22:31 com o entregador Maria Fernanda de Albuquerque Santos, '.repeat(3),
        progress: {value: 3, max: 4}};
    await s25.send([long]);
    check('one item: no +N', [indicator._segments.length, indicator._tail.visible], [1, false]);
    await shot('07-bar-one-long');
    indicator.menu.open(false);
    await shot('08-menu-long', 'menu');
    indicator.menu.close(false);

    // Missing fields, a broken icon, a paused timer, progress without a percentage, an ended countdown.
    await s25.send([
        {key: 'bare', app: 'Some App'},
        {key: 'broken', app: 'Broken Icon', icon: 'AAAA', title: 'Icon that isn\'t a PNG'},
        {key: 'paused', app: 'Clock', icon: icon('clock'), glyph: glyph('clock'), title: 'Timer', text: '5 m / Paused'},
        {key: 'ride', app: 'Uber', icon: icon('ride'), glyph: glyph('ride'), title: 'Procurando motorista', progress: {indeterminate: true}},
        {key: 'ended', app: 'Clock', icon: icon('clock'), glyph: glyph('clock'), title: 'Timer', text: '1 m / 22:30', chrono: {base: now() - 4000, down: true}},
    ]);
    check('ended countdown waits at zero', indicator._cards.get('ended').valueText, '00:00');
    check('no title: the app name', indicator._cards.get('bare').title, 'Some App');
    check('no glyph: the phone icon in the bar', indicator._segments.filter(c => !c.item.glyph).map(c => c._icon.icon_name), ['phone-symbolic', 'phone-symbolic']);
    indicator.menu.open(false);
    await shot('09-menu-edge-cases', 'menu');
    indicator.menu.close(false);

    const iface = new Gio.Settings({schema_id: 'org.gnome.desktop.interface'});
    iface.set_string('color-scheme', 'prefer-light');
    await sleep(800);
    await s25.send([timer(), food(), maps()]);
    indicator.menu.open(false);
    check('light Shell: the strip and the cards follow it', [indicator.has_style_class_name('nixie-light'), indicator.menu.box.has_style_class_name('nixie-light')], [true, true]);
    await shot('12-menu-light', 'menu');
    indicator.menu.close(false);
    await shot('13-bar-light');
    check('light bar: the glyphs follow its dark text', indicator._segments.map(tinted), [true, true, true]);
    settings.set_string('bar-icons', 'original');
    await sleep(300);
    await shot('15-bar-original-light');
    settings.set_string('bar-icons', 'simple');
    await sleep(300);
    indicator.menu.open(false);
    indicator.menu.close(false);
    iface.set_string('color-scheme', 'default');
    await sleep(800);

    // Two phones: the phone's name shows in each row.
    const tab = await phone('Galaxy Tab S9+ do escritório da Maria Fernanda', identity);
    await s25.send([timer(), food()]);
    await tab.send([{key: 'tab-files', app: 'Chrome', icon: icon('files'), glyph: glyph('files'), title: 'fotos-viagem-2026.zip',
        text: '640 MB de 1,2 GB', progress: {value: 53, max: 100}}]);
    check('two phones listed', settings.get_strv('connected').length, 2);
    indicator.menu.open(false);
    await shot('10-menu-two-phones', 'menu');
    indicator.menu.close(false);
    await shot('22-prefs-two-phones', 'full');

    // The phones leave: everything goes, and the indicator hides.
    tab.close();
    s25.close();
    await sleep(800);
    check('phones gone: hidden', indicator.visible, false);
    check('phones gone: none listed', settings.get_strv('connected'), []);
    await shot('11-bar-empty');

    settings.set_string('status', 'off');
    await shot('23-prefs-off', 'full');
    settings.set_string('status', 'Nixie isn\'t running: port 51776 is in use by another program');
    await shot('24-prefs-port-in-use', 'full');
    settings.set_string('status', '');

    // Returning: a phone has connected before, so the QR code starts folded.
    for (const actor of global.get_window_actors()) {
        if (actor.meta_window.get_wm_class()?.includes('Extensions'))
            actor.meta_window.delete(global.get_current_time());
    }
    await sleep(1500);
    manager.openExtensionPrefs(UUID, '', {});
    await sleep(4000);
    await shot('25-prefs-returning', 'full');

    say(failures ? `${failures} FAILED` : 'all checks passed');
}

export const METRICS = {};
export async function run() {
    try {
        await main();
    } catch (e) {
        logError(e, 'SHOTS failed');
    }
}
