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

public class Widgets.MediaPlaybackMenu : Gtk.Popover {
    public static void update_button (Gtk.Button button, Services.MediaTaskMatch? match) {
        button.visible = match != null && match.has_episodes;
        if (!button.visible) {
            return;
        }
        if (match.needs_episode_menu) {
            button.tooltip_text = _("Choose an episode");
        } else {
            var next = match.next_file;
            string label = next.episode.strip () != ""
                ? _("Watch %s — %s").printf (next.episode, next.name)
                : _("Watch %s").printf (next.name);
            button.tooltip_text = match.is_sortbox ? label : label + "\n" + _("Right-click to choose a player");
        }
    }

    public static void activate_for (Gtk.Button anchor, Services.MediaTaskMatch? match, bool ask_once = false) {
        if (match == null || !match.has_episodes) {
            return;
        }
        if (!match.needs_episode_menu) {
            Services.MediaFinderService.get_default ().open_match_file_async.begin (
                anchor.get_root () as Gtk.Window, match.next_file, ask_once
            );
            return;
        }

        var menu = new MediaPlaybackMenu (match, ask_once);
        menu.set_parent (anchor);
        anchor.unmap.connect (menu.detach);
        menu.popup ();
    }

    public static void attach (Gtk.Button button, Objects.Item item) {
        button.clicked.connect ((anchor) => {
            activate_for (anchor, Services.MediaFinderService.get_default ().get_match_for_item (item));
        });
        var secondary = new Gtk.GestureClick () {
            button = Gdk.BUTTON_SECONDARY,
            propagation_phase = Gtk.PropagationPhase.CAPTURE
        };
        secondary.pressed.connect ((gesture, n, x, y) => {
            var match = Services.MediaFinderService.get_default ().get_match_for_item (item);
            if (match != null && !match.is_sortbox) {
                gesture.set_state (Gtk.EventSequenceState.CLAIMED);
                activate_for ((Gtk.Button) gesture.get_widget (), match, true);
            }
        });
        button.add_controller (secondary);
    }

    private MediaPlaybackMenu (Services.MediaTaskMatch match, bool ask_once) {
        var box = new Gtk.Box (Gtk.Orientation.VERTICAL, 4) {
            width_request = 270
        };
        var heading = new Gtk.Label (match.has_playable ? _("Choose an episode") : _("Next episode unavailable")) {
            xalign = 0,
            wrap = true,
            margin_start = 8,
            margin_end = 8,
            css_classes = { "heading" }
        };
        box.append (heading);

        var rows = new Gtk.Box (Gtk.Orientation.VERTICAL, 0);
        foreach (var entry in match.unwatched_files) {
            bool next = match.has_playable && (match.is_sortbox
                ? entry.sortbox_id == match.next_file.sortbox_id
                : entry.path == match.next_file.path);
            rows.append (episode_row (entry, next, ask_once));
        }
        var scroller = new Gtk.ScrolledWindow () {
            hscrollbar_policy = Gtk.PolicyType.NEVER,
            propagate_natural_height = true,
            max_content_height = 320,
            child = rows
        };
        box.append (scroller);
        if (match.has_folder) {
            box.append (new Gtk.Separator (Gtk.Orientation.HORIZONTAL));
            var folder = new Gtk.Button.with_label (_("Open folder")) {
                css_classes = { "flat" }
            };
            folder.clicked.connect ((btn) => {
                var parent = btn.get_root () as Gtk.Window;
                ((Gtk.Popover) btn.get_ancestor (typeof (MediaPlaybackMenu))).popdown ();
                Services.MediaFinderService.get_default ().open_match_folder_async.begin (parent, match);
            });
            box.append (folder);
        }
        child = box;
        closed.connect (() => {
            // GTK still uses the popover while dispatching the close event.
            Idle.add (() => {
                detach ();
                return Source.REMOVE;
            });
        });
    }

    private void detach () {
        if (get_parent () != null) {
            unparent ();
        }
    }

    private static void launch (Gtk.Button button, Services.MediaFileEntry entry, bool ask_once) {
        var parent = button.get_root () as Gtk.Window;
        var menu = button.get_ancestor (typeof (MediaPlaybackMenu)) as Gtk.Popover;
        if (menu != null) {
            menu.popdown ();
        }
        Services.MediaFinderService.get_default ().open_match_file_async.begin (parent, entry, ask_once);
    }

    public static Gtk.Widget episode_row (Services.MediaFileEntry entry, bool next = false, bool ask_once = false) {
        var row = new Gtk.Box (Gtk.Orientation.HORIZONTAL, 2);
        var content = new Gtk.Box (Gtk.Orientation.HORIZONTAL, 6);
        content.append (new Gtk.Image.from_icon_name ("media-playback-start-symbolic") {
            pixel_size = 12,
            css_classes = { "dimmed" }
        });
        content.append (new Gtk.Label (entry.display_label ()) {
            xalign = 0,
            ellipsize = Pango.EllipsizeMode.END,
            max_width_chars = 28,
            hexpand = true,
            css_classes = { "caption" }
        });
        string detail = next ? _("Next") : Services.MediaFinderService.format_file_size (entry.size);
        if (detail != "") {
            content.append (new Gtk.Label (detail) {
                css_classes = { "caption", next ? "accent" : "dimmed" }
            });
        }
        var play = new Gtk.Button () {
            child = content,
            hexpand = true,
            tooltip_text = entry.name,
            css_classes = { "flat", "media-episode-row" }
        };
        play.clicked.connect ((btn) => launch (btn, entry, ask_once));
        row.append (play);
        if (entry.sortbox_id == 0 && !ask_once) {
            var other = new Gtk.Button.from_icon_name ("open-menu-symbolic") {
                tooltip_text = _("Open with another player"),
                css_classes = { "flat" }
            };
            other.clicked.connect ((btn) => launch (btn, entry, true));
            row.append (other);
        }
        return row;
    }
}
