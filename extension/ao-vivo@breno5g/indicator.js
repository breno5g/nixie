import Atk from 'gi://Atk';
import Clutter from 'gi://Clutter';
import Gio from 'gi://Gio';
import GLib from 'gi://GLib';
import GObject from 'gi://GObject';
import Pango from 'gi://Pango';
import St from 'gi://St';
import * as PanelMenu from 'resource:///org/gnome/shell/ui/panelMenu.js';
import {BarLevel} from 'resource:///org/gnome/shell/ui/barLevel.js';
import {barValue, inBar, percent, spoken, ticks, timerText} from './format.js';

const VERTICAL = Clutter.Orientation.VERTICAL;
const FALLBACK_ICON = 'phone-symbolic';
const PNG = [0x89, 0x50, 0x4e, 0x47];

/** Decoded app icons, by the base64 the phone sent; a broken one gets the phone icon instead. */
const icons = new Map();
function iconFor(item) {
    if (!item.icon)
        return null;
    if (!icons.has(item.icon)) {
        let gicon = null;
        try {
            const bytes = GLib.base64_decode(item.icon);
            if (PNG.every((b, i) => bytes[i] === b))
                gicon = Gio.BytesIcon.new(new GLib.Bytes(bytes));
        } catch {
            // Not base64 after all: the fallback icon it is.
        }
        icons.set(item.icon, gicon);
    }
    return icons.get(item.icon);
}

/** The app's icon, or the symbolic phone icon a bit smaller, so it doesn't outweigh the colour icons beside it. */
function appIcon(item, size, styleClass = '') {
    const gicon = iconFor(item);
    return gicon
        ? new St.Icon({gicon, icon_size: size, style_class: styleClass})
        : new St.Icon({icon_name: FALLBACK_ICON, icon_size: Math.round(size * 0.75), style_class: styleClass});
}

function label(text, styleClass, {lines = 1} = {}) {
    const l = new St.Label({text, style_class: styleClass, y_align: Clutter.ActorAlign.CENTER});
    l.clutter_text.ellipsize = Pango.EllipsizeMode.END;
    // Wrapped and ellipsized, Pango ends the text with "…" at the height the theme allows (max-height in CSS).
    if (lines > 1) {
        l.clutter_text.line_wrap = true;
        l.clutter_text.line_wrap_mode = Pango.WrapMode.WORD_CHAR;
    }
    return l;
}

/** One live item in the top bar: app icon and its short value. */
class Chip {
    constructor(item) {
        this.actor = new St.BoxLayout({style_class: 'ao-vivo-chip'});
        this._value = label('', 'ao-vivo-value');
        this.actor.add_child(this._value);
        this.update(item);
    }

    /** A new icon only when the app's icon changed: a fresh St.Icon is blank until it loads, which reads as a blink. */
    update(item) {
        if (this.item?.icon !== item.icon || !this._icon) {
            this._icon?.destroy();
            this._icon = appIcon(item, 16, 'ao-vivo-chip-icon');
            this.actor.insert_child_at_index(this._icon, 0);
        }
        this.item = item;
    }

    tick(now) {
        this._value.text = barValue(this.item, now);
    }
}

/** One live item in the menu: icon, app (and phone, when there are two), time, title, text, progress. */
class Row {
    constructor() {
        this.actor = new St.BoxLayout({style_class: 'popup-menu-item ao-vivo-row', accessible_role: Atk.Role.LIST_ITEM});
        this._iconBin = new St.Bin({style_class: 'ao-vivo-row-icon', y_align: Clutter.ActorAlign.START,
            x_align: Clutter.ActorAlign.CENTER});
        this.actor.add_child(this._iconBin);

        const body = new St.BoxLayout({orientation: VERTICAL, x_expand: true, style_class: 'ao-vivo-row-body'});
        const header = new St.BoxLayout();
        this._source = label('', 'ao-vivo-source');
        this._source.x_expand = true;
        this._source.opacity = 178;
        this._time = label('', 'ao-vivo-time');
        header.add_child(this._source);
        header.add_child(this._time);
        this._title = label('', 'ao-vivo-title');
        this._text = label('', 'ao-vivo-text', {lines: 2});
        this._bar = new BarLevel({style_class: 'slider ao-vivo-progress', x_expand: true});
        for (const child of [header, this._title, this._text, this._bar])
            body.add_child(child);
        this.actor.add_child(body);
    }

