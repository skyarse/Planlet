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

public class Dialogs.Preferences.Pages.MediaFinder : Dialogs.Preferences.Pages.BasePage {
    private Adw.SwitchRow enabled_row;
    private Adw.ComboRow project_row;
    private Adw.ComboRow player_row;
    private Adw.SwitchRow sortbox_row;
    private Adw.PreferencesGroup sortbox_group;
    private Adw.PreferencesGroup local_folders_group;
    private Adw.EntryRow add_local_folder_entry;
    private Gee.ArrayList<Adw.ActionRow> local_folder_rows = new Gee.ArrayList<Adw.ActionRow> ();
    private Adw.EntryRow url_entry;
    private Adw.PasswordEntryRow api_key_entry;
    private Adw.EntryRow root_path_entry;
    private Adw.ActionRow status_row;
    private Gtk.Button refresh_button;
    private Adw.PreferencesGroup connection_group;
    private Adw.PreferencesGroup status_group;

    private Gee.ArrayList<string> project_ids = new Gee.ArrayList<string> ();
    private bool initializing = true;
    private bool cleaned_up = false;

    public MediaFinder (Adw.PreferencesDialog preferences_dialog) {
        Object (
            preferences_dialog: preferences_dialog,
            title: _("Media Finder")
        );
    }

    ~MediaFinder () {
        debug ("Destroying - Dialogs.Preferences.Pages.MediaFinder\n");
    }

