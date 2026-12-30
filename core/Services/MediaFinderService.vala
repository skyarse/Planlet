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
    public bool is_absolute_path { get; set; default = false; }
    public int64 sortbox_id { get; set; default = 0; }
    public string sortbox_page { get; set; default = ""; }
    public string sortbox_folder { get; set; default = ""; }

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
    public bool is_absolute_folder { get; set; default = false; }
    public bool is_sortbox { get; set; default = false; }
    public Services.MediaFileEntry? next_file { get; set; default = null; }
    public Gee.ArrayList<Services.MediaFileEntry> unwatched_files { get; set; default = new Gee.ArrayList<Services.MediaFileEntry> (); }

    public bool has_folder {
        get {
            if (is_sortbox) {
                return next_file != null && next_file.sortbox_id > 0;
            }
            return disk_folder_path != "" || has_playable;
        }
    }

    public bool has_playable {
        get {
            if (is_sortbox) {
                return next_file != null && next_file.sortbox_id > 0;
            }
            return next_file != null && next_file.path != "";
        }
    }

    public bool has_episodes {
        get { return has_playable || unwatched_files.size > 0; }
    }

    public bool needs_episode_menu {
        get { return has_episodes && (!has_playable || unwatched_files.size > 1); }
    }

    public bool has_link {
        get {
            return link != "" && Services.MediaFinderService.is_valid_endpoint_url (link);
        }
    }

    public string folder_display_name () {
        if (is_sortbox) {
            if (next_file != null && next_file.sortbox_folder.strip () != "") {
                return next_file.sortbox_folder.strip ();
            }
            return _("Sortbox");
        }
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

public class Services.LocalMediaFile : GLib.Object {
    public string full_path { get; set; default = ""; }
    public string folder_path { get; set; default = ""; }
    public string name { get; set; default = ""; }
    public string norm_base { get; set; default = ""; }
    public string norm_folder { get; set; default = ""; }
    public int64 size { get; set; default = 0; }
    public int64 mtime { get; set; default = 0; }
}

public class Services.MediaFinderService : GLib.Object {
    private const uint REQUEST_TIMEOUT_SECONDS = 6;
    private const uint SORTBOX_TIMEOUT_SECONDS = 2;
    private const int64 CACHE_TTL_US = 5 * 60 * 1000000LL;
    private const size_t MAX_RESPONSE_BYTES = 16 * 1024 * 1024;
    private const uint32 MAX_SORTBOX_RESPONSE_BYTES = 900 * 1024;
    private const int MAX_LOCAL_SCAN_DEPTH = 2;
    private const int MAX_LOCAL_SCAN_FILES = 4000;

    private static MediaFinderService? _instance;
    public static MediaFinderService get_default () {
        if (_instance == null) {
            _instance = new MediaFinderService ();
        }
        return _instance;
    }

    private Soup.Session? session = null;
    private Gee.HashMap<string, Services.MediaTaskMatch> remote_matches_by_uid = new Gee.HashMap<string, Services.MediaTaskMatch> ();
    private Gee.HashMap<string, Services.MediaTaskMatch> sortbox_matches_by_uid = new Gee.HashMap<string, Services.MediaTaskMatch> ();
    private Gee.HashMap<string, Services.MediaTaskMatch> local_matches_by_uid = new Gee.HashMap<string, Services.MediaTaskMatch> ();
    private GLib.Cancellable? active_cancellable = null;
    private int64 last_fetch_monotonic_us = 0;

    public bool is_loading { get; private set; default = false; }
    public string last_error { get; private set; default = ""; }
    public string last_updated_iso { get; private set; default = ""; }
    public int matched_count { get; private set; default = 0; }
    public int remote_matched_count { get; private set; default = 0; }
    public int sortbox_matched_count { get; private set; default = 0; }
    public int local_matched_count { get; private set; default = 0; }
    public bool sortbox_connected { get; private set; default = false; }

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

    public static string extract_episode_hint (string filename) {
        string s = filename.strip ();
        if (s == "") {
            return "";
        }
        try {
            GLib.MatchInfo m;
            var re_se = new GLib.Regex ("\\b(S\\d{1,2}E\\d{1,3})\\b", GLib.RegexCompileFlags.CASELESS);
            if (re_se.match (s, 0, out m)) {
                return m.fetch (1).up ();
            }
            var re_ru = new GLib.Regex ("(\\d{1,2}\\s+сезон\\s+\\d{1,3}\\s+серия|\\d{1,3}\\s+серия)", GLib.RegexCompileFlags.CASELESS);
            if (re_ru.match (s, 0, out m)) {
                return m.fetch (1);
            }
        } catch (GLib.RegexError e) {
            return "";
        }
        return "";
    }

    public static bool is_video_filename (string name) {
        string low = name.down ();
        return low.has_suffix (".mkv") ||
               low.has_suffix (".mp4") ||
               low.has_suffix (".avi") ||
               low.has_suffix (".m4v") ||
               low.has_suffix (".webm") ||
               low.has_suffix (".mov") ||
               low.has_suffix (".ts");
    }

    public static string normalize_match_text (string raw) {
        string lowered = raw.down ().replace ("ё", "е");
        var sb = new StringBuilder ();
        bool prev_space = true;
        unichar c;
        int idx = 0;
        while (lowered.get_next_char (ref idx, out c)) {
            if (c.isalnum ()) {
                sb.append_unichar (c);
                prev_space = false;
            } else if (!prev_space) {
                sb.append_c (' ');
                prev_space = true;
            }
        }
        return sb.str.strip ();
    }

    public static string strip_task_episode_suffix (string summary) {
        string raw = summary.strip ();
        if (raw == "") {
            return "";
        }
        try {
            var re_se = new GLib.Regex ("\\s*[-–—]\\s*S\\d{1,2}E\\d{1,3}[\\s\\S]*$", GLib.RegexCompileFlags.CASELESS);
            string stripped = re_se.replace (raw, -1, 0, "");
            if (stripped != raw) {
                return stripped.strip ();
            }
            var re_ep = new GLib.Regex ("\\s*[-–—]\\s*\\(?\\s*[\\d,\\s–—-]+?\\s*\\)?\\s*(?:сери[яий]|эпизод\\w*|ep\\.?)\\s*$", GLib.RegexCompileFlags.CASELESS);
            stripped = re_ep.replace (raw, -1, 0, "");
            if (stripped != raw) {
                return stripped.strip ();
            }
        } catch (GLib.RegexError e) {
            return raw;
        }
        return raw;
    }

    public static string strip_filename_noise (string filename) {
        string base_name = filename.strip ();
        int dot = base_name.last_index_of_char ('.');
        if (dot > 0) {
            base_name = base_name.substring (0, dot);
        }
        try {
            var re_copy = new GLib.Regex ("(?:\\s*\\(\\d+\\)|\\s*\\[\\d+\\]|\\s+\\d{1,3})+$");
            base_name = re_copy.replace (base_name, -1, 0, "");
        } catch (GLib.RegexError e) {
            return base_name;
        }
        return base_name.strip ();
    }

    public static string extract_url_slug_norm (string raw_url) {
        if (!is_valid_endpoint_url (raw_url)) {
            return "";
        }
        try {
            var re_rel = new GLib.Regex ("/release/([^/?#]+)", GLib.RegexCompileFlags.CASELESS);
            GLib.MatchInfo m;
            if (re_rel.match (raw_url, 0, out m)) {
                return normalize_match_text (m.fetch (1));
            }
            var re_vost = new GLib.Regex ("/tip/[^/]+/\\d+-([^/?#.]+)", GLib.RegexCompileFlags.CASELESS);
            if (re_vost.match (raw_url, 0, out m)) {
                return normalize_match_text (m.fetch (1));
            }
        } catch (GLib.RegexError e) {
            return "";
        }
        return "";
    }

    public static bool local_file_matches_task (string title_norm, string slug_norm, Services.LocalMediaFile file) {
        if (file.norm_base == "" && file.norm_folder == "") {
            return false;
        }
        if (title_norm.char_count () >= 5) {
            if (file.norm_base == title_norm || file.norm_folder == title_norm) {
                return true;
            }
            if (file.norm_base.has_prefix (title_norm + " ") || file.norm_folder.has_prefix (title_norm + " ")) {
                return true;
            }
            // Handle browser-truncated filenames (e.g. 64-char AnimeVost downloads).
            if (file.norm_base.char_count () >= 18 && title_norm.has_prefix (file.norm_base)) {
                return true;
            }
            if (title_norm.char_count () >= 12 && (title_norm in file.norm_base || title_norm in file.norm_folder)) {
                return true;
            }
        }
        if (slug_norm.char_count () >= 8) {
            if (slug_norm in file.norm_base || slug_norm in file.norm_folder) {
                return true;
            }
            // Handle truncated Romaji tail inside filenames.
            if (slug_norm.char_count () >= 18) {
                string slug_prefix = slug_norm.substring (0, slug_norm.index_of_nth_char (16));
                if (slug_prefix in file.norm_base || slug_prefix in file.norm_folder) {
                    return true;
                }
            }
        }
        return false;
    }

    public static Services.MediaTaskMatch? match_task_to_local_files (
        string uid,
        string summary,
        string link,
        Gee.ArrayList<Services.LocalMediaFile> scanned_files
    ) {
        if (scanned_files.size == 0) {
            return null;
        }
        string clean_title = strip_task_episode_suffix (summary);
        string title_norm = normalize_match_text (clean_title);
        string slug_norm = extract_url_slug_norm (link);
        if (title_norm.char_count () < 5 && slug_norm.char_count () < 8) {
            return null;
        }

        var hits = new Gee.ArrayList<Services.LocalMediaFile> ();
        foreach (var f in scanned_files) {
            if (local_file_matches_task (title_norm, slug_norm, f)) {
                hits.add (f);
            }
        }
        if (hits.size == 0) {
            return null;
        }

        hits.sort ((a, b) => {
            if (a.mtime != b.mtime) {
                return a.mtime > b.mtime ? -1 : 1;
            }
            return strcmp (b.name, a.name);
        });

        var match = new Services.MediaTaskMatch ();
        match.uid = uid;
        match.title = clean_title;
        match.link = is_valid_endpoint_url (link) ? link : "";
        match.disk_folder_path = hits[0].folder_path;
        match.is_absolute_folder = true;

        foreach (var h in hits) {
            var entry = new Services.MediaFileEntry ();
            entry.name = h.name;
            entry.episode = extract_episode_hint (h.name);
            entry.path = h.full_path;
            entry.size = h.size;
            entry.is_absolute_path = true;
            match.unwatched_files.add (entry);
        }
        match.next_file = match.unwatched_files[0];
        return match;
    }

    public static GLib.Bytes encode_ipc_frame (string json_payload) throws GLib.Error {
        unowned uint8[] body = json_payload.data;
        var mem = new GLib.MemoryOutputStream.resizable ();
        var dos = new GLib.DataOutputStream (mem);
        dos.byte_order = GLib.DataStreamByteOrder.HOST_ENDIAN;
        dos.put_uint32 ((uint32) body.length);
        if (body.length > 0) {
            size_t written = 0;
            dos.write_all (body, out written);
        }
        dos.close ();
        return mem.steal_as_bytes ();
    }

    public static uint32 decode_ipc_length (uint8[] header) throws GLib.Error {
        if (header.length < 4) {
            throw new GLib.IOError.INVALID_DATA ("IPC header shorter than 4 bytes");
        }
        var dis = new GLib.DataInputStream (new GLib.MemoryInputStream.from_bytes (new GLib.Bytes (header[0:4])));
        dis.byte_order = GLib.DataStreamByteOrder.HOST_ENDIAN;
        return dis.read_uint32 ();
    }

    public static Services.MediaTaskMatch? parse_sortbox_list_response (
        string uid,
        string title,
        string page_url,
        string json_text
    ) throws GLib.Error {
        var parser = new Json.Parser ();
        parser.load_from_data (json_text, -1);

        unowned Json.Node? root_node = parser.get_root ();
        if (root_node == null || root_node.get_node_type () != Json.NodeType.OBJECT) {
            return null;
        }
        unowned Json.Object root_obj = root_node.get_object ();
        if (!json_opt_bool (root_obj, "ok")) {
            return null;
        }
        if (!root_obj.has_member ("files") || root_obj.get_null_member ("files")) {
            return null;
        }
        unowned Json.Node? files_node = root_obj.get_member ("files");
        if (files_node == null || files_node.get_node_type () != Json.NodeType.ARRAY) {
            return null;
        }

        var match = new Services.MediaTaskMatch ();
        match.uid = uid;
        match.title = title;
        match.link = is_valid_endpoint_url (page_url) ? page_url : "";
        match.is_sortbox = true;

        unowned Json.Array arr = files_node.get_array ();
        uint len = arr.get_length ();
        for (uint i = 0; i < len; i++) {
            unowned Json.Node? item_node = arr.get_element (i);
            if (item_node == null || item_node.get_node_type () != Json.NodeType.OBJECT) {
                continue;
            }
            unowned Json.Object item_obj = item_node.get_object ();
            int64 id = json_opt_int64 (item_obj, "id");
            bool available = json_opt_bool (item_obj, "available");
            if (id <= 0 || !available) {
                continue;
            }
            var entry = new Services.MediaFileEntry ();
            entry.sortbox_id = id;
            entry.name = json_opt_string (item_obj, "name");
            entry.episode = extract_episode_hint (entry.name);
            entry.sortbox_folder = json_opt_string (item_obj, "folder");
            string entry_page = json_opt_string (item_obj, "page");
            entry.sortbox_page = entry_page != "" ? entry_page : page_url;
            match.unwatched_files.add (entry);
        }

        if (match.unwatched_files.size == 0) {
            return null;
        }
        match.next_file = match.unwatched_files[0];
        return match;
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

    private static bool json_opt_bool (Json.Object obj, string key) {
        if (!obj.has_member (key) || obj.get_null_member (key)) {
            return false;
        }
        unowned Json.Node? node = obj.get_member (key);
        if (node == null || node.get_node_type () != Json.NodeType.VALUE || node.get_value_type () != typeof (bool)) {
            return false;
        }
        return node.get_boolean ();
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

            // Older indexes omit nextFile. An explicit null means the next episode is missing.
            if (!entry_obj.has_member ("nextFile") && match.unwatched_files.size > 0) {
                match.next_file = match.unwatched_files[0];
            }
            if (match.has_playable) {
                bool listed = false;
                foreach (var entry in match.unwatched_files) {
                    if (entry.path == match.next_file.path) {
                        listed = true;
                        break;
                    }
                }
                if (!listed) {
                    match.unwatched_files.insert (0, match.next_file);
                }
            }

            if (match.has_folder || match.has_episodes || match.has_link) {
                result[uid] = match;
            }
        });

        return result;
    }

    public static string? find_sortbox_socket_path () {
        string[] candidates = {
            GLib.Path.build_filename (Environment.get_home_dir (), ".local", "share", "downloads-triage", "daemon.sock"),
            GLib.Path.build_filename (Environment.get_user_runtime_dir (), "downloads-triage.sock"),
            GLib.Path.build_filename (Environment.get_user_runtime_dir (), "app", "net.skyarse.DownloadsTriage", "daemon.sock"),
            GLib.Path.build_filename (Environment.get_user_data_dir (), "downloads-triage", "daemon.sock")
        };

        foreach (string path in candidates) {
            if (path == "") {
                continue;
            }
            var f = GLib.File.new_for_path (path);
            if (f.query_file_type (GLib.FileQueryInfoFlags.NONE) == GLib.FileType.SPECIAL) {
                return path;
            }
        }
        return null;
    }

    public bool is_enabled () {
        var settings = Services.Settings.get_default ();
        if (!settings.has_key ("media-finder-enabled")) {
            return false;
        }
        return settings.get_boolean ("media-finder-enabled");
    }

    public bool is_sortbox_enabled () {
        var settings = Services.Settings.get_default ();
        if (!settings.has_key ("media-finder-sortbox-enabled")) {
            return false;
        }
        return settings.get_boolean ("media-finder-sortbox-enabled");
    }

    public string[] get_local_folders () {
        var settings = Services.Settings.get_default ();
        if (!settings.has_key ("media-finder-local-folders")) {
            return {};
        }
        return settings.settings.get_strv ("media-finder-local-folders");
    }

    public void add_local_folder (string folder_path) {
        string trimmed = folder_path.strip ();
        if (trimmed == "" || !trimmed.has_prefix ("/")) {
            return;
        }
        var current = get_local_folders ();
        foreach (string existing in current) {
            if (existing == trimmed) {
                return;
            }
        }
        string[] updated_list = {};
        foreach (string existing in current) {
            updated_list += existing;
        }
        updated_list += trimmed;
        Services.Settings.get_default ().settings.set_strv ("media-finder-local-folders", updated_list);
    }

    public void remove_local_folder (string folder_path) {
        var current = get_local_folders ();
        string[] updated_list = {};
        foreach (string existing in current) {
            if (existing != folder_path) {
                updated_list += existing;
            }
        }
        Services.Settings.get_default ().settings.set_strv ("media-finder-local-folders", updated_list);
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

    private bool has_remote_local_match (string uid) {
        if (get_root_path () == "" || !remote_matches_by_uid.has_key (uid)) {
            return false;
        }
        var m = remote_matches_by_uid[uid];
        return m.has_folder || m.has_episodes;
    }

    public Services.MediaTaskMatch? get_match_for_item (Objects.Item? item) {
        if (item == null || item.completed || !is_enabled ()) {
            return null;
        }
        if (!applies_to_project (item.project_id)) {
            return null;
        }

        // Priority 1: External JSON index local files
        if (has_remote_local_match (item.id)) {
            var remote = remote_matches_by_uid[item.id];
            if (!remote.has_link && item.description != null && item.description != "") {
                string fallback_url = extract_first_http_url (item.description);
                if (fallback_url != "") {
                    remote.link = fallback_url;
                }
            }
            return remote;
        }

        // Priority 2: Sortbox (Disassembly Downloads) tracked files
        if (sortbox_matches_by_uid.has_key (item.id)) {
            return sortbox_matches_by_uid[item.id];
        }

        // Priority 3: Local fallback folders match
        if (local_matches_by_uid.has_key (item.id)) {
            return local_matches_by_uid[item.id];
        }

        // Priority 4: Online link fallback (from remote JSON or task description)
        if (remote_matches_by_uid.has_key (item.id)) {
            var cached = remote_matches_by_uid[item.id];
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
        remote_matches_by_uid.clear ();
        sortbox_matches_by_uid.clear ();
        local_matches_by_uid.clear ();
        matched_count = 0;
        remote_matched_count = 0;
        sortbox_matched_count = 0;
        local_matched_count = 0;
        sortbox_connected = false;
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

    private async string sortbox_ipc_request_async (string socket_path, string request_json, GLib.Cancellable? cancellable) throws GLib.Error {
        var addr = new GLib.UnixSocketAddress (socket_path);
        var client = new GLib.SocketClient ();
        client.timeout = SORTBOX_TIMEOUT_SECONDS;
        var conn = yield client.connect_async (addr, cancellable);
        try {
            var frame = encode_ipc_frame (request_json);
            size_t written = 0;
            yield conn.get_output_stream ().write_all_async (frame.get_data (), Priority.DEFAULT, cancellable, out written);
            yield conn.get_output_stream ().flush_async (Priority.DEFAULT, cancellable);

            uint8[] hdr = new uint8[4];
            size_t hdr_read = 0;
            yield conn.get_input_stream ().read_all_async (hdr, Priority.DEFAULT, cancellable, out hdr_read);
            if (hdr_read < 4) {
                throw new GLib.IOError.FAILED ("Truncated Sortbox IPC header");
            }
            uint32 resp_len = decode_ipc_length (hdr);
            if (resp_len == 0 || resp_len > MAX_SORTBOX_RESPONSE_BYTES) {
                throw new GLib.IOError.INVALID_DATA ("Invalid Sortbox IPC response size");
            }

            uint8[] body = new uint8[resp_len];
            size_t body_read = 0;
            yield conn.get_input_stream ().read_all_async (body, Priority.DEFAULT, cancellable, out body_read);
            if (body_read < resp_len) {
                throw new GLib.IOError.FAILED ("Truncated Sortbox IPC body");
            }

            var sb = new StringBuilder.sized (body.length + 1);
            sb.append_len ((string) body, body.length);
            return sb.str;
        } finally {
            try {
                yield conn.close_async (Priority.DEFAULT, null);
            } catch (Error close_err) {
                debug ("Sortbox socket close ignored: %s\n", close_err.message);
            }
        }
    }

    private static string build_sortbox_action_json (string action, string page, int64 id = 0) {
        var builder = new Json.Builder ();
        builder.begin_object ();
        builder.set_member_name ("action");
        builder.add_string_value (action);
        builder.set_member_name ("page");
        builder.add_string_value (page);
        if (id > 0) {
            builder.set_member_name ("id");
            builder.add_int_value (id);
        }
        builder.end_object ();
        var gen = new Json.Generator ();
        gen.set_root (builder.get_root ());
        return gen.to_data (null);
    }

    private Gee.ArrayList<Objects.Item> collect_target_items () {
        var list = new Gee.ArrayList<Objects.Item> ();
        foreach (var item in Services.Store.instance ().items) {
            if (item.completed || item.is_deleted || item.is_trash) {
                continue;
            }
            if (!applies_to_project (item.project_id)) {
                continue;
            }
            list.add (item);
        }
        return list;
    }

    private string resolve_item_link (Objects.Item item) {
        if (remote_matches_by_uid.has_key (item.id) && remote_matches_by_uid[item.id].has_link) {
            return remote_matches_by_uid[item.id].link;
        }
        if (item.description != null && item.description != "") {
            return extract_first_http_url (item.description);
        }
        return "";
    }

    private async void refresh_sortbox_async (Gee.ArrayList<Objects.Item> items, GLib.Cancellable? cancellable) {
        var next_map = new Gee.HashMap<string, Services.MediaTaskMatch> ();
        if (!is_sortbox_enabled ()) {
            sortbox_matches_by_uid = next_map;
            sortbox_matched_count = 0;
            sortbox_connected = false;
            return;
        }

        string? socket_path = find_sortbox_socket_path ();
        if (socket_path == null) {
            sortbox_matches_by_uid = next_map;
            sortbox_matched_count = 0;
            sortbox_connected = false;
            return;
        }

        bool any_success = false;
        var response_by_url = new Gee.HashMap<string, string> ();

        foreach (var item in items) {
            if (cancellable != null && cancellable.is_cancelled ()) {
                return;
            }
            if (has_remote_local_match (item.id)) {
                continue;
            }
            string page_url = resolve_item_link (item);
            if (page_url == "") {
                continue;
            }

            string? raw_resp = null;
            if (response_by_url.has_key (page_url)) {
                raw_resp = response_by_url[page_url];
            } else {
                try {
                    string req = build_sortbox_action_json ("list_downloads", page_url);
                    raw_resp = yield sortbox_ipc_request_async (socket_path, req, cancellable);
                    response_by_url[page_url] = raw_resp;
                    any_success = true;
                } catch (Error e) {
                    if (e is GLib.IOError.CANCELLED) {
                        return;
                    }
                    Services.LogService.get_default ().debug ("MediaFinder", "Sortbox IPC unavailable: %s".printf (e.message));
                    sortbox_matches_by_uid = next_map;
                    sortbox_matched_count = 0;
                    sortbox_connected = false;
                    return;
                }
            }

            if (raw_resp != null) {
                try {
                    var parsed = parse_sortbox_list_response (item.id, item.content, page_url, raw_resp);
                    if (parsed != null) {
                        next_map[item.id] = parsed;
                    }
                } catch (Error parse_err) {
                    Services.LogService.get_default ().debug ("MediaFinder", "Sortbox response parse error: %s".printf (parse_err.message));
                }
            }
        }

        // If no candidate items needed querying, ping Sortbox once so status reflects availability.
        if (!any_success) {
            try {
                string ping = build_sortbox_action_json ("list_downloads", "");
                string resp = yield sortbox_ipc_request_async (socket_path, ping, cancellable);
                if ("\"ok\":true" in resp || "\"ok\": true" in resp) {
                    any_success = true;
                }
            } catch (Error e) {
                any_success = false;
            }
        }

        sortbox_matches_by_uid = next_map;
        sortbox_matched_count = next_map.size;
        sortbox_connected = any_success;
    }

    private async void scan_directory_recursive_async (
        GLib.File dir,
        int depth,
        Gee.ArrayList<Services.LocalMediaFile> out_files,
        GLib.Cancellable? cancellable
    ) {
        if (depth > MAX_LOCAL_SCAN_DEPTH || out_files.size >= MAX_LOCAL_SCAN_FILES) {
            return;
        }
        string? dir_path = dir.get_path ();
        if (dir_path == null) {
            return;
        }
        string folder_norm = normalize_match_text (GLib.Path.get_basename (dir_path));

        try {
            var enumerator = yield dir.enumerate_children_async (
                GLib.FileAttribute.STANDARD_NAME + "," +
                GLib.FileAttribute.STANDARD_TYPE + "," +
                GLib.FileAttribute.STANDARD_SIZE + "," +
                GLib.FileAttribute.TIME_MODIFIED,
                GLib.FileQueryInfoFlags.NOFOLLOW_SYMLINKS,
                Priority.LOW,
                cancellable
            );

            var subdirs = new Gee.ArrayList<GLib.File> ();
            while (out_files.size < MAX_LOCAL_SCAN_FILES) {
                var infos = yield enumerator.next_files_async (64, Priority.LOW, cancellable);
                if (infos.length () == 0) {
                    break;
                }
                foreach (var info in infos) {
                    string name = info.get_name ();
                    if (name.has_prefix (".")) {
                        continue;
                    }
                    var ftype = info.get_file_type ();
                    if (ftype == GLib.FileType.DIRECTORY && depth < MAX_LOCAL_SCAN_DEPTH) {
                        subdirs.add (dir.get_child (name));
                    } else if (ftype == GLib.FileType.REGULAR && is_video_filename (name)) {
                        var scanned = new Services.LocalMediaFile ();
                        scanned.full_path = GLib.Path.build_filename (dir_path, name);
                        scanned.folder_path = dir_path;
                        scanned.name = name;
                        scanned.norm_base = normalize_match_text (strip_filename_noise (name));
                        scanned.norm_folder = depth > 0 ? folder_norm : "";
                        scanned.size = info.get_size ();
                        scanned.mtime = (int64) info.get_attribute_uint64 (GLib.FileAttribute.TIME_MODIFIED);
                        out_files.add (scanned);
                        if (out_files.size >= MAX_LOCAL_SCAN_FILES) {
                            break;
                        }
                    }
                }
            }
            yield enumerator.close_async (Priority.LOW, cancellable);

            foreach (var sub in subdirs) {
                if (cancellable != null && cancellable.is_cancelled ()) {
                    return;
                }
                yield scan_directory_recursive_async (sub, depth + 1, out_files, cancellable);
            }
        } catch (Error e) {
            if (!(e is GLib.IOError.CANCELLED)) {
                Services.LogService.get_default ().debug ("MediaFinder", "Local scan skipped %s: %s".printf (dir_path, e.message));
            }
        }
    }

    private async void refresh_local_folders_async (Gee.ArrayList<Objects.Item> items, GLib.Cancellable? cancellable) {
        var next_map = new Gee.HashMap<string, Services.MediaTaskMatch> ();
        string[] folders = get_local_folders ();
        if (folders.length == 0) {
            local_matches_by_uid = next_map;
            local_matched_count = 0;
            return;
        }

        var scanned = new Gee.ArrayList<Services.LocalMediaFile> ();
        foreach (string folder in folders) {
            if (cancellable != null && cancellable.is_cancelled ()) {
                return;
            }
            string clean = folder.strip ();
            if (clean == "" || !clean.has_prefix ("/")) {
                continue;
            }
            yield scan_directory_recursive_async (GLib.File.new_for_path (clean), 0, scanned, cancellable);
        }

        foreach (var item in items) {
            if (has_remote_local_match (item.id) || sortbox_matches_by_uid.has_key (item.id)) {
                continue;
            }
            string link = resolve_item_link (item);
            var matched = match_task_to_local_files (item.id, item.content, link, scanned);
            if (matched != null) {
                next_map[item.id] = matched;
            }
        }

        local_matches_by_uid = next_map;
        local_matched_count = next_map.size;
    }

    public async bool refresh_async (bool force = false) {
        if (!is_enabled ()) {
            if (remote_matches_by_uid.size > 0 || sortbox_matches_by_uid.size > 0 || local_matches_by_uid.size > 0 || last_error != "" || is_loading) {
                is_loading = false;
                clear_cache ();
            }
            return false;
        }

        string url = get_endpoint_url ();
        bool has_remote = url != "";
        bool has_sortbox = is_sortbox_enabled ();
        bool has_local_folders = get_local_folders ().length > 0;

        if (has_remote && !is_valid_endpoint_url (url)) {
            last_error = _("Enter a valid HTTP or HTTPS endpoint URL");
            state_changed ();
            return false;
        }

        int64 now_us = GLib.get_monotonic_time ();
        if (!force && last_fetch_monotonic_us > 0 && (now_us - last_fetch_monotonic_us) < CACHE_TTL_US && matched_count > 0) {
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

        bool remote_ok = !has_remote;
        string updated_at = "";

        try {
            if (has_remote) {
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

                    var parsed = parse_index_json (sb.str, out updated_at);
                    remote_matches_by_uid = parsed;
                    int r_local = 0;
                    foreach (var entry in parsed.entries) {
                        if (entry.value.has_folder || entry.value.has_episodes) {
                            r_local++;
                        }
                    }
                    remote_matched_count = r_local;
                    remote_ok = true;
                } catch (Error remote_err) {
                    if (remote_err is GLib.IOError.CANCELLED) {
                        return false;
                    }
                    last_error = remote_err.message;
                    Services.LogService.get_default ().warn ("MediaFinder", "Remote index failed: %s".printf (remote_err.message));
                }
            } else {
                remote_matches_by_uid.clear ();
                remote_matched_count = 0;
            }

            if (cancellable.is_cancelled ()) {
                return false;
            }

            var target_items = collect_target_items ();
            yield refresh_sortbox_async (target_items, cancellable);
            if (cancellable.is_cancelled ()) {
                return false;
            }
            yield refresh_local_folders_async (target_items, cancellable);
            if (cancellable.is_cancelled ()) {
                return false;
            }

            matched_count = remote_matched_count + sortbox_matched_count + local_matched_count;
            last_fetch_monotonic_us = GLib.get_monotonic_time ();
            last_updated_iso = updated_at != "" ? updated_at : new GLib.DateTime.now_local ().format ("%H:%M");

            Services.LogService.get_default ().info (
                "MediaFinder",
                "Loaded media matches: remote=%d, sortbox=%d (connected=%s), local=%d".printf (
                    remote_matched_count,
                    sortbox_matched_count,
                    sortbox_connected ? "yes" : "no",
                    local_matched_count
                )
            );
            updated ();
            return remote_ok || has_sortbox || has_local_folders;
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

    private async void open_absolute_file_async (Gtk.Window? parent, string local_path, bool ask_once) {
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

        try {
            yield MediaPlayer.open (parent, file, ask_once);
        } catch (Error e) {
            if (!(e is Gtk.DialogError.DISMISSED)) {
                send_open_error_toast (local_path, e.message);
            }
        }
    }

    private async void open_absolute_folder_async (Gtk.Window? parent, string folder_local, string? highlight_local) {
        if (highlight_local != null && highlight_local != "") {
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

    private async void sortbox_trigger_async (string action, Services.MediaFileEntry entry) {
        string? socket_path = find_sortbox_socket_path ();
        if (socket_path == null) {
            Services.EventBus.get_default ().send_toast (
                Util.get_default ().create_toast (_("Sortbox is not running or socket is not accessible"), 4)
            );
            return;
        }

        try {
            string req = build_sortbox_action_json (action, entry.sortbox_page, entry.sortbox_id);
            string resp = yield sortbox_ipc_request_async (socket_path, req, null);

            var parser = new Json.Parser ();
            parser.load_from_data (resp, -1);
            unowned Json.Node? root = parser.get_root ();
            if (root != null && root.get_node_type () == Json.NodeType.OBJECT) {
                unowned Json.Object obj = root.get_object ();
                bool ok = json_opt_bool (obj, "ok");
                if (!ok && action == "open_download") {
                    // Graceful fallback for older Sortbox versions that only support show_download.
                    string show_req = build_sortbox_action_json ("show_download", entry.sortbox_page, entry.sortbox_id);
                    yield sortbox_ipc_request_async (socket_path, show_req, null);
                    return;
                }
                if (ok && obj.has_member ("available") && !json_opt_bool (obj, "available")) {
                    Services.EventBus.get_default ().send_toast (
                        Util.get_default ().create_toast (_("File is no longer available in Sortbox"), 4)
                    );
                } else if (!ok) {
                    string err_msg = json_opt_string (obj, "message");
                    Services.EventBus.get_default ().send_toast (
                        Util.get_default ().create_toast (err_msg != "" ? err_msg : _("Sortbox request failed"), 4)
                    );
                }
            }
        } catch (Error e) {
            Services.EventBus.get_default ().send_toast (
                Util.get_default ().create_toast (_("Sortbox communication error: %s").printf (e.message), 4)
            );
        }
    }

    public async void open_match_file_async (Gtk.Window? parent, Services.MediaFileEntry entry, bool ask_once = false) {
        if (entry.sortbox_id > 0) {
            yield sortbox_trigger_async ("open_download", entry);
            return;
        }
        if (entry.is_absolute_path) {
            yield open_absolute_file_async (parent, entry.path, ask_once);
            return;
        }
        yield open_file_async (parent, entry.path, ask_once);
    }

    public async void open_match_folder_async (Gtk.Window? parent, Services.MediaTaskMatch match) {
        if (match.is_sortbox && match.next_file != null && match.next_file.sortbox_id > 0) {
            yield sortbox_trigger_async ("show_download", match.next_file);
            return;
        }
        if (match.is_absolute_folder) {
            string? highlight = (match.next_file != null && match.next_file.is_absolute_path) ? match.next_file.path : null;
            yield open_absolute_folder_async (parent, match.disk_folder_path, highlight);
            return;
        }
        string? highlight = match.has_playable ? match.next_file.path : null;
        yield open_folder_async (parent, match.disk_folder_path, highlight);
    }

    public async void open_file_async (Gtk.Window? parent, string remote_rel_path, bool ask_once = false) {
        string? local_path = resolve_local_path (get_root_path (), remote_rel_path);
        if (local_path == null) {
            Services.EventBus.get_default ().send_toast (
                Util.get_default ().create_toast (_("Invalid local media path configuration"), 3)
            );
            return;
        }
        yield open_absolute_file_async (parent, local_path, ask_once);
    }

    public async void open_folder_async (Gtk.Window? parent, string remote_folder_path, string? highlight_rel_path = null) {
        string root = get_root_path ();
        string? highlight_local = null;
        if (highlight_rel_path != null && highlight_rel_path.strip () != "") {
            highlight_local = resolve_local_path (root, highlight_rel_path);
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
        yield open_absolute_folder_async (parent, folder_local, highlight_local);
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
