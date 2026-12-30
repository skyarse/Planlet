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

public class Objects.Backup : Object {
    public string version { get; set; default = ""; }
    public string date { get; set; default = new GLib.DateTime.now_local ().to_string (); }
    public bool is_archive { get; set; default = false; }
    public int bundled_attachments_count { get; set; default = 0; }

    public string local_inbox_project_id { get; set; default = ""; }
    public string dated_pages_project_id { get; set; default = ""; }

    public Gee.ArrayList<Objects.Project> projects { get; set; default = new Gee.ArrayList<Objects.Project> (); }
    public Gee.ArrayList<Objects.Section> sections { get; set; default = new Gee.ArrayList<Objects.Section> (); }
    public Gee.ArrayList<Objects.Item> items { get; set; default = new Gee.ArrayList<Objects.Item> (); }
    public Gee.ArrayList<Objects.Label> labels { get; set; default = new Gee.ArrayList<Objects.Label> (); }
    public Gee.ArrayList<Objects.Source> sources { get; set; default = new Gee.ArrayList<Objects.Source> (); }
    public Gee.ArrayList<Objects.Reminder> reminders { get; set; default = new Gee.ArrayList<Objects.Reminder> (); }
    public Gee.ArrayList<Objects.Attachment> attachments { get; set; default = new Gee.ArrayList<Objects.Attachment> (); }

    public string path { get; set; default = ""; }
    public string error { get; set; default = ""; }

    public Gee.ArrayList<Objects.Item> recovery_items = new Gee.ArrayList<Objects.Item> ();

    private bool _loaded = false;

    GLib.DateTime _datetime;
    public GLib.DateTime datetime {
        get {
            _datetime = new GLib.DateTime.from_iso8601 (date, new GLib.TimeZone.local ());
            if (_datetime == null) {
                _datetime = new GLib.DateTime.now_local ();
            }
            return _datetime;
        }
    }

    private string _title;
    public string title {
        get {
            _title = datetime.format ("%c");
            return _title;
        }
    }

    public signal void deleted ();

    public Backup.metadata_from_file (File file) {
        load_from_file_internal (file, false);
    }

    public Backup.from_file (File file) {
        load_from_file_internal (file, true);
    }

    private Json.Object? parse_root_object (string file_path) throws Error {
        var parser = new Json.Parser ();
        is_archive = file_path.down ().has_suffix (".zip") || Utils.ZipArchive.is_zip_file (file_path);

        if (is_archive) {
            var reader = new Utils.ZipArchive.Reader.from_file (file_path);
            string json_text = reader.read_entry_text ("backup.json");
            parser.load_from_data (json_text);
        } else {
            parser.load_from_file (file_path);
        }

        var root = parser.get_root ();
        if (root == null || root.get_node_type () != Json.NodeType.OBJECT) {
            return null;
        }
        return root.get_object ();
    }

    private static bool has_fields (Json.Object row, string keys, Type expected) {
        foreach (var key in keys.split (" ")) {
            if (key == "") continue;
            unowned Json.Node? field = row.get_member (key);
            if (field == null || field.get_value_type () != expected) return false;
        }
        return true;
    }

    private static bool check_rows (Json.Object root, string key, string strings,
                                    string integers = "", string flags = "", bool optional = false) {
        unowned Json.Node? node = root.get_member (key);
        if (node == null) return optional;
        if (node.get_node_type () != Json.NodeType.ARRAY) return false;
        var ids = new Gee.HashSet<string> ();
        foreach (unowned Json.Node entry in node.get_array ().get_elements ()) {
            if (entry.get_node_type () != Json.NodeType.OBJECT) return false;
            unowned Json.Object row = entry.get_object ();
            if (!has_fields (row, strings, typeof (string)) ||
                !has_fields (row, integers, typeof (int64)) ||
                !has_fields (row, flags, typeof (bool))) return false;
            string id = row.get_string_member ("id");
            if (id.strip () == "" || !ids.add (id)) return false;
            if (key == "items" && row.has_member ("labels")) {
                if (row.get_member ("labels").get_node_type () != Json.NodeType.ARRAY) return false;
                foreach (unowned Json.Node label in row.get_array_member ("labels").get_elements ()) {
                    if (label.get_value_type () != typeof (string)) return false;
                }
            }
        }
        return true;
    }