    construct {
        var gsettings = Services.Settings.get_default ().settings;
        var finder = Services.MediaFinderService.get_default ();
        bool in_flatpak = GLib.FileUtils.test ("/.flatpak-info", GLib.FileTest.EXISTS);

        var description_label = new Gtk.Label (
            _("Open local episodes, Sortbox downloads, or online links directly from tasks. Each source works independently.")
        ) {
            wrap = true,
            xalign = 0,
            css_classes = { "dimmed", "caption" }
        };

        // General group
        enabled_row = new Adw.SwitchRow () {
            title = _("Enable Media Finder"),
            subtitle = _("Show Play, Open Folder, and Browser buttons on matched tasks"),
            active = gsettings.get_boolean ("media-finder-enabled")
        };

        var projects_model = new Gtk.StringList (null);
        projects_model.append (_("All Projects"));
        project_ids.add ("");

        string saved_project_id = gsettings.get_string ("media-finder-project-id");
        uint selected_project_idx = 0;

        foreach (Objects.Source source in Services.Store.instance ().sources) {
            foreach (Objects.Project project in Services.Store.instance ().get_projects_by_source (source.id)) {
                if (project.is_archived || project.is_deleted) {
                    continue;
                }
                project_ids.add (project.id);
                projects_model.append (project.name);
                if (project.id == saved_project_id) {
                    selected_project_idx = (uint) (project_ids.size - 1);
                }
            }
        }

        project_row = new Adw.ComboRow () {
            title = _("Target Project"),
            subtitle = _("Limit media buttons to a specific list or show them everywhere"),
            model = projects_model,
            selected = selected_project_idx
        };

        var general_group = new Adw.PreferencesGroup ();
        general_group.add (enabled_row);
        general_group.add (project_row);

        var names = new Gtk.StringList (null);
        var modes = new Gee.ArrayList<string> ();
        names.append (_("Always ask"));
        modes.add ("ask");
        names.append (_("System default"));
        modes.add ("system");
        var players = Services.MediaPlayer.available ();
        if (players.size > 0) {
            names.append (_("Remember the last player"));
            modes.add ("last");
            foreach (var app in players) {
                names.append (app.get_display_name ());
                modes.add ("app:" + app.get_id ());
            }
        }
        int saved = modes.index_of (gsettings.get_string ("media-player"));
        player_row = new Adw.ComboRow () {
            title = _("Video player"),
            subtitle = players.size > 0
                ? _("For local files and the remote index. Sortbox opens its own downloads.")
                : _("Your desktop handles player selection. Sortbox opens its own downloads."),
            model = names,
            selected = (uint) int.max (0, saved)
        };
        general_group.add (player_row);
        signal_map[player_row.notify["selected"].connect (() => {
            if (player_row.selected < modes.size) {
                gsettings.set_string ("media-player", modes[(int) player_row.selected]);
            }
        })] = player_row;

        // Sortbox group (works standalone without any server or n8n)
        sortbox_row = new Adw.SwitchRow () {
            title = _("Use Sortbox (Disassembly Downloads)"),
            subtitle = _("Locate and open files downloaded from task links, even after Sortbox renames or moves them"),
            active = gsettings.get_boolean ("media-finder-sortbox-enabled")
        };

        string sortbox_desc = in_flatpak
            ? _("Connects to Sortbox locally without needing a server. In Flatpak, allow socket access with flatpak override --user --filesystem=xdg-data/downloads-triage io.github.skyarse.Planlet.")
            : _("Connects to a running Sortbox daemon locally without needing an external server.");

        sortbox_group = new Adw.PreferencesGroup () {
            title = _("Sortbox Integration"),
            description = sortbox_desc
        };
        sortbox_group.add (sortbox_row);

        // Extra local folders group (optional local title matching fallback)
        add_local_folder_entry = new Adw.EntryRow () {
            title = _("Add Local Folder Path")
        };

        var pick_extra_folder_button = new Gtk.Button.from_icon_name ("folder-open-symbolic") {
            valign = Gtk.Align.CENTER,
            tooltip_text = _("Choose folder"),
            css_classes = { "flat" }
        };

        var confirm_extra_folder_button = new Gtk.Button.from_icon_name ("plus-large-symbolic") {
            valign = Gtk.Align.CENTER,
            tooltip_text = _("Add folder"),
            css_classes = { "flat" }
        };
        add_local_folder_entry.add_suffix (pick_extra_folder_button);
        add_local_folder_entry.add_suffix (confirm_extra_folder_button);

        local_folders_group = new Adw.PreferencesGroup () {
            title = _("Local Media Folders (Optional)"),
            description = _("Folders scanned by task title when a file is not found in the remote index or Sortbox.")
        };
        local_folders_group.add (add_local_folder_entry);
        rebuild_local_folder_rows ();

        // External JSON endpoint group (optional)
        url_entry = new Adw.EntryRow () {
            title = _("JSON Endpoint URL (Optional)"),
            text = gsettings.get_string ("media-finder-url")
        };

        api_key_entry = new Adw.PasswordEntryRow () {
            title = _("API Key (Optional)"),
            text = finder.get_api_key ()
        };

        root_path_entry = new Adw.EntryRow () {
            title = _("Remote Index Local Root Folder"),
            text = gsettings.get_string ("media-finder-root-path")
        };

        var pick_folder_button = new Gtk.Button.from_icon_name ("folder-open-symbolic") {
            valign = Gtk.Align.CENTER,
            tooltip_text = _("Choose folder"),
            css_classes = { "flat" }
        };
        root_path_entry.add_suffix (pick_folder_button);

        string connection_desc = in_flatpak
            ? _("Optional HTTP/HTTPS endpoint returning a planletByUid JSON map. Leave blank to use Sortbox or local folders only. In Flatpak, grant folder access with flatpak override --user --filesystem=/path:ro io.github.skyarse.Planlet.")
            : _("Optional HTTP/HTTPS endpoint returning a planletByUid JSON map. Leave blank to use Sortbox or local folders only.");

        connection_group = new Adw.PreferencesGroup () {
            title = _("External JSON Index (Optional)"),
            description = connection_desc
        };
        connection_group.add (url_entry);
        connection_group.add (api_key_entry);
        connection_group.add (root_path_entry);

        // Status group
        refresh_button = new Gtk.Button.from_icon_name ("update-symbolic") {
            valign = Gtk.Align.CENTER,
            tooltip_text = _("Refresh media index"),
            css_classes = { "flat" }
        };

        status_row = new Adw.ActionRow () {
            title = _("Index Status")
        };
        status_row.add_suffix (refresh_button);

        status_group = new Adw.PreferencesGroup () {
            title = _("Status")
        };
        status_group.add (status_row);

        var content_box = new Gtk.Box (Gtk.Orientation.VERTICAL, 12) {
            vexpand = true,
            hexpand = true,
            margin_start = 12,
            margin_end = 12,
            margin_bottom = 12,
            margin_top = 12
        };
        content_box.append (description_label);
        content_box.append (general_group);
        content_box.append (sortbox_group);
        content_box.append (local_folders_group);
        content_box.append (connection_group);
        content_box.append (status_group);

        var scrolled_window = new Gtk.ScrolledWindow () {
            hexpand = true,
            vexpand = true,
            hscrollbar_policy = Gtk.PolicyType.NEVER,
            child = content_box
        };

        var toolbar_view = new Adw.ToolbarView ();
        toolbar_view.add_top_bar (new Adw.HeaderBar ());
        toolbar_view.content = scrolled_window;

        child = toolbar_view;

        update_sensitivity ();
        validate_url_entry ();
        update_status_row ();

        initializing = false;

        signal_map[enabled_row.notify["active"].connect (() => {
            if (initializing) {
                return;
            }
            gsettings.set_boolean ("media-finder-enabled", enabled_row.active);
            update_sensitivity ();
            if (enabled_row.active) {
                finder.refresh_async.begin (true);
            } else {
                finder.clear_cache ();
            }
            update_status_row ();
        })] = enabled_row;

        signal_map[project_row.notify["selected"].connect (() => {
            if (initializing) {
                return;
            }
            uint idx = project_row.selected;
            if (idx < project_ids.size) {
                gsettings.set_string ("media-finder-project-id", project_ids[(int) idx]);
                finder.refresh_async.begin (true);
            }
        })] = project_row;

        signal_map[sortbox_row.notify["active"].connect (() => {
            if (initializing) {
                return;
            }
            gsettings.set_boolean ("media-finder-sortbox-enabled", sortbox_row.active);
            finder.refresh_async.begin (true);
            update_status_row ();
        })] = sortbox_row;

        signal_map[confirm_extra_folder_button.clicked.connect (() => {
            add_local_folder_from_entry ();
        })] = confirm_extra_folder_button;

        signal_map[add_local_folder_entry.entry_activated.connect (() => {
            add_local_folder_from_entry ();
        })] = add_local_folder_entry;

        signal_map[pick_extra_folder_button.clicked.connect (() => {
            var dialog = new Gtk.FileDialog () {
                title = _("Select Local Media Folder"),
                modal = true
            };
            dialog.select_folder.begin (Planify._instance.main_window, null, (obj, res) => {
                try {
                    var folder = dialog.select_folder.end (res);
                    string? path = folder.get_path ();
                    if (!cleaned_up && path != null && path != "") {
                        finder.add_local_folder (path);
                        rebuild_local_folder_rows ();
                        finder.refresh_async.begin (true);
                    }
                } catch (Error e) {
                    debug ("Folder selection cancelled: %s\n", e.message);
                }
            });
        })] = pick_extra_folder_button;

        signal_map[url_entry.changed.connect (() => {
            if (initializing) {
                return;
            }
            gsettings.set_string ("media-finder-url", url_entry.text.strip ());
            validate_url_entry ();
            update_status_row ();
        })] = url_entry;

        signal_map[api_key_entry.changed.connect (() => {
            if (initializing) {
                return;
            }
            finder.set_api_key (api_key_entry.text);
        })] = api_key_entry;

        signal_map[root_path_entry.changed.connect (() => {
            if (initializing) {
                return;
            }
            gsettings.set_string ("media-finder-root-path", root_path_entry.text.strip ());
            finder.updated ();
            update_status_row ();
        })] = root_path_entry;

        signal_map[pick_folder_button.clicked.connect (() => {
            var dialog = new Gtk.FileDialog () {
                title = _("Select Local Media Folder"),
                modal = true
            };
            dialog.select_folder.begin (Planify._instance.main_window, null, (obj, res) => {
                try {
                    var folder = dialog.select_folder.end (res);
                    string? path = folder.get_path ();
                    if (!cleaned_up && path != null && path != "") {
                        root_path_entry.text = path;
                    }
                } catch (Error e) {
                    debug ("Folder selection cancelled: %s\n", e.message);
                }
            });
        })] = pick_folder_button;

        signal_map[refresh_button.clicked.connect (() => {
            finder.refresh_async.begin (true, (obj, res) => {
                bool ok = finder.refresh_async.end (res);
                if (cleaned_up) {
                    return;
                }
                if (ok) {
                    popup_toast (_("Media index updated (%d matched tasks)").printf (finder.matched_count));
                } else if (finder.last_error != "") {
                    popup_toast (finder.last_error);
                }
            });
        })] = refresh_button;

        signal_map[finder.state_changed.connect (() => {
            if (!cleaned_up) {
                update_status_row ();
            }
        })] = finder;

        destroy.connect (() => {
            clean_up ();
        });
    }

