import Clutter from 'gi://Clutter';
import Gio from 'gi://Gio';
import GLib from 'gi://GLib';
import Meta from 'gi://Meta';
import St from 'gi://St';

import {Extension} from 'resource:///org/gnome/shell/extensions/extension.js';
import * as Main from 'resource:///org/gnome/shell/ui/main.js';
import * as PanelMenu from 'resource:///org/gnome/shell/ui/panelMenu.js';

const SERVICE = 'org.shimeji.GnomeOverlay';
const PATH = '/org/shimeji/GnomeOverlay';
const API = `<node><interface name="${SERVICE}">
  <method name="Register">
    <arg type="s" direction="in" name="title"/>
    <arg type="i" direction="in" name="x"/>
    <arg type="i" direction="in" name="y"/>
    <arg type="i" direction="in" name="width"/>
    <arg type="i" direction="in" name="height"/>
    <arg type="i" direction="out" name="workX"/>
    <arg type="i" direction="out" name="workY"/>
    <arg type="i" direction="out" name="workWidth"/>
    <arg type="i" direction="out" name="workHeight"/>
  </method>
  <method name="SetKeyboard">
    <arg type="s" direction="in" name="title"/>
    <arg type="b" direction="in" name="enabled"/>
  </method>
  <method name="Unregister"><arg type="s" direction="in" name="title"/></method>
  <signal name="OpenControls"/>
  <signal name="MenuEscape"/>
  <signal name="WorkArea">
    <arg type="s"/><arg type="i"/><arg type="i"/><arg type="i"/><arg type="i"/>
  </signal>
</interface></node>`;

export default class ShimejiOverlay extends Extension {
    enable() {
        this._clients = new Map();
        this._bus = Gio.DBus.session;
        this._dbus = Gio.DBusExportedObject.wrapJSObject(API, this);
        this._dbus.export(this._bus, PATH);
        this._owner = Gio.bus_own_name_on_connection(this._bus, SERVICE,
            Gio.BusNameOwnerFlags.DO_NOT_QUEUE, null, null);
        this._created = global.display.connect('window-created', (_display, window) =>
            this._watchWindow(window));
        this._mapped = global.window_manager.connect('map', (_manager, actor) =>
            this._watchWindow(actor.meta_window));
        this._workareas = global.display.connect('workareas-changed', () => this._refreshWorkAreas());
        this._key = global.stage.connect('captured-event', (_stage, event) =>
            this._menuKey(event));

        // Scan existing windows for any Shimeji overlays that started before
        // the extension was enabled (startup race avoidance).
        for (const actor of global.get_window_actors()) {
            this._watchWindow(actor.meta_window);
        }

        this._button = new PanelMenu.Button(0.5, 'Shimeji');
        this._button.add_child(new St.Icon({
            icon_name: 'applications-games-symbolic',
            style_class: 'system-status-icon',
        }));
        this._button.menu.addAction('Shimeji controls', () => {
            for (const name of this._clients.keys())
                this._bus.emit_signal(name, PATH, SERVICE, 'OpenControls', null);
        });
        Main.panel.addToStatusArea(this.uuid, this._button);
        this._button.hide();
    }

    disable() {
        global.display.disconnect(this._created);
        global.window_manager.disconnect(this._mapped);
        global.display.disconnect(this._workareas);
        global.stage.disconnect(this._key);
        for (const [name, client] of this._clients)
            this._removeClient(name, client, true);
        this._button.destroy();
        this._dbus.unexport();
        Gio.bus_unown_name(this._owner);
        this._dbus = null;
        this._bus = null;
    }

    RegisterAsync([title, x, y, width, height], invocation) {
        const monitor = {x, y, width, height};
        const workArea = this._workArea(monitor);
        if (!/^Shimeji overlay [a-f0-9]{32}$/.test(title) || !workArea) {
            invocation.return_dbus_error(`${SERVICE}.InvalidOverlay`, 'Expected a Shimeji window and an active monitor');
            return;
        }

        const name = invocation.get_sender();
        let client = this._clients.get(name);
        if (!client) {
            let pid;
            try {
                [pid] = this._bus.call_sync('org.freedesktop.DBus', '/org/freedesktop/DBus',
                    'org.freedesktop.DBus', 'GetConnectionUnixProcessID', new GLib.Variant('(s)', [name]),
                    new GLib.VariantType('(u)'), Gio.DBusCallFlags.NONE, 1000, null).deepUnpack();
            } catch (error) {
                invocation.return_dbus_error(`${SERVICE}.UnknownClient`, error.message);
                return;
            }
            client = {pid, overlays: new Map(), watch: 0};
            client.watch = Gio.bus_watch_name_on_connection(this._bus, name,
                Gio.BusNameWatcherFlags.NONE, null, () => this._removeClient(name, client, true));
            this._clients.set(name, client);
        }
        let overlay = client.overlays.get(title);
        if (!overlay) {
            if (client.overlays.size >= 32) {
                invocation.return_dbus_error(`${SERVICE}.TooManyOverlays`, 'Too many Shimeji windows');
                return;
            }
            overlay = {title, monitor, workArea, window: null, keyboard: false, signals: []};
            client.overlays.set(title, overlay);
        } else {
            overlay.title = title;
            overlay.monitor = monitor;
            overlay.workArea = workArea;
            this._place(overlay);
        }

        // The overlay window may already have been created before Register
        // (or mapped before the extension was enabled). Attach it now if so.
        if (!overlay.window)
            this._findWindow(client, overlay);

        this._button.show();
        invocation.return_value(new GLib.Variant('(iiii)', workArea));
    }

