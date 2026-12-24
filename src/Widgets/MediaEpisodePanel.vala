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

public class Widgets.MediaEpisodePanel : Adw.Bin {
    private const int MAX_VISIBLE_EPISODES = 6;

    public bool is_sidebar { get; construct; }

    private Objects.Item? current_item = null;
    private Services.MediaTaskMatch? current_match = null;
    private bool show_all_episodes = false;
    private Utils.SignalMap signals_map = new Utils.SignalMap ();

    private Gtk.Image header_icon;
    private Gtk.Label folder_label;
    private Gtk.Label count_label;
    private Gtk.Button play_next_button;
    private Gtk.Label play_next_label;
    private Gtk.Button open_folder_button;
    private Gtk.Button open_link_button;
    private Gtk.Button open_link_pill_button;
    private Gtk.Box episodes_box;
    private Gtk.Button show_more_button;

    public MediaEpisodePanel (bool is_sidebar = false) {
        Object (
            is_sidebar: is_sidebar
        );
    }

    construct {
        visible = false;

        header_icon = new Gtk.Image.from_icon_name ("folder-symbolic") {
            pixel_size = 14,
            css_classes = { "dimmed" }
        };

        folder_label = new Gtk.Label (null) {
            xalign = 0,
            ellipsize = Pango.EllipsizeMode.END,
            hexpand = true,
            css_classes = { "caption-heading" }
        };

        count_label = new Gtk.Label (null) {
            css_classes = { "caption", "dimmed" }
        };

        var play_next_icon = new Gtk.Image.from_icon_name ("media-playback-start-symbolic") {
            pixel_size = 14
        };

        play_next_label = new Gtk.Label (_("Watch")) {
            css_classes = { "caption" }
        };

        var play_next_box = new Gtk.Box (Gtk.Orientation.HORIZONTAL, 4);
        play_next_box.append (play_next_icon);
        play_next_box.append (play_next_label);

        play_next_button = new Gtk.Button () {
            child = play_next_box,
            valign = Gtk.Align.CENTER,
            css_classes = { "suggested-action", "media-panel-play-btn" }
        };

        open_folder_button = new Gtk.Button.from_icon_name ("folder-open-symbolic") {
            valign = Gtk.Align.CENTER,
            tooltip_text = _("Open folder"),
            css_classes = { "flat" }
        };

        open_link_button = new Gtk.Button.from_icon_name ("external-link-symbolic") {
            valign = Gtk.Align.CENTER,
            tooltip_text = _("Open in browser"),
            css_classes = { "flat" },
            visible = false
        };

        var link_pill_box = new Gtk.Box (Gtk.Orientation.HORIZONTAL, 4);
        link_pill_box.append (new Gtk.Image.from_icon_name ("external-link-symbolic") {
            pixel_size = 14
        });
        link_pill_box.append (new Gtk.Label (_("Watch online")) {
            css_classes = { "caption" }
        });

        open_link_pill_button = new Gtk.Button () {
            child = link_pill_box,
            valign = Gtk.Align.CENTER,
            css_classes = { "suggested-action", "media-panel-play-btn" },
            visible = false
        };

        var header_box = new Gtk.Box (Gtk.Orientation.HORIZONTAL, 6);
        header_box.append (header_icon);
        header_box.append (folder_label);
        header_box.append (count_label);
        header_box.append (play_next_button);
        header_box.append (open_folder_button);
        header_box.append (open_link_button);
        header_box.append (open_link_pill_button);

        episodes_box = new Gtk.Box (Gtk.Orientation.VERTICAL, 2);

        show_more_button = new Gtk.Button () {
            halign = Gtk.Align.START,
            css_classes = { "flat", "caption", "dimmed" },
            visible = false
        };

        var card_box = new Gtk.Box (Gtk.Orientation.VERTICAL, 6) {
            margin_top = 8,
            margin_bottom = 8,
            margin_start = 10,
            margin_end = 10
        };
        card_box.append (header_box);
        card_box.append (episodes_box);
        card_box.append (show_more_button);

        var card = new Adw.Bin () {
            child = card_box,
            css_classes = { "card", "media-finder-card" },
            margin_start = is_sidebar ? 9 : 24,
            margin_end = is_sidebar ? 9 : 6,
            margin_top = is_sidebar ? 12 : 4,
            margin_bottom = is_sidebar ? 0 : 6
        };

        child = card;

        play_next_button.clicked.connect (() => {
            if (current_match != null && current_match.has_playable) {
                var parent_win = get_root () as Gtk.Window;
                Services.MediaFinderService.get_default ().open_file_async.begin (
                    parent_win,
                    current_match.next_file.path
                );
            }
        });

        open_folder_button.clicked.connect (() => {
            if (current_match != null && current_match.has_folder) {
                var parent_win = get_root () as Gtk.Window;
                string? highlight = current_match.has_playable ? current_match.next_file.path : null;
                Services.MediaFinderService.get_default ().open_folder_async.begin (
                    parent_win,
                    current_match.disk_folder_path,
                    highlight
                );
            }
        });

        open_link_button.clicked.connect (() => {
            if (current_match != null && current_match.has_link) {
                Services.MediaFinderService.get_default ().open_link_async.begin (
                    get_root () as Gtk.Window,
                    current_match.link
                );
            }
        });

        open_link_pill_button.clicked.connect (() => {
            if (current_match != null && current_match.has_link) {
                Services.MediaFinderService.get_default ().open_link_async.begin (
                    get_root () as Gtk.Window,
                    current_match.link
                );
            }
        });

        show_more_button.clicked.connect (() => {
            show_all_episodes = !show_all_episodes;
            rebuild_episodes_list ();
        });

        destroy.connect (() => {
            clean_up ();
        });
    }

