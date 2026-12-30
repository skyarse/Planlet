/*
 * Copyright © 2026 Planlet Contributors
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU General Public
 * License as published by the Free Software Foundation; either
 * version 3 of the License, or (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 * General Public License for more details.
 *
 * You should have received a copy of the GNU General Public
 * License along with this program; if not, write to the
 * Free Software Foundation, Inc., 51 Franklin Street, Fifth Floor,
 * Boston, MA 02110-1301 USA
 */

public class Services.MediaPlayer : GLib.Object {
    public static Gee.ArrayList<GLib.AppInfo> available () {
        var players = new Gee.ArrayList<GLib.AppInfo> ();
        var seen = new Gee.HashSet<string> ();
        string[] types = { "video/x-matroska", "video/mp4", "video/webm", "video/x-msvideo", "video/mpeg" };
        foreach (var type in types) {
            foreach (var app in GLib.AppInfo.get_all_for_type (type)) {
                string? id = app.get_id ();
                if (id != null && id != "" && app.should_show () && seen.add (id)) {
                    players.add (app);
                }
            }
        }
        players.sort ((a, b) => a.get_display_name ().collate (b.get_display_name ()));
        return players;
    }

    public static string preferred_id (string mode, string last, bool ask_once) {
        if (ask_once) {
            return "";
        }
        if (mode == "last") {
            return last;
        }
        return mode.has_prefix ("app:") ? mode.substring (4) : "";
    }

    private static async void open_system (Gtk.Window? parent, GLib.File file, bool ask) throws GLib.Error {
        var launcher = new Gtk.FileLauncher (file) {
            always_ask = ask
        };
        yield launcher.launch (parent, null);
    }

    public static async void open (Gtk.Window? parent, GLib.File file, bool ask_once) throws GLib.Error {
        var settings = Services.Settings.get_default ().settings;
        string mode = settings.get_string ("media-player");
        if (!ask_once && mode == "system") {
            yield open_system (parent, file, false);
            return;
        }

        // A sandbox may only expose the desktop portal, without any host app IDs.
        var players = available ();
        if (players.size == 0) {
            yield open_system (parent, file, true);
            return;
        }

        string last = settings.get_string ("media-last-player");
        string preferred = preferred_id (mode, last, ask_once);
        GLib.AppInfo? player = null;
        foreach (var app in players) {
            if (app.get_id () == preferred) {
                player = app;
                break;
            }
        }
        if (player == null) {
            var names = new Gtk.StringList (null);
            uint selected = 0;
            foreach (var app in players) {
                if (app.get_id () == last) {
                    selected = names.get_n_items ();
                }
                names.append (app.get_display_name ());
            }
            var choice = new Adw.ComboRow () {
                title = _("Video player"),
                model = names,
                selected = selected
            };
            var group = new Adw.PreferencesGroup ();
            group.add (choice);
            var dialog = new Adw.AlertDialog (_("Choose a player"), file.get_basename ()) {
                extra_child = group,
                close_response = "cancel",
                default_response = "play"
            };
            dialog.add_response ("cancel", _("Cancel"));
            dialog.add_response ("other", _("Other…"));
            dialog.add_response ("play", _("Play"));
            dialog.set_response_appearance ("play", Adw.ResponseAppearance.SUGGESTED);
            string response = yield dialog.choose (parent, null);
            if (response == "other") {
                yield open_system (parent, file, true);
                return;
            }
            if (response != "play" || choice.selected >= players.size) {
                return;
            }
            player = players[(int) choice.selected];
        }

        var uris = new GLib.List<string> ();
        uris.append (file.get_uri ());
        var context = parent != null ? parent.get_display ().get_app_launch_context () : null;
        if (yield player.launch_uris_async (uris, context, null)) {
            if (!ask_once && (mode == "ask" || mode == "last")) {
                settings.set_string ("media-last-player", player.get_id ());
            }
        }
    }
}
