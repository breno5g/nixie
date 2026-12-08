import Adw from 'gi://Adw';
import Gdk from 'gi://Gdk';
import Gio from 'gi://Gio';
import GLib from 'gi://GLib';
import Gtk from 'gi://Gtk';
import {ExtensionPreferences} from 'resource:///org/gnome/Shell/Extensions/js/extensions/prefs.js';
import {MODES} from './format.js';
import {loadIdentity, localAddresses, pairingLink, resetToken} from './pairing.js';
import {PORT} from './protocol.js';

Gio._promisify(Gio.Subprocess.prototype, 'communicate_async');

const MODE_NAMES = ['Each activity', 'Newest activity', 'Icon and count'];
const ICON_STYLES = ['simple', 'original'];
const ICON_STYLE_NAMES = ['Simplified', 'Original'];
const QR_SIZE = 220;

/** The QR code for `link` as a texture, drawn by qrencode. */
async function qrTexture(link) {
    const proc = Gio.Subprocess.new(['qrencode', '-t', 'PNG', '-s', '8', '-m', '2', '-o', '-', link],
        Gio.SubprocessFlags.STDOUT_PIPE | Gio.SubprocessFlags.STDERR_PIPE);
    const [stdout] = await proc.communicate_async(null, null);
    if (!proc.get_successful())
        throw new Error('qrencode failed');
    return Gdk.Texture.new_from_bytes(stdout);
}

