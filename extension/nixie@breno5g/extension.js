import Gio from 'gi://Gio';
import GLib from 'gi://GLib';
import * as Main from 'resource:///org/gnome/shell/ui/main.js';
import * as MessageTray from 'resource:///org/gnome/shell/ui/messageTray.js';
import {Extension} from 'resource:///org/gnome/shell/extensions/extension.js';
import {LiveIndicator} from './indicator.js';
import {loadIdentity} from './pairing.js';
import {PORT} from './protocol.js';
import {Server} from './server.js';

// The headless screenshot tests run beside the real session, which may already hold the port.
const port = Number(GLib.getenv('NIXIE_PORT')) || PORT;

export default class Nixie extends Extension {
    enable() {
        this._settings = this.getSettings();
        this._indicator = new LiveIndicator(this._settings);
        Main.panel.addToStatusArea(this.uuid, this._indicator);
        this._settings.connectObject('changed::unpair-count', () => this._start(), this);
        this._start();
        this._hintPairing();
    }

    disable() {
        this._run = null;
        this._server?.stop();
        this._server = null;
        this._notificationSource?.destroy();
        this._notificationSource = null;
        this._indicator.destroy();
        this._indicator = null;
        this._settings.disconnectObject(this);
        this._settings.set_strv('connected', []);
        this._settings.set_string('status', 'off');
        this._settings = null;
    }

    /** (Re)starts the server with the current identity: at enable, and after Unpair All Phones made a new token. */
    _start() {
        this._server?.stop();
        this._server = null;
        const run = this._run = {};
        loadIdentity().then(identity => {
            if (this._run !== run)
                return; // disabled, or restarted again, while the identity was loading
            const server = new Server({...identity, name: GLib.get_host_name(), onChange: () => this._changed(server)});
            server.start(port);
            this._server = server;
            this._settings.set_string('status', '');
        }).catch(e => {
            if (this._run !== run)
                return;
            const why = e.matches?.(Gio.IOErrorEnum, Gio.IOErrorEnum.ADDRESS_IN_USE)
                ? `port ${port} is in use by another program` : e.message;
            this._settings.set_string('status', `Nixie isn't running: ${why}`);
            console.error(`Nixie: can't start: ${e.message}`);
        });
    }

    _changed(server) {
        if (server !== this._server && this._server)
            return; // a stopped server closing its connections
        this._indicator.setItems(server.items);
        const devices = server.devices;
        if (JSON.stringify(devices) !== JSON.stringify(this._settings.get_strv('connected')))
            this._settings.set_strv('connected', devices);
        if (devices.length && !this._settings.get_boolean('ever-connected'))
            this._settings.set_boolean('ever-connected', true);
    }

    /** Once, before any phone has connected: say where pairing is. */
    _hintPairing() {
        if (this._settings.get_boolean('ever-connected') || this._settings.get_boolean('pair-hint-shown'))
            return;
        this._settings.set_boolean('pair-hint-shown', true);
        this._notificationSource = new MessageTray.Source({
            title: 'Nixie',
            icon: Gio.icon_new_for_string(`${this.path}/icons/nixie-symbolic.svg`),
        });
        this._notificationSource.connect('destroy', () => (this._notificationSource = null));
        Main.messageTray.add(this._notificationSource);
        const notification = new MessageTray.Notification({
            source: this._notificationSource,
            title: 'Pair your phone',
            body: 'Your phone\'s live activities will show in the top bar.',
        });
        notification.addAction('Open Settings', () => this.openPreferences());
        this._notificationSource.addNotification(notification);
    }
}
