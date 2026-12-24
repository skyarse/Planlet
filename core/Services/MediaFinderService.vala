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

public class Services.MediaFileEntry : GLib.Object {
    public string episode { get; set; default = ""; }
    public string name { get; set; default = ""; }
    public string path { get; set; default = ""; }
    public int64 size { get; set; default = 0; }

    public string display_label () {
        string ep = episode.strip ();
        if (ep != "") {
            return ep;
        }
        return name.strip ();
    }
}

public class Services.MediaTaskMatch : GLib.Object {
    public string uid { get; set; default = ""; }
    public string title { get; set; default = ""; }
    public string category { get; set; default = ""; }
    public string link { get; set; default = ""; }
    public string disk_folder_path { get; set; default = ""; }
    public Services.MediaFileEntry? next_file { get; set; default = null; }
    public Gee.ArrayList<Services.MediaFileEntry> unwatched_files { get; set; default = new Gee.ArrayList<Services.MediaFileEntry> (); }

    public bool has_folder {
        get {
            return disk_folder_path != "" || has_playable;
        }
    }

    public bool has_playable {
        get {
            return next_file != null && next_file.path != "";
        }
    }

    public bool has_link {
        get {
            return link != "" && Services.MediaFinderService.is_valid_endpoint_url (link);
        }
    }

    public string folder_display_name () {
        if (disk_folder_path != "") {
            return GLib.Path.get_basename (disk_folder_path);
        }
        if (next_file != null && next_file.path != "") {
            string parent = GLib.Path.get_dirname (next_file.path);
            if (parent != "." && parent != "") {
                return GLib.Path.get_basename (parent);
            }
        }
        return title;
    }
}

public class Services.MediaFinderService : GLib.Object {
    private const uint REQUEST_TIMEOUT_SECONDS = 6;
    private const int64 CACHE_TTL_US = 5 * 60 * 1000000LL;
    private const size_t MAX_RESPONSE_BYTES = 16 * 1024 * 1024;

    private static MediaFinderService? _instance;
    public static MediaFinderService get_default () {
        if (_instance == null) {
            _instance = new MediaFinderService ();
        }
        return _instance;
    }

    private Soup.Session? session = null;
    private Gee.HashMap<string, Services.MediaTaskMatch> matches_by_uid = new Gee.HashMap<string, Services.MediaTaskMatch> ();
    private GLib.Cancellable? active_cancellable = null;
    private int64 last_fetch_monotonic_us = 0;

    public bool is_loading { get; private set; default = false; }
    public string last_error { get; private set; default = ""; }
    public string last_updated_iso { get; private set; default = ""; }
    public int matched_count { get; private set; default = 0; }

    public signal void updated ();
    public signal void state_changed ();

    public static bool is_valid_endpoint_url (string raw_url) {
        string trimmed = raw_url.strip ();
        if (trimmed == "") {
            return false;
        }

        try {
            var uri = GLib.Uri.parse (trimmed, GLib.UriFlags.NONE);
            string scheme = uri.get_scheme ().down ();
            string? host = uri.get_host ();
            if (scheme != "http" && scheme != "https") {
                return false;
            }
            if (host == null || host.strip () == "") {
                return false;
            }
            return true;
        } catch (GLib.UriError e) {
            return false;
        }
    }

    public static string? resolve_local_path (string root_dir, string remote_rel_path) {
        string clean_root = root_dir.strip ();
        string clean_rel = remote_rel_path.strip ();

        if (clean_root == "" || clean_rel == "") {
            return null;
        }
        if (!clean_root.has_prefix ("/")) {
            return null;
        }
        if (clean_rel.has_prefix ("/") || clean_rel.contains ("\\")) {
            return null;
        }

        while (clean_root.length > 1 && clean_root.has_suffix ("/")) {
            clean_root = clean_root.substring (0, clean_root.length - 1);
        }

        var segments = new Gee.ArrayList<string> ();
        foreach (string part in clean_rel.split ("/")) {
            if (part == "" || part == ".") {
                continue;
            }
            if (part == "..") {
                return null;
            }
            segments.add (part);
        }

        if (segments.size == 0) {
            return null;
        }

        string root_base = GLib.Path.get_basename (clean_root);
        int start_idx = 0;
        if (clean_root != "/" && segments[0] == root_base) {
            start_idx = 1;
        }

        if (start_idx >= segments.size) {
            return clean_root;
        }

        var sb = new StringBuilder (clean_root);
        for (int i = start_idx; i < segments.size; i++) {
            if (!sb.str.has_suffix ("/")) {
                sb.append_c ('/');
            }
            sb.append (segments[i]);
        }

        string resolved = sb.str;
        string required_prefix = clean_root == "/" ? "/" : clean_root + "/";
        if (resolved != clean_root && !resolved.has_prefix (required_prefix)) {
            return null;
        }

        return resolved;
    }