    public override void clean_up () {
        cleaned_up = true;
        base.clean_up ();
    }

    private void add_local_folder_from_entry () {
        string path = add_local_folder_entry.text.strip ();
        if (path == "" || !path.has_prefix ("/")) {
            popup_toast (_("Enter an absolute folder path starting with /"));
            return;
        }
        var finder = Services.MediaFinderService.get_default ();
        finder.add_local_folder (path);
        add_local_folder_entry.text = "";
        rebuild_local_folder_rows ();
        finder.refresh_async.begin (true);
    }

    private void rebuild_local_folder_rows () {
        foreach (var row in local_folder_rows) {
            local_folders_group.remove (row);
        }
        local_folder_rows.clear ();

        var finder = Services.MediaFinderService.get_default ();
        foreach (string folder_path in finder.get_local_folders ()) {
            var row = new Adw.ActionRow () {
                title = GLib.Path.get_basename (folder_path),
                subtitle = folder_path
            };
            row.add_prefix (new Gtk.Image.from_icon_name ("folder-symbolic"));

            var remove_btn = new Gtk.Button.from_icon_name ("user-trash-symbolic") {
                valign = Gtk.Align.CENTER,
                tooltip_text = _("Remove folder"),
                css_classes = { "flat" }
            };
            string captured_path = folder_path;
            remove_btn.clicked.connect (() => {
                finder.remove_local_folder (captured_path);
                rebuild_local_folder_rows ();
                finder.refresh_async.begin (true);
            });
            row.add_suffix (remove_btn);
            local_folders_group.add (row);
            local_folder_rows.add (row);
        }
    }

