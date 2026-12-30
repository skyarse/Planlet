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

public class Services.BackupManager : Object {
    private string path;

    private static BackupManager ? _instance;
    public static BackupManager get_default () {
        if (_instance == null) {
            _instance = new BackupManager ();
        }

        return _instance;
    }

    Gee.ArrayList<Objects.Backup> _backups = null;
    public Gee.ArrayList<Objects.Backup> backups {
        get {
            if (_backups == null) {
                _backups = get_backups_collection ();
            }

            return _backups;
        }
    }

    public signal void backup_added (Objects.Backup backup);

    private bool auto_backup_initialized = false;

    public void init_auto_backup () {
        if (Services.Settings.get_default ().settings.get_boolean ("backup-automatic")) {
            _check_missed_backup ();
        }

        if (auto_backup_initialized) {
            return;
        }
        auto_backup_initialized = true;

        Services.EventBus.get_default ().day_changed.connect (() => {
            if (Services.Settings.get_default ().settings.get_boolean ("backup-automatic")) {
                Services.LogService.get_default ().info ("BackupManager", "Auto backup triggered by day change");
                create_and_distribute_backup ();
            } else {
                Services.LogService.get_default ().debug ("BackupManager", "Auto backup skipped — disabled in settings");
            }
        });
    }

    private void _check_missed_backup () {
        var last_date_str = Services.Settings.get_default ().settings.get_string ("backup-last-date");
        var today = new GLib.DateTime.now_local ();

        if (last_date_str == "") {
            Services.LogService.get_default ().info ("BackupManager", "No previous backup found, running initial backup");
            create_and_distribute_backup ();
            return;
        }

        var last_date = new GLib.DateTime.from_iso8601 (last_date_str, new GLib.TimeZone.local ());
        if (last_date == null) {
            create_and_distribute_backup ();
            return;
        }

        if (today.get_day_of_year () != last_date.get_day_of_year () || today.get_year () != last_date.get_year ()) {
            Services.LogService.get_default ().info ("BackupManager", "Missed backup detected (last: %s), running now".printf (last_date_str));
            create_and_distribute_backup ();
        }
    }

    construct {
        path = Environment.get_user_data_dir () + "/io.github.skyarse.Planlet/backups";
    }

    public Gee.ArrayList<Objects.Backup> get_backups_collection () {
        Gee.ArrayList<Objects.Backup> return_value = new Gee.ArrayList<Objects.Backup> ();

        File directory = File.new_for_path (path);
        if (!directory.query_exists ()) {
            return return_value;
        }

        try {
            var children = directory.enumerate_children ("standard::*," + FileAttribute.STANDARD_CONTENT_TYPE + "," + FileAttribute.STANDARD_IS_HIDDEN + "," + FileAttribute.STANDARD_IS_SYMLINK + "," + FileAttribute.STANDARD_SYMLINK_TARGET, GLib.FileQueryInfoFlags.NONE);
            FileInfo file_info = null;

            while ((file_info = children.next_file ()) != null) {
                if (file_info.get_is_hidden ()) {
                    continue;
                }

                if (file_info.get_is_symlink ()) {
                    continue;
                } else if (file_info.get_file_type () == FileType.DIRECTORY) {
                    continue;
                } else {
                    string mime_type = file_info.get_content_type () ?? "";
                    string name = file_info.get_name ();

                    if (is_backup_file (mime_type, name)) {
                        var file = File.new_for_path (Path.build_filename (path, name));
                        var backup = new Objects.Backup.metadata_from_file (file);
                        if (backup.valid ()) {
                            return_value.add (backup);
                        }
                    }
                }
            }

            children.close ();
        } catch (Error err) {
            warning ("%s\n", err.message);
        }

        return return_value;
    }

    public static bool is_backup_file (string mime_type, string filename = "") {
        string lower_name = filename.down ();
        if (lower_name.has_suffix (".json") || lower_name.has_suffix (".zip")) {
            return true;
        }
        return mime_type == "application/json" ||
               mime_type == "application/zip" ||
               mime_type == "application/x-zip-compressed";
    }

    public bool create_and_distribute_backup (bool automatic = true) {
        if (automatic && Services.Database.get_default ().get_items_in_trash ().size > 0) {
            Timeout.add_seconds (5, () => {
                if (Services.Database.get_default ().get_items_in_trash ().size == 0) {
                    create_and_distribute_backup ();
                }
                return Source.REMOVE;
            });
            return false;
        }
        var backup_file = create_backup ();
        if (backup_file == null) {
            Services.LogService.get_default ().warn ("BackupManager", "Failed to create JSON backup");
            if (automatic) {
                Services.EventBus.get_default ().send_toast (new Adw.Toast (_("Automatic backup failed")) {
                    priority = Adw.ToastPriority.HIGH
                });
            }
            return false;
        }
        Services.LogService.get_default ().info ("BackupManager", "Backup created: %s".printf (backup_file.get_path ()));
        if (!distribute_backup (backup_file)) return false;
        Services.Settings.get_default ().settings.set_string ("backup-last-date", new GLib.DateTime.now_local ().to_string ());
        return true;
    }