    public static string format_file_size (int64 bytes) {
        if (bytes <= 0) {
            return "";
        }
        return GLib.format_size ((uint64) bytes);
    }

    public static string extract_first_http_url (string text) {
        if (text.strip () == "") {
            return "";
        }
        try {
            var regex = new GLib.Regex ("https?://[^\\s<>\"'\\)\\]]+", GLib.RegexCompileFlags.CASELESS);
            GLib.MatchInfo info;
            if (regex.match (text, 0, out info)) {
                string candidate = info.fetch (0);
                while (candidate.length > 0 && (
                    candidate.has_suffix (".") ||
                    candidate.has_suffix (",") ||
                    candidate.has_suffix (";") ||
                    candidate.has_suffix ("!") ||
                    candidate.has_suffix ("?")
                )) {
                    candidate = candidate.substring (0, candidate.length - 1);
                }
                if (is_valid_endpoint_url (candidate)) {
                    return candidate;
                }
            }
        } catch (GLib.RegexError e) {
            return "";
        }
        return "";
    }

    public static string url_host_display (string raw_url) {
        string trimmed = raw_url.strip ();
        if (trimmed == "") {
            return "";
        }
        try {
            var uri = GLib.Uri.parse (trimmed, GLib.UriFlags.NONE);
            string? host = uri.get_host ();
            if (host != null && host.strip () != "") {
                return host.strip ();
            }
        } catch (GLib.UriError e) {
            return "";
        }
        return "";
    }

    private static string json_opt_string (Json.Object obj, string key) {
        if (!obj.has_member (key) || obj.get_null_member (key)) {
            return "";
        }
        unowned Json.Node? node = obj.get_member (key);
        if (node == null || node.get_node_type () != Json.NodeType.VALUE || node.get_value_type () != typeof (string)) {
            return "";
        }
        string? val = node.get_string ();
        return val != null ? val.strip () : "";
    }

    private static int64 json_opt_int64 (Json.Object obj, string key) {
        if (!obj.has_member (key) || obj.get_null_member (key)) {
            return 0;
        }
        unowned Json.Node? node = obj.get_member (key);
        if (node == null || node.get_node_type () != Json.NodeType.VALUE) {
            return 0;
        }
        Type vt = node.get_value_type ();
        if (vt != typeof (int64) && vt != typeof (double)) {
            return 0;
        }
        return node.get_int ();
    }

    private static Services.MediaFileEntry? parse_file_entry (Json.Object obj) {
        string path = json_opt_string (obj, "path");
        if (path == "") {
            return null;
        }

        var entry = new Services.MediaFileEntry ();
        entry.path = path;
        entry.episode = json_opt_string (obj, "episode");
        entry.name = json_opt_string (obj, "name");
        if (entry.name == "") {
            entry.name = GLib.Path.get_basename (path);
        }
        entry.size = json_opt_int64 (obj, "size");
        return entry;
    }

