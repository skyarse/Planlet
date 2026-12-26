/*
 * Copyright © 2023 Alain M. (https://github.com/alainm23/planify)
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
 *
 * Authored by: Alain M. <alainmh23@gmail.com>
 */

public class Widgets.TextView : Gtk.TextView {
    private Utils.SignalMap signal_map = new Utils.SignalMap ();

    private bool showing_placeholder = false;
    private bool internal_buffer_change = false;
    private Gtk.TextBuffer? tracked_buffer = null;
    private ulong buffer_changed_id = 0;

    public string placeholder_text { get; set; default = ""; }
    public signal void enter ();
    public signal void leave ();
    public signal void text_changed ();

    public bool event_focus { get; set; default = true; }
    public bool select_all_on_triple_click { get; set; default = true; }

    construct {
        bind_buffer_changed ();
        signal_map[notify["buffer"].connect (() => {
            bind_buffer_changed ();
        })] = this;

        signal_map[realize.connect (() => {
            if (has_focus) {
                handle_focus_in ();
            }

            update_placeholder_visibility ();
        })] = this;

        signal_map[notify["has-focus"].connect (() => {
            if (has_focus) {
                handle_focus_in ();
            } else {
                update_on_leave ();
            }

            update_placeholder_visibility ();
        })] = this;

        var gesture = new Gtk.EventControllerFocus ();
        add_controller (gesture);
        signal_map[gesture.enter.connect (handle_focus_in)] = gesture;
        signal_map[gesture.leave.connect (() => {
            update_on_leave ();
            update_placeholder_visibility ();
        })] = gesture;

        var triple_click = new Gtk.GestureClick () {
            button = Gdk.BUTTON_PRIMARY,
            propagation_phase = Gtk.PropagationPhase.CAPTURE
        };
        add_controller (triple_click);
        signal_map[triple_click.pressed.connect ((n_press, x, y) => {
            if (n_press == 3 && !showing_placeholder) {
                triple_click.set_state (Gtk.EventSequenceState.CLAIMED);
                grab_focus ();
                if (select_all_on_triple_click) {
                    Gtk.TextIter start, end;
                    buffer.get_bounds (out start, out end);
                    buffer.select_range (start, end);
                } else {
                    int buffer_x, buffer_y;
                    window_to_buffer_coords (Gtk.TextWindowType.TEXT, (int) x, (int) y, out buffer_x, out buffer_y);
                    Gtk.TextIter iter;
                    if (!get_iter_at_location (out iter, buffer_x, buffer_y)) {
                        int line_top;
                        get_line_at_y (out iter, buffer_y, out line_top);
                    }
                    Gtk.TextIter line_start = iter;
                    line_start.set_line_offset (0);
                    Gtk.TextIter line_end = iter;
                    if (!line_end.ends_line ()) {
                        line_end.forward_to_line_end ();
                    }
                    buffer.select_range (line_start, line_end);
                }
            }
        })] = triple_click;

        destroy.connect (() => {
            if (tracked_buffer != null && buffer_changed_id != 0) {
                if (GLib.SignalHandler.is_connected (tracked_buffer, buffer_changed_id)) {
                    tracked_buffer.disconnect (buffer_changed_id);
                }
                buffer_changed_id = 0;
                tracked_buffer = null;
            }
            signal_map.disconnect_all ();
        });

        update_placeholder_visibility ();
    }

    private void bind_buffer_changed () {
        if (tracked_buffer != null && buffer_changed_id != 0) {
            if (GLib.SignalHandler.is_connected (tracked_buffer, buffer_changed_id)) {
                tracked_buffer.disconnect (buffer_changed_id);
            }
        }
        tracked_buffer = buffer;
        buffer_changed_id = 0;
        if (tracked_buffer != null) {
            buffer_changed_id = tracked_buffer.changed.connect (() => {
                if (!internal_buffer_change && !showing_placeholder) {
                    text_changed ();
                }
            });
        }
    }

    private void handle_focus_in () {
        if (event_focus) {
            Services.EventBus.get_default ().disconnect_typing_accel ();
        }

        if (showing_placeholder) {
            internal_buffer_change = true;
            buffer.text = "";
            internal_buffer_change = false;
            opacity = 1;
            showing_placeholder = false;
        }
        enter ();
    }

    public void update_on_leave () {
        if (event_focus) {
            Services.EventBus.get_default ().connect_typing_accel ();
        }
        leave ();
    }

    private void update_placeholder_visibility () {
        if (!has_focus && buffer.text.strip () == "" && placeholder_text != "") {
            showing_placeholder = true;
            internal_buffer_change = true;
            buffer.text = placeholder_text;
            internal_buffer_change = false;
            opacity = 0.5;
        } else if (showing_placeholder && has_focus) {
            internal_buffer_change = true;
            buffer.text = "";
            internal_buffer_change = false;
            opacity = 1;
            showing_placeholder = false;
        }
    }

    public string get_text () {
        if (showing_placeholder) {
            return "";
        }

        Gtk.TextIter start;
        Gtk.TextIter end;
        buffer.get_start_iter (out start);
        buffer.get_end_iter (out end);
        return buffer.get_text (start, end, true).strip ();
    }

    public void set_text (string text) {
        internal_buffer_change = true;
        showing_placeholder = false;
        buffer.text = text;
        opacity = 1;
        internal_buffer_change = false;
        update_placeholder_visibility ();
    }
}