    public GLib.File? create_backup () {
        int unused;
        return write_backup_file (false, out unused);
    }

    public bool create_and_distribute_full_zip_backup (out int bundled_files) {
        var backup_file = create_full_zip_backup (out bundled_files);
        if (backup_file == null) {
            return false;
        }
        Services.LogService.get_default ().info (
            "BackupManager",
            "Full ZIP backup created: %s (%d attachment files)".printf (backup_file.get_path (), bundled_files)
        );
        return distribute_backup (backup_file);
    }

    public GLib.File? create_full_zip_backup (out int bundled_files) {
        return write_backup_file (true, out bundled_files);
    }

    private GLib.File? write_backup_file (bool full, out int bundled_files) {
        bundled_files = 0;
        DirUtils.create_with_parents (path, 0700);
        string timestamp = new GLib.DateTime.now_local ().format ("%Y-%m-%d_%H-%M-%S");
        string name = full ? "Planlet-full-backup-%s.zip".printf (timestamp) : "Planlet-backup-%s.json".printf (timestamp);
        var directory = File.new_for_path (path);
        var file = directory.get_child (name);
        var staging = directory.get_child (".%s.tmp".printf (Uuid.string_random ()));
        int pending = Services.CalDAV.OfflineQueue.get_default ().get_pending_entries ().size;
        if (pending > 0) {
            Services.EventBus.get_default ().send_toast (new Adw.Toast (
                _("Unsynced changes in this backup: %d").printf (pending)));
        }
        var exporter = Services.BackupExporter.get_default ();

        // Only publish a complete file. A failed write must never enter the retention list.
        try {
            if (full) {
                if (!exporter.export_to_zip (staging.get_path (), out bundled_files)) {
                    return null;
                }
            } else {
                string? json = exporter.export_to_json ();
                if (json == null) {
                    return null;
                }
                staging.replace_contents (json.data, null, false, FileCreateFlags.PRIVATE, null);
            }
            var backup = new Objects.Backup.metadata_from_file (staging);
            if (!backup.load_full ()) {
                bundled_files = 0;
                return null;
            }
            backup.unload ();
            staging.move (file, FileCopyFlags.NONE);
            backup.path = file.get_path ();
            if (_backups != null) {
                _backups.add (backup);
            }
            backup_added (backup);
            return file;
        } catch (Error e) {
            bundled_files = 0;
            debug ("Failed to write backup: %s", e.message);
            return null;
        } finally {
            FileUtils.unlink (staging.get_path ());
        }
    }

    private bool distribute_backup (GLib.File source_file) {
        bool copied = true;
        var extra_folders = Services.Settings.get_default ().settings.get_strv ("backup-extra-folders");

        foreach (var folder_path in extra_folders) {
            var dest = File.new_for_path (folder_path + "/" + source_file.get_basename ());
            try {
                source_file.copy (dest, GLib.FileCopyFlags.OVERWRITE);
                Services.LogService.get_default ().info ("BackupManager", "Backup copied to: %s".printf (folder_path));
            } catch (Error e) {
                copied = false;
                Services.LogService.get_default ().warn ("BackupManager", "Failed to copy backup to %s: %s".printf (folder_path, e.message));
                var toast = new Adw.Toast (_("Failed to copy backup to %s").printf (folder_path)) {
                    priority = Adw.ToastPriority.HIGH
                };
                Services.EventBus.get_default ().send_toast (toast);
            }
        }
        if (copied) {
            prune_old_backups ();
        }
        Util.trim_memory ();
        return copied;
    }

    public void add_extra_folder (string folder_path) {
        var folders = new Gee.ArrayList<string>.wrap (Services.Settings.get_default ().settings.get_strv ("backup-extra-folders"));
        if (!folders.contains (folder_path)) {
            folders.add (folder_path);
            Services.Settings.get_default ().settings.set_strv ("backup-extra-folders", folders.to_array ());
        }
    }

    public void remove_extra_folder (string folder_path) {
        var folders = new Gee.ArrayList<string>.wrap (Services.Settings.get_default ().settings.get_strv ("backup-extra-folders"));
        folders.remove (folder_path);
        Services.Settings.get_default ().settings.set_strv ("backup-extra-folders", folders.to_array ());
    }