    public static Gee.HashMap<string, Services.MediaTaskMatch> parse_index_json (string json_text, out string updated_at) throws GLib.Error {
        updated_at = "";
        var parser = new Json.Parser ();
        parser.load_from_data (json_text, -1);

        unowned Json.Node? root_node = parser.get_root ();
        if (root_node == null || root_node.get_node_type () != Json.NodeType.OBJECT) {
            throw new GLib.IOError.INVALID_DATA ("Media index root must be a JSON object");
        }

        unowned Json.Object root_obj = root_node.get_object ();
        updated_at = json_opt_string (root_obj, "updatedAt");

        if (!root_obj.has_member ("planletByUid") || root_obj.get_null_member ("planletByUid")) {
            throw new GLib.IOError.INVALID_DATA ("Missing planletByUid member in media index");
        }

        unowned Json.Node? map_node = root_obj.get_member ("planletByUid");
        if (map_node == null || map_node.get_node_type () != Json.NodeType.OBJECT) {
            throw new GLib.IOError.INVALID_DATA ("planletByUid must be a JSON object");
        }

        var result = new Gee.HashMap<string, Services.MediaTaskMatch> ();
        unowned Json.Object map_obj = map_node.get_object ();
        map_obj.foreach_member ((obj, uid, member_node) => {
            if (uid.strip () == "" || member_node == null || member_node.get_node_type () != Json.NodeType.OBJECT) {
                return;
            }

            unowned Json.Object entry_obj = member_node.get_object ();
            var match = new Services.MediaTaskMatch ();
            match.uid = uid;
            match.title = json_opt_string (entry_obj, "title");
            match.category = json_opt_string (entry_obj, "category");
            string parsed_link = json_opt_string (entry_obj, "link");
            if (is_valid_endpoint_url (parsed_link)) {
                match.link = parsed_link;
            }
            match.disk_folder_path = json_opt_string (entry_obj, "diskFolderPath");

            if (entry_obj.has_member ("nextFile") && !entry_obj.get_null_member ("nextFile")) {
                unowned Json.Node? next_node = entry_obj.get_member ("nextFile");
                if (next_node != null && next_node.get_node_type () == Json.NodeType.OBJECT) {
                    match.next_file = parse_file_entry (next_node.get_object ());
                }
            }

            if (entry_obj.has_member ("unwatchedFiles") && !entry_obj.get_null_member ("unwatchedFiles")) {
                unowned Json.Node? arr_node = entry_obj.get_member ("unwatchedFiles");
                if (arr_node != null && arr_node.get_node_type () == Json.NodeType.ARRAY) {
                    unowned Json.Array arr = arr_node.get_array ();
                    uint len = arr.get_length ();
                    for (uint i = 0; i < len; i++) {
                        unowned Json.Node? item_node = arr.get_element (i);
                        if (item_node != null && item_node.get_node_type () == Json.NodeType.OBJECT) {
                            var file_entry = parse_file_entry (item_node.get_object ());
                            if (file_entry != null) {
                                match.unwatched_files.add (file_entry);
                            }
                        }
                    }
                }
            }

            if (match.next_file == null && match.unwatched_files.size > 0) {
                match.next_file = match.unwatched_files[0];
            }

            if (match.has_folder || match.has_playable || match.has_link) {
                result[uid] = match;
            }
        });

        return result;
    }

    public bool is_enabled () {
        var settings = Services.Settings.get_default ();
        if (!settings.has_key ("media-finder-enabled")) {
            return false;
        }
        return settings.get_boolean ("media-finder-enabled");
    }

    public string get_endpoint_url () {
        var settings = Services.Settings.get_default ();
        if (!settings.has_key ("media-finder-url")) {
            return "";
        }
        return settings.get_string ("media-finder-url").strip ();
    }

    public string get_root_path () {
        var settings = Services.Settings.get_default ();
        if (!settings.has_key ("media-finder-root-path")) {
            return "";
        }
        return settings.get_string ("media-finder-root-path").strip ();
    }

    public string get_target_project_id () {
        var settings = Services.Settings.get_default ();
        if (!settings.has_key ("media-finder-project-id")) {
            return "";
        }
        return settings.get_string ("media-finder-project-id").strip ();
    }

    public bool applies_to_project (string project_id) {
        if (!is_enabled ()) {
            return false;
        }
        string target = get_target_project_id ();
        return target == "" || target == project_id;
    }

    private string get_api_key_file_path () {
        return GLib.Path.build_filename (
            Environment.get_user_data_dir (),
            "io.github.skyarse.Planlet",
            "media-finder.key"
        );
    }

    public string get_api_key () {
        string path = get_api_key_file_path ();
        if (!GLib.FileUtils.test (path, GLib.FileTest.IS_REGULAR)) {
            return "";
        }
        try {
            string contents;
            GLib.FileUtils.get_contents (path, out contents);
            return contents.strip ();
        } catch (Error e) {
            return "";
        }
    }

    public void set_api_key (string raw_key) {
        string path = get_api_key_file_path ();
        string trimmed = raw_key.strip ();

        if (trimmed == "") {
            if (GLib.FileUtils.test (path, GLib.FileTest.EXISTS)) {
                GLib.FileUtils.remove (path);
            }
            return;
        }

        string parent_dir = GLib.Path.get_dirname (path);
        GLib.DirUtils.create_with_parents (parent_dir, 0700);
        try {
            GLib.FileUtils.set_contents (path, trimmed);
            Posix.chmod (path, 0600);
        } catch (Error e) {
            Services.LogService.get_default ().warn ("MediaFinder", "Failed to save API key: %s".printf (e.message));
        }
    }