    public void present_item (Objects.Item? item) {
        clean_up ();
        current_item = item;
        show_all_episodes = false;

        if (item != null) {
            var finder = Services.MediaFinderService.get_default ();
            signals_map[finder.updated.connect (() => {
                refresh_ui ();
            })] = finder;
        }

        refresh_ui ();
    }

    public void refresh_ui () {
        var match = Services.MediaFinderService.get_default ().get_match_for_item (current_item);
        current_match = match;

        if (match == null) {
            visible = false;
            clear_episodes_box ();
            return;
        }

        visible = true;

        bool has_local = match.has_folder || match.has_playable;

        if (has_local) {
            header_icon.icon_name = "folder-symbolic";
            string folder_name = match.folder_display_name ();
            folder_label.label = folder_name;
            folder_label.tooltip_text = match.disk_folder_path != "" ? match.disk_folder_path : folder_name;

            int file_count = match.unwatched_files.size;
            if (file_count > 1) {
                count_label.label = "%d".printf (file_count);
                count_label.visible = true;
            } else {
                count_label.visible = false;
            }

            play_next_button.visible = match.has_playable;
            if (match.has_playable) {
                string ep_label = match.next_file.episode.strip ();
                play_next_label.label = ep_label != "" ? _("Watch %s").printf (ep_label) : _("Watch");
                play_next_button.tooltip_text = match.next_file.name;
            }

            open_folder_button.visible = match.has_folder;
            open_folder_button.tooltip_text = _("Open folder: %s").printf (folder_name);

            open_link_button.visible = match.has_link;
            if (match.has_link) {
                string host = Services.MediaFinderService.url_host_display (match.link);
                open_link_button.tooltip_text = host != ""
                    ? _("Open in browser (%s)").printf (host)
                    : _("Open in browser");
            }
            open_link_pill_button.visible = false;
        } else {
            header_icon.icon_name = "external-link-symbolic";
            string host = Services.MediaFinderService.url_host_display (match.link);
            folder_label.label = host != "" ? host : _("Online");
            folder_label.tooltip_text = match.link;
            count_label.visible = false;
            play_next_button.visible = false;
            open_folder_button.visible = false;
            open_link_button.visible = false;
            open_link_pill_button.visible = match.has_link;
            open_link_pill_button.tooltip_text = match.link;
        }

        rebuild_episodes_list ();
    }

    private void clear_episodes_box () {
        Gtk.Widget? w = episodes_box.get_first_child ();
        while (w != null) {
            Gtk.Widget? next = w.get_next_sibling ();
            episodes_box.remove (w);
            w = next;
        }
    }

    private void rebuild_episodes_list () {
        clear_episodes_box ();

        if (current_match == null || current_match.unwatched_files.size == 0) {
            episodes_box.visible = false;
            show_more_button.visible = false;
            return;
        }

        episodes_box.visible = true;
        int total = current_match.unwatched_files.size;
        int limit = show_all_episodes ? total : int.min (total, MAX_VISIBLE_EPISODES);

        for (int i = 0; i < limit; i++) {
            var file_entry = current_match.unwatched_files[i];
            episodes_box.append (build_episode_row (file_entry));
        }

        if (total > MAX_VISIBLE_EPISODES) {
            show_more_button.visible = true;
            if (show_all_episodes) {
                show_more_button.label = _("Show less");
            } else {
                show_more_button.label = _("Show %d more").printf (total - MAX_VISIBLE_EPISODES);
            }
        } else {
            show_more_button.visible = false;
        }
    }

    private Gtk.Widget build_episode_row (Services.MediaFileEntry file_entry) {
        var play_icon = new Gtk.Image.from_icon_name ("media-playback-start-symbolic") {
            pixel_size = 12,
            css_classes = { "dimmed" }
        };

        var label = new Gtk.Label (file_entry.display_label ()) {
            xalign = 0,
            ellipsize = Pango.EllipsizeMode.END,
            hexpand = true,
            css_classes = { "caption" }
        };

        var row_box = new Gtk.Box (Gtk.Orientation.HORIZONTAL, 6);
        row_box.append (play_icon);
        row_box.append (label);

        string size_str = Services.MediaFinderService.format_file_size (file_entry.size);
        if (size_str != "") {
            var size_label = new Gtk.Label (size_str) {
                css_classes = { "caption", "dimmed" }
            };
            row_box.append (size_label);
        }

        string rel_path = file_entry.path;
        var btn = new Gtk.Button () {
            child = row_box,
            tooltip_text = file_entry.name,
            css_classes = { "flat", "media-episode-row" }
        };
        btn.clicked.connect (() => {
            var parent_win = get_root () as Gtk.Window;
            Services.MediaFinderService.get_default ().open_file_async.begin (parent_win, rel_path);
        });

        return btn;
    }

    public void clean_up () {
        foreach (var entry in signals_map.entries) {
            if (entry.value != null && GLib.SignalHandler.is_connected (entry.value, entry.key)) {
                entry.value.disconnect (entry.key);
            }
        }
        signals_map.clear ();
        clear_episodes_box ();
        current_item = null;
        current_match = null;
    }
}