    private void update_sensitivity () {
        bool active = enabled_row.active;
        project_row.sensitive = active;
        player_row.sensitive = active;
        sortbox_group.sensitive = active;
        local_folders_group.sensitive = active;
        connection_group.sensitive = active;
        status_group.sensitive = active;
    }

    private void validate_url_entry () {
        string text = url_entry.text.strip ();
        if (text != "" && !Services.MediaFinderService.is_valid_endpoint_url (text)) {
            url_entry.add_css_class ("error");
        } else {
            url_entry.remove_css_class ("error");
        }
    }

    private void update_status_row () {
        var finder = Services.MediaFinderService.get_default ();
        refresh_button.sensitive = enabled_row.active && !finder.is_loading;

        if (!enabled_row.active) {
            status_row.subtitle = _("Disabled");
            return;
        }
        if (finder.is_loading) {
            status_row.subtitle = _("Refreshing media index…");
            return;
        }
        if (finder.last_error != "") {
            status_row.subtitle = finder.last_error;
            return;
        }

        var parts = new Gee.ArrayList<string> ();
        if (finder.get_endpoint_url () != "") {
            parts.add (_("Index: %d").printf (finder.remote_matched_count));
        }
        if (finder.is_sortbox_enabled ()) {
            if (finder.sortbox_connected) {
                parts.add (_("Sortbox: %d").printf (finder.sortbox_matched_count));
            } else {
                parts.add (_("Sortbox: not detected"));
            }
        }
        if (finder.get_local_folders ().length > 0) {
            parts.add (_("Local: %d").printf (finder.local_matched_count));
        }

        if (parts.size == 0) {
            status_row.subtitle = _("Browser links only (enable Sortbox, local folders, or JSON index)");
        } else {
            var sb = new StringBuilder ();
            for (int i = 0; i < parts.size; i++) {
                if (i > 0) {
                    sb.append (" · ");
                }
                sb.append (parts[i]);
            }
            status_row.subtitle = sb.str;
        }
    }
}