    public Services.MediaTaskMatch? get_match_for_item (Objects.Item? item) {
        if (item == null || item.completed || !is_enabled ()) {
            return null;
        }
        if (!applies_to_project (item.project_id)) {
            return null;
        }

        bool has_root = get_root_path () != "";
        if (matches_by_uid.has_key (item.id)) {
            var cached = matches_by_uid[item.id];
            bool local_ready = has_root && (cached.has_folder || cached.has_playable);
            if (local_ready) {
                if (!cached.has_link && item.description != null && item.description != "") {
                    string fallback_url = extract_first_http_url (item.description);
                    if (fallback_url != "") {
                        cached.link = fallback_url;
                    }
                }
                return cached;
            }
            if (cached.has_link) {
                var online_only = new Services.MediaTaskMatch ();
                online_only.uid = cached.uid;
                online_only.title = cached.title;
                online_only.category = cached.category;
                online_only.link = cached.link;
                return online_only;
            }
        }

        if (item.description != null && item.description != "") {
            string desc_url = extract_first_http_url (item.description);
            if (desc_url != "") {
                var fallback = new Services.MediaTaskMatch ();
                fallback.uid = item.id;
                fallback.title = item.content;
                fallback.link = desc_url;
                return fallback;
            }
        }

        return null;
    }

    public void clear_cache () {
        matches_by_uid.clear ();
        matched_count = 0;
        last_fetch_monotonic_us = 0;
        last_error = "";
        last_updated_iso = "";
        updated ();
        state_changed ();
    }

    private Soup.Session ensure_session () {
        if (session == null) {
            session = new Soup.Session ();
            session.timeout = REQUEST_TIMEOUT_SECONDS;
        }
        return session;
    }

    public async bool refresh_async (bool force = false) {
        if (!is_enabled ()) {
            if (matches_by_uid.size > 0 || last_error != "" || is_loading) {
                is_loading = false;
                clear_cache ();
            }
            return false;
        }

        string url = get_endpoint_url ();
        if (!is_valid_endpoint_url (url)) {
            last_error = _("Enter a valid HTTP or HTTPS endpoint URL");
            state_changed ();
            return false;
        }

        int64 now_us = GLib.get_monotonic_time ();
        if (!force && last_fetch_monotonic_us > 0 && (now_us - last_fetch_monotonic_us) < CACHE_TTL_US && matches_by_uid.size > 0) {
            return true;
        }

        if (is_loading) {
            if (!force) {
                return false;
            }
            if (active_cancellable != null) {
                active_cancellable.cancel ();
            }
        }

        var cancellable = new GLib.Cancellable ();
        active_cancellable = cancellable;
        is_loading = true;
        last_error = "";
        state_changed ();

        try {
            var msg = new Soup.Message ("GET", url);
            if (msg == null) {
                throw new GLib.IOError.INVALID_ARGUMENT (_("Invalid endpoint URL"));
            }

            msg.request_headers.replace ("Accept", "application/json");
            msg.request_headers.replace ("User-Agent", Constants.SOUP_USER_AGENT);

            string api_key = get_api_key ();
            if (api_key != "") {
                msg.request_headers.replace ("X-Api-Key", api_key);
            }

            var bytes = yield ensure_session ().send_and_read_async (msg, Priority.DEFAULT, cancellable);
            if (cancellable.is_cancelled ()) {
                return false;
            }

            if (msg.status_code != Soup.Status.OK) {
                throw new GLib.IOError.FAILED (_("Server returned HTTP %u").printf (msg.status_code));
            }

            if (bytes.get_size () > MAX_RESPONSE_BYTES) {
                throw new GLib.IOError.FAILED (_("Response exceeds maximum supported size"));
            }

            unowned uint8[] raw = bytes.get_data ();
            if (raw.length == 0) {
                throw new GLib.IOError.INVALID_DATA (_("Empty response from media endpoint"));
            }
            var sb = new StringBuilder.sized (raw.length + 1);
            sb.append_len ((string) raw, raw.length);

            string updated_at;
            var parsed = parse_index_json (sb.str, out updated_at);

            matches_by_uid = parsed;
            matched_count = parsed.size;
            last_fetch_monotonic_us = GLib.get_monotonic_time ();
            last_updated_iso = updated_at != "" ? updated_at : new GLib.DateTime.now_local ().format ("%H:%M");
            last_error = "";

            Services.LogService.get_default ().info ("MediaFinder", "Loaded %d matched media tasks".printf (matched_count));
            updated ();
            return true;
        } catch (Error e) {
            if (e is GLib.IOError.CANCELLED) {
                return false;
            }
            last_error = e.message;
            Services.LogService.get_default ().warn ("MediaFinder", "Refresh failed: %s".printf (e.message));
            return false;
        } finally {
            if (active_cancellable == cancellable) {
                active_cancellable = null;
                is_loading = false;
                state_changed ();
            }
        }
    }