    SetKeyboardAsync([title, enabled], invocation) {
        const overlay = this._clients.get(invocation.get_sender())?.overlays.get(title);
        if (overlay)
            overlay.keyboard = enabled;
        invocation.return_value(null);
    }

    UnregisterAsync([title], invocation) {
        const name = invocation.get_sender();
        const client = this._clients.get(name);
        const overlay = client?.overlays.get(title);
        if (overlay) {
            this._removeOverlay(overlay, false);
            client.overlays.delete(title);
            if (client.overlays.size === 0)
                this._removeClient(name, client, false);
        }
        invocation.return_value(null);
    }

    _watchWindow(window) {
        if (!window || window.get_client_type() !== Meta.WindowClientType.WAYLAND)
            return;
        const pid = window.get_pid();
        for (const client of this._clients.values()) {
            if (pid !== client.pid)
                continue;
            const overlay = client.overlays.get(window.get_title());
            if (overlay && !overlay.window) {
                this._attach(overlay, window);
                return;
            }
        }
    }

    _findWindow(client, overlay) {
        for (const actor of global.get_window_actors()) {
            const window = actor.meta_window;
            if (!window || window.get_client_type() !== Meta.WindowClientType.WAYLAND)
                continue;
            if (window.get_pid() === client.pid && window.get_title() === overlay.title) {
                this._attach(overlay, window);
                return;
            }
        }
    }

    _attach(overlay, window) {
        overlay.window = window;
        overlay.signals.push(window.connect('shown', () => this._place(overlay)));
        overlay.signals.push(window.connect('unmanaged', () => this._removeOverlay(overlay, false)));
        window.set_type(Meta.WindowType.DOCK);
        window.hide_from_window_list();
        window.stick();
        this._place(overlay);
    }

    _workArea(bounds) {
        const monitor = Main.layoutManager.monitors.find(m =>
            ['x', 'y', 'width', 'height'].every(key => bounds[key] === m[key]));
        if (!monitor)
            return null;
        const {x, y, width, height} = Main.layoutManager.getWorkAreaForMonitor(monitor.index);
        return [x, y, width, height];
    }

    _refreshWorkAreas() {
        for (const [name, client] of this._clients) {
            for (const [title, overlay] of client.overlays) {
                const area = this._workArea(overlay.monitor);
                if (!area || area.every((value, i) => value === overlay.workArea[i]))
                    continue;
                overlay.workArea = area;
                this._place(overlay);
                this._bus.emit_signal(name, PATH, SERVICE, 'WorkArea',
                    new GLib.Variant('(siiii)', [title, ...area]));
            }
        }
    }

    _place({window, workArea}) {
        if (window && workArea) {
            window.move_resize_frame(false, workArea[0], workArea[1],
                workArea[2], workArea[3]);
        }
    }

    _menuKey(event) {
        if (event.type() !== Clutter.EventType.KEY_PRESS || event.get_key_symbol() !== Clutter.KEY_Escape)
            return Clutter.EVENT_PROPAGATE;
        for (const [name, client] of this._clients) {
            if ([...client.overlays.values()].some(overlay => overlay.keyboard)) {
                this._bus.emit_signal(name, PATH, SERVICE, 'MenuEscape', null);
                return Clutter.EVENT_STOP;
            }
        }
        return Clutter.EVENT_PROPAGATE;
    }

    _removeOverlay(overlay, close) {
        const window = overlay.window;
        if (!window)
            return;
        for (const id of overlay.signals)
            window.disconnect(id);
        overlay.signals = [];
        overlay.window = null;
        if (close)
            window.delete(global.get_current_time());
    }

    _removeClient(name, client, close) {
        Gio.bus_unwatch_name(client.watch);
        this._clients.delete(name);
        for (const overlay of client.overlays.values())
            this._removeOverlay(overlay, close);
        if (this._clients.size === 0)
            this._button.hide();
    }
}