    public void delete_backup (Objects.Backup backup) {
        var dialog = new Adw.AlertDialog (
            _("Delete Backup"),
            _("This can not be undone")
        );

        dialog.add_response ("cancel", _("Cancel"));
        dialog.add_response ("delete", _("Delete"));
        dialog.set_response_appearance ("delete", Adw.ResponseAppearance.DESTRUCTIVE);
        dialog.present ((Gtk.Window) Planify.instance.main_window);

        dialog.response.connect ((response) => {
            if (response == "delete") {
                delete_backup_file (backup);
            }
        });
    }

    // Delete a backup's file without a confirmation dialog. Used by both the
    // manual delete (after the user confirms) and automatic pruning.
    private bool delete_backup_file (Objects.Backup backup) {
        File db_file = File.new_for_path (backup.path);
        if (db_file.query_exists ()) {
            try {
                if (db_file.delete ()) {
                    backup.unload ();
                    backup.deleted ();
                    if (_backups != null) {
                        _backups.remove (backup);
                    }
                    return true;
                }
            } catch (Error err) {
                warning (err.message);
            }
        }

        return false;
    }

    // Enforce the "keep last N backups" retention setting. When
    // backup-max-count is greater than zero, the oldest backups beyond that
    // count are removed. Zero keeps everything (previous behaviour).
    public void prune_old_backups () {
        int max_count = Services.Settings.get_default ().settings.get_int ("backup-max-count");
        if (max_count <= 0) {
            return;
        }

        // Work on a sorted copy: newest first.
        var sorted = new Gee.ArrayList<Objects.Backup> ();
        sorted.add_all (backups);
        sorted.sort ((a, b) => {
            return b.datetime.compare (a.datetime);
        });

        if (sorted.size <= max_count) {
            return;
        }

        // A corrupt or incomplete newer file must not displace a usable backup.
        int verified = 0;
        for (int i = 0; i < sorted.size; i++) {
            if (verified < max_count) {
                var candidate = new Objects.Backup.from_file (File.new_for_path (sorted[i].path));
                if (candidate.valid ()) verified++;
                candidate.unload ();
                continue;
            }
            var old_backup = sorted.get (i);
            if (delete_backup_file (old_backup)) {
                Services.LogService.get_default ().info (
                    "BackupManager", "Pruned old backup: %s".printf (old_backup.title));
            }
        }
    }

    public void save_file_as (Objects.Backup backup) {
        string ext = backup.is_archive ? ".zip" : ".json";
        var dialog = new Gtk.FileDialog ();
        dialog.initial_name = backup.is_archive
            ? "Planlet full backup %s.zip".printf (backup.title)
            : "Planlet backup %s.json".printf (backup.title);
        add_filters (dialog, backup.is_archive, !backup.is_archive);

        dialog.save.begin (Planify._instance.main_window, null, (obj, res) => {
            try {
                var file = dialog.save.end (res);
                if (file == null) {
                    return;
                }

                string? dest_path = file.get_path ();
                string? basename = file.get_basename ();
                if (dest_path != null && basename != null && !basename.down ().has_suffix (ext)) {
                    file = File.new_for_path (dest_path + ext);
                }

                var source_file = File.new_for_path (backup.path);
                if (source_file.query_exists ()) {
                    source_file.copy (file, GLib.FileCopyFlags.OVERWRITE);
                } else {
                    debug ("Error during save backup");
                }
            } catch (Error e) {
                debug ("Error during save backup: %s".printf (e.message));
            }
        });
    }

    public async GLib.File ? choose_backup_file () {
        var dialog = new Gtk.FileDialog ();
        add_filters (dialog, true, true);

        try {
            var file = yield dialog.open (Planify._instance.main_window, null);

            return file;
        } catch (Error e) {
            debug ("Error during import backup: %s".printf (e.message));
        }

        return null;
    }

    public string? patch_backup (Objects.Backup backup) {
        int pending = Services.CalDAV.OfflineQueue.get_default ().get_pending_entries ().size;
        if (pending > 0) {
            return _("Sync or review pending changes before restoring (%d).").printf (pending);
        }
        if (!backup.load_full ()) {
            return _("Selected file is invalid");
        }

        // Open and verify ZIP archive before touching the current database or settings.
        Utils.ZipArchive.Reader? zip_reader = null;
        if (backup.is_archive && backup.path != "") {
            try {
                zip_reader = new Utils.ZipArchive.Reader.from_file (backup.path);
            } catch (Error e) {
                warning ("Failed to open ZIP backup for attachment extraction: %s", e.message);
                return _("Failed to open ZIP backup: %s").printf (e.message);
            }
        }

        var db = Services.Database.get_default ();
        bool started = db.is_opened && db.begin_transaction ();
        if (!started || !write_backup (db, backup, zip_reader) || !db.commit_transaction ()) {
            if (started) db.rollback_transaction ();
            return _("Failed to restore backup. Previous data was kept.");
        }

        Services.Store.instance ().reset_cache ();
        // Reset only database-ID-bound settings so user preferences (theme, language, backup folders, etc.) stay intact.
        var gsettings = Services.Settings.get_default ().settings;
        gsettings.reset ("home-view");
        gsettings.reset ("quick-add-project-selected");
        gsettings.reset ("quick-add-section-selected");
        gsettings.set_string ("local-inbox-project-id", backup.local_inbox_project_id);
        gsettings.set_string ("dated-pages-project-id", backup.dated_pages_project_id);

        backup.unload ();
        Util.trim_memory ();
        show_message ();
        return null;
    }