    private static bool check_format (Json.Object root) {
        if (!has_fields (root, "version", typeof (string))) return false;
        string v = root.get_string_member ("version");
        if (v != "1.0" && v != Constants.BACKUP_VERSION) return false;
        if (root.has_member ("settings")) {
            if (root.get_member ("settings").get_node_type () != Json.NodeType.OBJECT) return false;
            var settings = root.get_object_member ("settings");
            foreach (var key in new string[] { "local-inbox-project-id", "dated-pages-project-id" }) {
                if (settings.has_member (key) && !settings.get_null_member (key) &&
                    !has_fields (settings, key, typeof (string))) return false;
            }
        }
        return check_rows (root, "projects",
            "id name color backend_type view_style parent_id icon_style emoji description due_date",
            "child_order sort_order", "inbox_project team_inbox is_deleted is_archived is_favorite shared collapsed show_completed") &&
            check_rows (root, "sections", "id name archived_at added_at project_id", "section_order", "is_deleted is_archived") &&
            check_rows (root, "items", "id content description added_at completed_at updated_at section_id project_id parent_id due",
                        "priority child_order day_order", "checked is_deleted collapsed pinned") &&
            check_rows (root, "labels", "id name color backend_type", "", "is_deleted is_favorite") &&
            check_rows (root, "sources", "id source_type display_name added_at updated_at", "child_order", "is_visible", v == "1.0") &&
            check_rows (root, "reminders", "id item_id", "", "", true) &&
            check_rows (root, "attachments", "id item_id", "", "", true);
    }

    private static bool valid_tree (Gee.HashMap<string, string> parents) {
        var checked = new Gee.HashSet<string> ();
        foreach (var id in parents.keys) {
            var path = new Gee.HashSet<string> ();
            string current = id;
            while (current != "" && !checked.contains (current)) {
                if (!parents.has_key (current) || !path.add (current)) return false;
                current = parents[current];
            }
            checked.add_all (path);
        }
        return true;
    }

    private bool valid_links () {
        var parents = new Gee.HashMap<string, string> ();
        var section_projects = new Gee.HashMap<string, string> ();
        foreach (var project in projects) parents[project.id] = project.parent_id;
        if (!valid_tree (parents)) return false;
        foreach (var section in sections) {
            if (!parents.has_key (section.project_id)) return false;
            section_projects[section.id] = section.project_id;
        }
        var task_parents = new Gee.HashMap<string, string> ();
        foreach (var item in items) {
            if (!parents.has_key (item.project_id) ||
                (item.section_id != "" && section_projects[item.section_id] != item.project_id)) return false;
            task_parents[item.id] = item.parent_id;
        }
        return valid_tree (task_parents);
    }

    private void load_from_file_internal (File file, bool load_collections) {
        try {
            string? file_path = file.get_path ();
            if (file_path == null) {
                error = "Backup file has no local path";
                return;
            }
            path = file_path;

            var node = parse_root_object (file_path);
            if (node == null) {
                error = "Invalid backup JSON root";
                return;
            }

            if (has_fields (node, "version", typeof (string))) {
                version = node.get_string_member ("version");
            }
            if (has_fields (node, "date", typeof (string))) {
                date = node.get_string_member ("date");
            }

            if (load_collections) {
                parse_collections (node);
                _loaded = true;
            }
        } catch (Error e) {
            error = e.message;
        }
    }

    public bool load_full () {
        if (_loaded) {
            return valid ();
        }
        if (path == null || path == "") {
            return false;
        }

        try {
            var node = parse_root_object (path);
            if (node == null) {
                error = "Invalid backup JSON root";
                return false;
            }
            if (has_fields (node, "version", typeof (string))) {
                version = node.get_string_member ("version");
            }
            if (has_fields (node, "date", typeof (string))) {
                date = node.get_string_member ("date");
            }
            parse_collections (node);
            _loaded = true;
            return valid ();
        } catch (Error e) {
            error = e.message;
            return false;
        }
    }