    update(item, showDevice) {
        if (this.item?.icon !== item.icon || !this._iconBin.child) {
            this._iconBin.child?.destroy();
            this._iconBin.child = appIcon(item, 32);
        }
        this.item = item;
        this._source.text = showDevice ? `${item.app} · ${item.device}` : item.app;
        this._title.text = item.title || item.app;
        this._title.visible = Boolean(item.title);
        this._text.text = item.text;
        this._text.visible = Boolean(item.text);
        const pct = percent(item.progress);
        this._bar.visible = pct !== null;
        if (pct !== null)
            this._bar.value = pct / 100;
    }

    tick(now) {
        // Without a timer, the corner shows the progress the bar would show; nothing at all otherwise.
        const pct = percent(this.item.progress);
        this._time.text = this.item.chrono ? timerText(this.item.chrono, now) : pct !== null ? `${pct}%` : '';
        this.actor.accessible_name = spoken(this.item, now);
    }
}

/**
 * The top-bar button: hidden while nothing is live. It never opens or blinks by itself;
 * an update only changes text in place, and timers tick once a second.
 */
export const LiveIndicator = GObject.registerClass(
class LiveIndicator extends PanelMenu.Button {
    _init(settings) {
        super._init(0.5, 'Ao Vivo');
        this._settings = settings;
        this._items = [];
        this._chips = [];
        this._rows = new Map();
        this._tickId = 0;

        this._box = new St.BoxLayout({style_class: 'ao-vivo-bar'});
        this.add_child(this._box);

        this._list = new St.BoxLayout({orientation: VERTICAL, style_class: 'ao-vivo-list'});
        this._scroll = new St.ScrollView({
            child: this._list,
            style_class: 'ao-vivo-scroll',
            hscrollbar_policy: St.PolicyType.NEVER,
            vscrollbar_policy: St.PolicyType.AUTOMATIC,
        });
        this.menu.box.add_child(this._scroll);

        this.visible = false;
        settings.connectObject('changed::mode', () => this._renderBar(), this);
    }

    setItems(items) {
        this._items = items;
        this.visible = items.length > 0;
        if (!this.visible)
            this.menu.close();
        this._renderBar();
        this._renderRows();
        this._tick();
    }

    /** Rebuilt only when the mode or the items with a chip change; phones re-send every second, and a rebuild blinks. */
    _renderBar() {
        const mode = this._settings.get_string('mode');
        const {shown, more} = inBar(this._items, mode);
        const layout = [mode, ...shown.map(item => item.key)].join('\n');
        if (layout !== this._layout) {
            this._layout = layout;
            this._box.destroy_all_children();
            this._box.style_class = mode === 'count' ? 'ao-vivo-bar ao-vivo-counted' : 'ao-vivo-bar';
            this._chips = shown.map(item => new Chip(item));
            for (const chip of this._chips)
                this._box.add_child(chip.actor);
            if (mode === 'count')
                this._box.add_child(new St.Icon({icon_name: FALLBACK_ICON, style_class: 'system-status-icon'}));
            this._tail = label('', mode === 'count' ? 'ao-vivo-count' : 'ao-vivo-more');
            this._box.add_child(this._tail);
        }
        shown.forEach((item, i) => this._chips[i].update(item));
        this._tail.text = mode === 'count' ? String(this._items.length) : `+${more}`;
        this._tail.visible = mode === 'count' || more > 0;
        this._tick();
    }

    /** Rows are kept by key and updated in place, so an open menu doesn't jump or lose its scroll. */
    _renderRows() {
        const showDevice = new Set(this._items.map(item => item.device)).size > 1;
        const keys = new Set(this._items.map(item => item.key));
        for (const [key, row] of this._rows) {
            if (!keys.has(key)) {
                row.actor.destroy();
                this._rows.delete(key);
            }
        }
        this._items.forEach((item, index) => {
            let row = this._rows.get(item.key);
            if (!row) {
                row = new Row();
                this._rows.set(item.key, row);
                this._list.insert_child_at_index(row.actor, index);
            }
            row.update(item, showDevice);
        });
    }

    /** Refreshes every value that depends on the clock, then waits for the next whole second if a timer needs it. */
    _tick() {
        const now = Date.now();
        for (const chip of this._chips)
            chip.tick(now);
        for (const row of this._rows.values())
            row.tick(now);
        this.accessible_name = ['Live activities', ...this._items.map(item => spoken(item, now))].join('; ');

        if (this._tickId)
            GLib.source_remove(this._tickId);
        this._tickId = 0;
        if (ticks(this._items)) {
            this._tickId = GLib.timeout_add(GLib.PRIORITY_DEFAULT, 1000 - now % 1000 + 5, () => {
                this._tickId = 0;
                this._tick();
                return GLib.SOURCE_REMOVE;
            });
        }
    }

    destroy() {
        if (this._tickId)
            GLib.source_remove(this._tickId);
        this._tickId = 0;
        super.destroy();
    }
});