    private void send_open_error_toast (string local_path, string? detail = null) {
        bool in_flatpak = GLib.FileUtils.test ("/.flatpak-info", GLib.FileTest.EXISTS);
        string msg;
        if (in_flatpak) {
            msg = _("Cannot access %s (check mount and Flatpak folder access)").printf (GLib.Path.get_basename (local_path));
        } else if (detail != null && detail != "") {
            msg = _("Cannot open %s: %s").printf (GLib.Path.get_basename (local_path), detail);
        } else {
            msg = _("Path not found: %s").printf (local_path);
        }

        Services.EventBus.get_default ().send_toast (
            Util.get_default ().create_toast (msg, 4)
        );
    }

    public async void open_file_async (Gtk.Window? parent, string remote_rel_path) {
        string? local_path = resolve_local_path (get_root_path (), remote_rel_path);
        if (local_path == null) {
            Services.EventBus.get_default ().send_toast (
                Util.get_default ().create_toast (_("Invalid local media path configuration"), 3)
            );
            return;
        }

        var file = GLib.File.new_for_path (local_path);
        try {
            yield file.query_info_async (
                GLib.FileAttribute.STANDARD_TYPE,
                GLib.FileQueryInfoFlags.NONE,
                Priority.DEFAULT,
                null
            );
        } catch (Error e) {
            send_open_error_toast (local_path, e.message);
            return;
        }

        var launcher = new Gtk.FileLauncher (file);
        try {
            yield launcher.launch (parent, null);
        } catch (Error e) {
            if (!(e is Gtk.DialogError.DISMISSED)) {
                send_open_error_toast (local_path, e.message);
            }
        }
    }

    public async void open_folder_async (Gtk.Window? parent, string remote_folder_path, string? highlight_rel_path = null) {
        string root = get_root_path ();

        if (highlight_rel_path != null && highlight_rel_path.strip () != "") {
            string? highlight_local = resolve_local_path (root, highlight_rel_path);
            if (highlight_local != null) {
                var highlight_file = GLib.File.new_for_path (highlight_local);
                bool file_ready = false;
                try {
                    yield highlight_file.query_info_async (
                        GLib.FileAttribute.STANDARD_TYPE,
                        GLib.FileQueryInfoFlags.NONE,
                        Priority.DEFAULT,
                        null
                    );
                    file_ready = true;
                } catch (Error e) {
                    file_ready = false;
                }

                if (file_ready) {
                    var file_launcher = new Gtk.FileLauncher (highlight_file);
                    try {
                        yield file_launcher.open_containing_folder (parent, null);
                        return;
                    } catch (Error e) {
                        if (e is Gtk.DialogError.DISMISSED) {
                            return;
                        }
                        Services.LogService.get_default ().debug ("MediaFinder", "open_containing_folder fallback: %s".printf (e.message));
                    }
                }
            }
        }

        string effective_folder = remote_folder_path.strip ();
        if (effective_folder == "" && highlight_rel_path != null && highlight_rel_path.strip () != "") {
            string parent_rel = GLib.Path.get_dirname (highlight_rel_path.strip ());
            if (parent_rel != "." && parent_rel != "") {
                effective_folder = parent_rel;
            }
        }

        string? folder_local = resolve_local_path (root, effective_folder);
        if (folder_local == null) {
            Services.EventBus.get_default ().send_toast (
                Util.get_default ().create_toast (_("Invalid local media path configuration"), 3)
            );
            return;
        }

        var dir_file = GLib.File.new_for_path (folder_local);
        try {
            yield dir_file.query_info_async (
                GLib.FileAttribute.STANDARD_TYPE,
                GLib.FileQueryInfoFlags.NONE,
                Priority.DEFAULT,
                null
            );
        } catch (Error e) {
            send_open_error_toast (folder_local, e.message);
            return;
        }

        var dir_launcher = new Gtk.FileLauncher (dir_file);
        try {
            yield dir_launcher.launch (parent, null);
        } catch (Error e) {
            if (!(e is Gtk.DialogError.DISMISSED)) {
                send_open_error_toast (folder_local, e.message);
            }
        }
    }

    public async void open_link_async (Gtk.Window? parent, string raw_url) {
        string url = raw_url.strip ();
        if (!is_valid_endpoint_url (url)) {
            return;
        }

        var launcher = new Gtk.UriLauncher (url);
        try {
            yield launcher.launch (parent, null);
        } catch (Error e) {
            if (e is Gtk.DialogError.DISMISSED) {
                return;
            }
            try {
                GLib.AppInfo.launch_default_for_uri (url, null);
            } catch (Error fallback_error) {
                Services.EventBus.get_default ().send_toast (
                    Util.get_default ().create_toast (fallback_error.message, 4)
                );
            }
        }
    }
}