    public void unload () {
        foreach (var project in projects) {
            project.disconnect_store_signals ();
        }
        foreach (var section in sections) {
            section.disconnect_store_signals ();
        }
        foreach (var label in labels) {
            label.disconnect_store_signals ();
        }

        sources.clear ();
        labels.clear ();
        projects.clear ();
        sections.clear ();
        items.clear ();
        reminders.clear ();
        attachments.clear ();
        bundled_attachments_count = 0;
        recovery_items.clear ();
        _loaded = false;
    }

    private void parse_collections (Json.Object node) {
        unload ();
        error = "";
        local_inbox_project_id = "";
        dated_pages_project_id = "";
        if (!check_format (node)) {
            error = "Unsupported or incomplete backup";
            return;
        }

        // Settings
        if (node.has_member ("settings") && !node.get_null_member ("settings")) {
            var settings = node.get_object_member ("settings");
            if (settings.has_member ("local-inbox-project-id") && !settings.get_null_member ("local-inbox-project-id")) {
                local_inbox_project_id = settings.get_string_member ("local-inbox-project-id");
            }
            if (settings.has_member ("dated-pages-project-id") && !settings.get_null_member ("dated-pages-project-id")) {
                dated_pages_project_id = settings.get_string_member ("dated-pages-project-id");
            }
        }

        // Sources (skip unsupported legacy Todoist sources from old Planify backups)
        var skipped_source_ids = new Gee.HashSet<string> ();
        if (node.has_member ("sources") && !node.get_null_member ("sources")) {
            unowned Json.Array _sources = node.get_array_member ("sources");
            foreach (unowned Json.Node entry in _sources.get_elements ()) {
                var _source = new Objects.Source.from_import_json (entry);
                if (_source.source_type == SourceType.TODOIST) {
                    if (_source.id != "") {
                        skipped_source_ids.add (_source.id);
                    }
                    continue;
                }
                sources.add (_source);
            }
        }

        // Labels
        if (node.has_member ("labels") && !node.get_null_member ("labels")) {
            unowned Json.Array _labels = node.get_array_member ("labels");
            foreach (unowned Json.Node entry in _labels.get_elements ()) {
                var _label = new Objects.Label.from_import_json (entry);
                _label.disconnect_store_signals ();
                if (_label.backend_type == SourceType.TODOIST || skipped_source_ids.contains (_label.source_id)) {
                    continue;
                }
                labels.add (_label);
            }
        }

        // Projects
        var skipped_project_ids = new Gee.HashSet<string> ();
        var project_sources = new Gee.HashMap<string, string> ();
        if (node.has_member ("projects") && !node.get_null_member ("projects")) {
            unowned Json.Array _projects = node.get_array_member ("projects");
            foreach (unowned Json.Node entry in _projects.get_elements ()) {
                var _project = new Objects.Project.from_import_json (entry);
                // Restore values for review, never a request to modify the server.
                if (_project.caldav_properties_pending) _project.caldav_properties_pending = false;
                _project.disconnect_store_signals ();

                if (_project.backend_type == SourceType.TODOIST || skipped_source_ids.contains (_project.source_id)) {
                    if (_project.id != "") {
                        skipped_project_ids.add (_project.id);
                    }
                    continue;
                }

                if (version == "1.0") {
                    if (_project.source_id == SourceType.CALDAV.to_string ()) {
                        skipped_project_ids.add (_project.id);
                    } else {
                        projects.add (_project);
                        if (_project.id != "") {
                            project_sources[_project.id] = _project.source_id;
                        }
                    }
                } else {
                    projects.add (_project);
                    if (_project.id != "") {
                        project_sources[_project.id] = _project.source_id;
                    }
                }
            }
        }

        // Sections
        if (node.has_member ("sections") && !node.get_null_member ("sections")) {
            unowned Json.Array _sections = node.get_array_member ("sections");
            foreach (unowned Json.Node entry in _sections.get_elements ()) {
                var _section = new Objects.Section.from_import_json (entry);
                _section.disconnect_store_signals ();
                if (skipped_project_ids.contains (_section.project_id)) {
                    continue;
                }
                sections.add (_section);
            }
        }

        // Items
        var kept_item_ids = new Gee.HashSet<string> ();
        if (node.has_member ("items") && !node.get_null_member ("items")) {
            unowned Json.Array _items = node.get_array_member ("items");
            foreach (unowned Json.Node entry in _items.get_elements ()) {
                string proj_id = entry.get_object ().has_member ("project_id")
                    ? entry.get_object ().get_string_member ("project_id") : "";
                string? proj_src = project_sources.has_key (proj_id) ? project_sources[proj_id] : null;
                var _item = new Objects.Item.from_import_json (entry, labels, proj_src);
                if (skipped_project_ids.contains (_item.project_id)) {
                    continue;
                }
                items.add (_item);
                if (_item.id != "") {
                    kept_item_ids.add (_item.id);
                }
            }
        }

        if (node.has_member ("pending_changes")) {
            if (node.get_member ("pending_changes").get_node_type () != Json.NodeType.ARRAY) {
                error = "Invalid pending changes";
                return;
            }
            var by_id = new Gee.HashMap<string, Objects.Item> ();
            foreach (var item in items) by_id[item.id] = item;
            foreach (var row in node.get_array_member ("pending_changes").get_elements ()) {
                if (row.get_node_type () != Json.NodeType.OBJECT ||
                    !has_fields (row.get_object (), "item_id operation title", typeof (string))) {
                    error = "Invalid pending change";
                    return;
                }
                var entry = row.get_object ();
                var item = by_id[entry.get_string_member ("item_id")];
                // Keep never-uploaded tasks, their attachments and reminders together.
                if (item != null && item.ical_url == "" && entry.get_string_member ("operation") == "create") {
                    recovery_items.add (item);
                    continue;
                }
                var copy = item != null ? item.duplicate () : new Objects.Item ();
                copy.id = Uuid.string_random ();
                if (item == null) copy.content = entry.get_string_member ("title");
                else {
                    copy.deadline_date = item.deadline_date;
                    copy.checked = item.checked;
                    copy.completed_at = item.completed_at;
                }
                copy.description = "%s · %s\n%s".printf (entry.get_string_member ("operation"),
                    entry.get_string_member ("item_id"), copy.description);
                recovery_items.add (copy);
            }
        }

        // Reminders (optional for backwards compatibility with older backups)
        if (node.has_member ("reminders") && !node.get_null_member ("reminders")) {
            unowned Json.Array _reminders = node.get_array_member ("reminders");
            foreach (unowned Json.Node entry in _reminders.get_elements ()) {
                var _reminder = new Objects.Reminder.from_import_json (entry);
                if (_reminder.is_deleted != 0) {
                    continue;
                }
                if (_reminder.item_id != "" && kept_item_ids.contains (_reminder.item_id)) {
                    reminders.add (_reminder);
                }
            }
        }

        // Attachments (optional for backwards compatibility with older backups)
        if (node.has_member ("attachments") && !node.get_null_member ("attachments")) {
            unowned Json.Array _attachments = node.get_array_member ("attachments");
            foreach (unowned Json.Node entry in _attachments.get_elements ()) {
                var _attachment = new Objects.Attachment.from_import_json (entry);
                if (_attachment.item_id != "" && kept_item_ids.contains (_attachment.item_id)) {
                    attachments.add (_attachment);
                    if (_attachment.archive_path != "") {
                        bundled_attachments_count++;
                    }
                }
            }
        }

        if (skipped_project_ids.contains (local_inbox_project_id)) {
            local_inbox_project_id = "";
        }
        if (skipped_project_ids.contains (dated_pages_project_id)) {
            dated_pages_project_id = "";
        }
    }

    public bool valid () {
        if (error != "") {
            return false;
        }
        return (version == "1.0" || version == Constants.BACKUP_VERSION) && (!_loaded || valid_links ());
    }
}