    private bool write_backup (Services.Database db, Objects.Backup backup, Utils.ZipArchive.Reader? archive) {
        // Repeat the queue check under the write lock so a concurrent CLI save cannot be discarded.
        try {
            if (!db.read_pending_queue ().is_empty) return false;
        } catch (IOError e) {
            return false;
        }
        if (!db.clear_for_restore ()) return false;

        bool has_local = false;
        foreach (var source in backup.sources) {
            if (!db.insert_source (source)) return false;
            if (source.source_type == SourceType.LOCAL) has_local = true;
        }
        if (!has_local) {
            var local = new Objects.Source ();
            local.id = SourceType.LOCAL.to_string ();
            local.source_type = SourceType.LOCAL;
            local.display_name = _("On This Computer");
            if (!db.insert_source (local)) return false;
        }
        foreach (var label in backup.labels) {
            if (!db.insert_label (label)) return false;
        }
        foreach (var project in backup.projects) {
            if (!db.insert_project (project)) return false;
        }
        foreach (var section in backup.sections) {
            if (!db.insert_section (section)) return false;
        }
        var local_only = new Gee.HashSet<string> ();
        if (backup.recovery_items.size > 0) {
            var review = new Objects.Project ();
            review.id = Uuid.string_random ();
            review.source_id = SourceType.LOCAL.to_string ();
            review.name = _("Unsynced changes to review");
            if (!db.insert_project (review)) return false;
            foreach (var copy in backup.recovery_items) local_only.add (copy.id);
            foreach (var copy in backup.recovery_items) {
                copy.project_id = review.id;
                copy.section_id = "";
                if (!local_only.contains (copy.parent_id)) copy.parent_id = "";
                if (!db.insert_item (copy)) return false;
            }
        }
        foreach (var item in backup.items) {
            if (local_only.contains (item.id)) continue;
            if (local_only.contains (item.parent_id)) item.parent_id = "";
            if (!db.insert_item (item)) return false;
        }
        foreach (var reminder in backup.reminders) {
            if (!db.insert_reminder (reminder)) return false;
        }

        // Never overwrite a file still referenced by the pre-restore database.
        string root = Path.build_filename (Environment.get_user_data_dir (), "io.github.skyarse.Planlet",
                                           "attachments", GLib.Uuid.string_random ());
        foreach (var attachment in backup.attachments) {
            if (archive != null && attachment.archive_path != "") {
                try {
                    string path = Path.build_filename (root, Utils.ZipArchive.sanitize_filename (attachment.id),
                        Utils.ZipArchive.sanitize_filename (attachment.file_name != "" ? attachment.file_name : "attachment"));
                    archive.extract_entry_to_file (attachment.archive_path, path);
                    attachment.file_path = File.new_for_path (path).get_uri ();
                } catch (Error e) {
                    warning ("Failed to extract attachment: %s", e.message);
                    return false;
                }
            }
            if (!db.insert_attachment (attachment)) return false;
        }
        return true;
    }

    private void show_message () {
        var dialog = new Adw.AlertDialog (
            _("Backup Successfully Imported"),
            _("Planlet will restart to apply the changes")
        );

        dialog.add_response ("ok", _("Restart Now"));
        dialog.present (Planify._instance.main_window);

        dialog.response.connect ((response) => {
            restart_application ();
        });
    }

    private void restart_application () {
        Planify._instance.recreate_main_window ();
    }

    private void add_filters (Gtk.FileDialog file_dialog, bool allow_zip = true, bool allow_json = true) {
        var filter = new Gtk.FileFilter ();
        filter.set_filter_name (_("Planlet Backup Files"));
        if (allow_json) {
            filter.add_pattern ("*.json");
        }
        if (allow_zip) {
            filter.add_pattern ("*.zip");
        }

        var filters = new ListStore (typeof (Gtk.FileFilter));
        filters.append (filter);
        file_dialog.filters = filters;
        file_dialog.default_filter = filter;
    }
}