export default class NixiePreferences extends ExtensionPreferences {
    fillPreferencesWindow(window) {
        const settings = this.getSettings();
        window.set_default_size(560, 820);
        const page = new Adw.PreferencesPage();
        window.add(page);

        // Shown when the extension is off or couldn't start: phones can't connect then.
        const banner = new Adw.Banner({use_markup: false});
        page.banner = banner;
        const showStatus = () => {
            const status = settings.get_string('status');
            banner.title = status === 'off' ? 'Nixie is turned off. Turn it on in Extensions to connect phones.' : status;
            banner.revealed = status !== '';
        };

        // Top bar
        const topBar = new Adw.PreferencesGroup({title: 'Top Bar'});
        const mode = new Adw.ComboRow({title: 'Show', model: Gtk.StringList.new(MODE_NAMES)});
        mode.selected = Math.max(0, MODES.indexOf(settings.get_string('mode')));
        mode.connect('notify::selected', () => settings.set_string('mode', MODES[mode.selected]));
        topBar.add(mode);
        // Simplified match GNOME's top bar; the apps' own colours suit hosts whose trays are in colour.
        const icons = new Adw.ComboRow({title: 'App Icons', subtitle: 'Simplified ones match the other icons in the top bar',
            model: Gtk.StringList.new(ICON_STYLE_NAMES)});
        icons.selected = Math.max(0, ICON_STYLES.indexOf(settings.get_string('bar-icons')));
        icons.connect('notify::selected', () => settings.set_string('bar-icons', ICON_STYLES[icons.selected]));
        topBar.add(icons);
        page.add(topBar);

        // Phones connected now (the extension writes them to the settings)
        const phones = new Adw.PreferencesGroup({title: 'Phones'});
        page.add(phones);
        let phoneRows = [];
        const showPhones = () => {
            phoneRows.forEach(row => phones.remove(row));
            const names = settings.get_strv('connected');
            phoneRows = names.map(name => {
                const row = new Adw.ActionRow({title: GLib.markup_escape_text(name, -1), subtitle: 'Connected'});
                row.add_prefix(new Gtk.Image({icon_name: 'phone-symbolic'}));
                return row;
            });
            phoneRows.forEach(row => phones.add(row));
            phones.description = names.length ? ''
                : settings.get_boolean('ever-connected') ? 'No phone connected' : 'No phone connected yet';
        };

        // Pairing: a QR code the phone's camera opens in the Nixie app
        const pairing = new Adw.PreferencesGroup({
            title: 'Pair a Phone',
            description: 'Scan with your phone\'s camera. The Nixie app must be installed.',
        });
        const expander = new Adw.ExpanderRow({title: 'Pairing QR Code', expanded: !settings.get_boolean('ever-connected')});
        const content = new Gtk.Box({
            orientation: Gtk.Orientation.VERTICAL, spacing: 12,
            margin_top: 18, margin_bottom: 18, margin_start: 18, margin_end: 18,
        });
        // The QR's place keeps its size whatever it shows: a spinner, the code, or why there's no code.
        const stack = new Gtk.Stack({width_request: QR_SIZE, height_request: QR_SIZE, halign: Gtk.Align.CENTER});
        const spinner = new Adw.Spinner({width_request: 32, height_request: 32, halign: Gtk.Align.CENTER, valign: Gtk.Align.CENTER});
        const picture = new Gtk.Picture({can_shrink: true, content_fit: Gtk.ContentFit.CONTAIN, alternative_text: 'Pairing QR code'});
        const problem = new Gtk.Label({wrap: true, justify: Gtk.Justification.CENTER, valign: Gtk.Align.CENTER, css_classes: ['dim-label']});
        stack.add_named(spinner, 'loading');
        stack.add_named(picture, 'qr');
        stack.add_named(problem, 'problem');
        const addresses = new Gtk.Label({css_classes: ['dim-label', 'caption'], halign: Gtk.Align.CENTER, selectable: true});
        const copy = new Gtk.Button({label: 'Copy Link', halign: Gtk.Align.CENTER, css_classes: ['pill']});
        const help = new Gtk.Label({
            label: `Phones connect to port ${PORT}. If a firewall is on, allow it.`,
            wrap: true, justify: Gtk.Justification.CENTER, css_classes: ['dim-label', 'caption'],
        });
        [stack, addresses, copy, help].forEach(w => content.append(w));
        const contentRow = new Adw.PreferencesRow({activatable: false, child: content});
        expander.add_row(contentRow);
        pairing.add(expander);
        page.add(pairing);

        let link = '';
        copy.connect('clicked', () => {
            Gdk.Display.get_default().get_clipboard().set(link);
            window.add_toast(new Adw.Toast({title: 'Link copied'}));
        });

        const showPairing = async () => {
            stack.visible_child_name = 'loading';
            copy.sensitive = false;
            addresses.label = '';
            try {
                const hosts = localAddresses();
                if (!hosts.length) {
                    problem.label = 'Connect to a network to pair a phone.';
                    stack.visible_child_name = 'problem';
                    return;
                }
                const identity = await loadIdentity();
                link = pairingLink(identity, hosts, PORT, GLib.get_host_name());
                addresses.label = `On ${hosts.join(', ')}`;
                copy.sensitive = true;
                if (!GLib.find_program_in_path('qrencode')) {
                    problem.label = 'Install qrencode to show a QR code, or copy the link to the phone.';
                    stack.visible_child_name = 'problem';
                    return;
                }
                picture.paintable = await qrTexture(link);
                stack.visible_child_name = 'qr';
            } catch (e) {
                problem.label = `Couldn't create the pairing key: ${e.message}`;
                stack.visible_child_name = 'problem';
            }
        };

        // Unpair all: a new token, so every phone has to scan the new code
        const danger = new Adw.PreferencesGroup();
        const unpair = new Adw.ButtonRow({title: 'Unpair All Phones'});
        unpair.add_css_class('destructive-action');
        unpair.connect('activated', () => {
            const dialog = new Adw.AlertDialog({
                heading: 'Unpair all phones?',
                body: 'They stop showing here until they scan the new code.',
                close_response: 'cancel',
                default_response: 'cancel',
            });
            dialog.add_response('cancel', 'Cancel');
            dialog.add_response('unpair', 'Unpair');
            dialog.set_response_appearance('unpair', Adw.ResponseAppearance.DESTRUCTIVE);
            dialog.connect('response', async (_d, response) => {
                if (response !== 'unpair')
                    return;
                try {
                    await resetToken();
                    settings.set_int('unpair-count', settings.get_int('unpair-count') + 1);
                    expander.expanded = true;
                    await showPairing();
                    window.add_toast(new Adw.Toast({title: 'All phones unpaired'}));
                } catch (e) {
                    window.add_toast(new Adw.Toast({title: `Couldn't unpair: ${e.message}`}));
                }
            });
            dialog.present(window);
        });
        danger.add(unpair);
        page.add(danger);

        settings.connect('changed::status', showStatus);
        settings.connect('changed::connected', showPhones);
        settings.connect('changed::mode', () => (mode.selected = Math.max(0, MODES.indexOf(settings.get_string('mode')))));
        settings.connect('changed::bar-icons', () => (icons.selected = Math.max(0, ICON_STYLES.indexOf(settings.get_string('bar-icons')))));
        showStatus();
        showPhones();
        showPairing();
    }
}
