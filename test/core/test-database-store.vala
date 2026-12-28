/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * Isolated SQLite Database & Store persistence tests (WAL, CRUD, cascades, search, trash, inbox fallback).
 */

static string test_tmp_root;

void test_integrity_and_persistence_roundtrip () {
    var db = Services.Database.get_default ();
    var store = Services.Store.instance ();

    assert_true (db.verify_integrity ());

    var project = new Objects.Project ();
    project.id = "proj-persist";
    project.name = "Work";
    project.description = "Daily tasks";
    project.icon_style = ProjectIconStyle.EMOJI;
    project.emoji = "🧪";
    project.source_id = SourceType.LOCAL.to_string ();
    store.insert_project (project);

    var section = new Objects.Section ();
    section.id = "sec-persist";
    section.project_id = project.id;
    section.name = "Backlog";
    store.insert_section (section);

    var label = new Objects.Label ();
    label.id = "lbl-persist";
    label.name = "urgent";
    label.source_id = SourceType.LOCAL.to_string ();
    store.insert_label (label);

    var item = new Objects.Item ();
    item.id = "item-persist";
    item.project_id = project.id;
    item.section_id = section.id;
    item.content = "Verify SQLite persistence";
    item.description = "Check reload after cache reset";
    item.priority = Constants.PRIORITY_1;
    item.pinned = true;
    store.insert_item (item);

    var reminder = new Objects.Reminder ();
    reminder.id = "rem-persist";
    reminder.item_id = item.id;
    reminder.reminder_type = ReminderType.RELATIVE;
    reminder.mm_offset = 30;
    store.insert_reminder (reminder);

    // Clear in-memory caches and verify everything reloads intact from SQLite.
    store.reset_cache ();

    var reloaded_proj = store.get_project (project.id);
    assert_nonnull (reloaded_proj);
    assert_cmpstr (reloaded_proj.name, CompareOperator.EQ, "Work");
    assert_cmpstr (reloaded_proj.emoji, CompareOperator.EQ, "🧪");
    assert_cmpstr (reloaded_proj.description, CompareOperator.EQ, "Daily tasks");

    var reloaded_sec = store.get_section (section.id);
    assert_nonnull (reloaded_sec);
    assert_cmpstr (reloaded_sec.name, CompareOperator.EQ, "Backlog");
    assert_cmpstr (reloaded_sec.project_id, CompareOperator.EQ, project.id);

    var reloaded_lbl = store.get_label (label.id);
    assert_nonnull (reloaded_lbl);
    assert_cmpstr (reloaded_lbl.name, CompareOperator.EQ, "urgent");

    var reloaded_item = store.get_item (item.id);
    assert_nonnull (reloaded_item);
    assert_cmpstr (reloaded_item.content, CompareOperator.EQ, "Verify SQLite persistence");
    assert_cmpstr (reloaded_item.section_id, CompareOperator.EQ, section.id);
    assert_cmpint (reloaded_item.priority, CompareOperator.EQ, Constants.PRIORITY_1);
    assert_true (reloaded_item.pinned);

    var reloaded_rems = store.get_reminders_by_item (reloaded_item);
    assert_cmpint (reloaded_rems.size, CompareOperator.EQ, 1);
    assert_cmpint (reloaded_rems[0].mm_offset, CompareOperator.EQ, 30);
    assert_true (reloaded_rems[0].reminder_type == ReminderType.RELATIVE);
}

void test_subtasks_move_and_cascade_delete () {
    var store = Services.Store.instance ();

    var proj_a = new Objects.Project ();
    proj_a.id = "proj-move-a";
    proj_a.name = "Alpha";
    proj_a.source_id = SourceType.LOCAL.to_string ();
    store.insert_project (proj_a);

    var proj_b = new Objects.Project ();
    proj_b.id = "proj-move-b";
    proj_b.name = "Beta";
    proj_b.source_id = SourceType.LOCAL.to_string ();
    store.insert_project (proj_b);

    var parent = new Objects.Item ();
    parent.id = "item-parent";
    parent.project_id = proj_a.id;
    parent.content = "Parent task";
    store.insert_item (parent);

    var child = new Objects.Item ();
    child.id = "item-child";
    child.project_id = proj_a.id;
    child.parent_id = parent.id;
    child.content = "Child task";
    store.insert_item (child);

    string? validation_error;
    assert_false (PlanifyCLI.TaskValidator.validate_parent_id (parent.id, out validation_error, parent.id));
    assert_false (PlanifyCLI.TaskValidator.validate_parent_id (child.id, out validation_error, parent.id));
    assert_true (PlanifyCLI.TaskValidator.validate_parent_id (parent.id, out validation_error, child.id));

    var rem = new Objects.Reminder ();
    rem.id = "rem-child";
    rem.item_id = child.id;
    rem.reminder_type = ReminderType.RELATIVE;
    rem.mm_offset = 10;
    store.insert_reminder (rem);

    assert_cmpint (store.get_subitems (parent).size, CompareOperator.EQ, 1);
    assert_cmpint (store.get_items_by_project (proj_a).size, CompareOperator.EQ, 2);

    // Moving parent to proj_b cascades to its subtasks and invalidates both project caches.
    parent.project_id = proj_b.id;
    store.move_item (parent, proj_a.id, "", "");
    assert_cmpint (store.get_items_by_project (proj_a).size, CompareOperator.EQ, 0);
    assert_cmpint (store.get_items_by_project (proj_b).size, CompareOperator.EQ, 2);
    assert_cmpstr (child.project_id, CompareOperator.EQ, proj_b.id);

    // Deleting parent cascades to child item and its reminder.
    store.delete_item (parent);
    assert_null (store.get_item (parent.id));
    assert_null (store.get_item (child.id));

    store.reset_cache ();
    assert_null (store.get_item (parent.id));
    assert_null (store.get_item (child.id));
    assert_null (store.get_reminder (rem.id));
}

void test_search_trash_and_inbox_fallback () {
    var store = Services.Store.instance ();
    var db = Services.Database.get_default ();

    var inbox1 = new Objects.Project ();
    inbox1.id = "inbox-primary";
    inbox1.name = "Inbox Primary";
    inbox1.inbox_project = true;
    inbox1.source_id = SourceType.LOCAL.to_string ();
    store.insert_project (inbox1);

    var inbox2 = new Objects.Project ();
    inbox2.id = "inbox-fallback";
    inbox2.name = "Inbox Fallback";
    inbox2.inbox_project = true;
    inbox2.source_id = SourceType.LOCAL.to_string ();
    store.insert_project (inbox2);

    var settings = Services.Settings.get_default ().settings;
    settings.set_string ("local-inbox-project-id", inbox1.id);

    var active = new Objects.Item ();
    active.id = "item-search-active";
    active.project_id = inbox1.id;
    active.content = "Buy Espresso Beans";
    active.description = "Medium roast";
    store.insert_item (active);

    var done = new Objects.Item ();
    done.id = "item-search-done";
    done.project_id = inbox1.id;
    done.content = "Buy Espresso Filter";
    done.checked = true;
    store.insert_item (done);

    // Search is case-insensitive, matches content and description, and skips completed items.
    var hits_content = store.get_all_items_by_search ("espresso");
    assert_cmpint (hits_content.size, CompareOperator.EQ, 1);
    assert_cmpstr (hits_content[0].id, CompareOperator.EQ, active.id);

    var hits_desc = store.get_all_items_by_search ("ROAST");
    assert_cmpint (hits_desc.size, CompareOperator.EQ, 1);
    assert_cmpstr (hits_desc[0].id, CompareOperator.EQ, active.id);

    // Trash flag persists to SQLite.
    store.set_item_trash (active, true);
    var trashed = db.get_items_in_trash ();
    bool found_trashed = false;
    foreach (var t in trashed) {
        if (t.id == active.id) {
            found_trashed = true;
        }
    }
    assert_true (found_trashed);

    // Deleting the active local Inbox project falls back to the remaining Inbox project.
    var loop = new MainLoop ();
    store.delete_project.begin (inbox1, (obj, res) => {
        store.delete_project.end (res);
        loop.quit ();
    });
    loop.run ();

    assert_null (store.get_project (inbox1.id));
    assert_null (store.get_item (active.id));
    assert_cmpstr (settings.get_string ("local-inbox-project-id"), CompareOperator.EQ, inbox2.id);
}

void test_backup_export_and_zip_roundtrip () {
    var store = Services.Store.instance ();
    var settings = Services.Settings.get_default ().settings;

    // Verify ZIP Slip path safety checks.
    assert_false (Utils.ZipArchive.is_safe_entry_name ("../escape.txt"));
    assert_false (Utils.ZipArchive.is_safe_entry_name ("/etc/passwd"));
    assert_false (Utils.ZipArchive.is_safe_entry_name ("a/../../b"));
    assert_true (Utils.ZipArchive.is_safe_entry_name ("attachments/att-1/отчёт.txt"));

    var proj = new Objects.Project ();
    proj.id = "proj-backup-rt";
    proj.name = "Backup Project";
    proj.source_id = SourceType.LOCAL.to_string ();
    store.insert_project (proj);
    settings.set_string ("dated-pages-project-id", proj.id);

    var item = new Objects.Item ();
    item.id = "item-backup-rt";
    item.project_id = proj.id;
    item.content = "Task with reminders and file";
    store.insert_item (item);

    var rem_rel = new Objects.Reminder ();
    rem_rel.id = "rem-backup-rel";
    rem_rel.item_id = item.id;
    rem_rel.reminder_type = ReminderType.RELATIVE;
    rem_rel.mm_offset = 45;
    store.insert_reminder (rem_rel);

    var rem_abs = new Objects.Reminder ();
    rem_abs.id = "rem-backup-abs";
    rem_abs.item_id = item.id;
    rem_abs.reminder_type = ReminderType.ABSOLUTE;
    rem_abs.due.date = "2026-12-15T14:30:00";
    store.insert_reminder (rem_abs);

    // Verify Reminder.duplicate () preserves reminder_type.
    var dup_rel = rem_rel.duplicate ();
    assert_true (dup_rel.reminder_type == ReminderType.RELATIVE);
    assert_cmpint (dup_rel.mm_offset, CompareOperator.EQ, 45);
    var dup_abs = rem_abs.duplicate ();
    assert_true (dup_abs.reminder_type == ReminderType.ABSOLUTE);

    // Create a real file with UTF-8 filename and attach it to the task.
    string payload = "Planlet ZIP backup payload — проверка UTF-8 и CRC32!";
    string sample_path = Path.build_filename (test_tmp_root, "отчёт_июль.txt");
    try {
        FileUtils.set_contents (sample_path, payload);
    } catch (FileError e) {
        assert_not_reached ();
    }

    var att = new Objects.Attachment ();
    att.id = "att-backup-1";
    att.item_id = item.id;
    att.file_name = "отчёт_июль.txt";
    att.file_type = "text/plain";
    att.file_size = payload.data.length.to_string ();
    att.file_path = GLib.File.new_for_path (sample_path).get_uri ();
    store.insert_attachment (att);

    // 1. JSON export round-trip check
    string? json_text = Services.BackupExporter.get_default ().export_to_json ();
    assert_nonnull (json_text);
    var parser = new Json.Parser ();
    try {
        parser.load_from_data (json_text);
    } catch (Error e) {
        assert_not_reached ();
    }
    var root = parser.get_root ().get_object ();
    var exp_settings = root.get_object_member ("settings");
    assert_cmpstr (exp_settings.get_string_member ("dated-pages-project-id"), CompareOperator.EQ, proj.id);

    bool found_rel = false;
    bool found_abs = false;
    foreach (unowned Json.Node n in root.get_array_member ("reminders").get_elements ()) {
        var r = new Objects.Reminder.from_import_json (n);
        if (r.id == rem_rel.id) {
            assert_true (r.reminder_type == ReminderType.RELATIVE);
            assert_cmpint (r.mm_offset, CompareOperator.EQ, 45);
            found_rel = true;
        } else if (r.id == rem_abs.id) {
            assert_true (r.reminder_type == ReminderType.ABSOLUTE);
            assert_cmpstr (r.due.date, CompareOperator.EQ, "2026-12-15T14:30:00");
            found_abs = true;
        }
    }
    assert_true (found_rel);
    assert_true (found_abs);

    bool found_att = false;
    foreach (unowned Json.Node n in root.get_array_member ("attachments").get_elements ()) {
        var a = new Objects.Attachment.from_import_json (n);
        if (a.id == att.id) {
            assert_cmpstr (a.file_name, CompareOperator.EQ, "отчёт_июль.txt");
            assert_cmpstr (a.item_id, CompareOperator.EQ, item.id);
            found_att = true;
        }
    }
    assert_true (found_att);

    // 2. Full ZIP export + extraction round-trip check
    string zip_path = Path.build_filename (test_tmp_root, "planlet-full-test.zip");
    int bundled = 0;
    assert_true (Services.BackupExporter.get_default ().export_to_zip (zip_path, out bundled));
    assert_cmpint (bundled, CompareOperator.EQ, 1);
    assert_true (Utils.ZipArchive.is_zip_file (zip_path));
    var backup = new Objects.Backup.from_file (File.new_for_path (zip_path));
    assert_true (backup.valid ());
    assert_true (backup.items.size > 0);
    backup.items[0].parent_id = backup.items[0].id;
    assert_false (backup.valid ());

    var invalid = File.new_for_path (Path.build_filename (test_tmp_root, "incomplete.json"));
    try {
        FileUtils.set_contents (invalid.get_path (), "{\"version\":\"2.0\"}");
    } catch (Error e) {
        error ("%s", e.message);
    }
    assert_false (new Objects.Backup.from_file (invalid).valid ());
    assert_false (new Objects.Backup.metadata_from_file (invalid).load_full ());

    var db = Services.Database.get_default ();
    assert_false (db.clear_for_restore ());
    assert_true (db.begin_transaction ());
    assert_true (db.clear_for_restore ());
    assert_null (db.get_item_by_id (item.id));
    db.rollback_transaction ();
    assert_nonnull (db.get_item_by_id (item.id));
    assert_cmpint (db.get_reminders_by_item_id (item.id).size, CompareOperator.EQ, 2);

    try {
        var reader = new Utils.ZipArchive.Reader.from_file (zip_path);
        assert_true (reader.has_entry ("backup.json"));
        string zip_json = reader.read_entry_text ("backup.json");

        var zip_parser = new Json.Parser ();
        zip_parser.load_from_data (zip_json);
        var zip_root = zip_parser.get_root ().get_object ();

        string archive_entry = "";
        foreach (unowned Json.Node n in zip_root.get_array_member ("attachments").get_elements ()) {
            var a = new Objects.Attachment.from_import_json (n);
            if (a.id == att.id) {
                archive_entry = a.archive_path;
            }
        }
        assert_true (archive_entry != "");
        assert_true (reader.has_entry (archive_entry));

        string extracted_path = Path.build_filename (test_tmp_root, "extracted", "отчёт_июль.txt");
        reader.extract_entry_to_file (archive_entry, extracted_path);

        string extracted_content;
        FileUtils.get_contents (extracted_path, out extracted_content);
        assert_cmpstr (extracted_content, CompareOperator.EQ, payload);
    } catch (Error e) {
        assert_not_reached ();
    }
    // A vanished attachment must leave the previous complete archive untouched.
    var exporter = Services.BackupExporter.get_default ();
    assert_cmpint (FileUtils.unlink (sample_path), CompareOperator.EQ, 0);
    assert_false (exporter.export_to_zip (zip_path, out bundled));
    assert_cmpint (bundled, CompareOperator.EQ, 0);
    assert_nonnull (exporter.export_to_json ());
    try {
        var preserved = new Utils.ZipArchive.Reader.from_file (zip_path);
        assert_true (preserved.has_entry ("attachments/att-backup-1/отчёт_июль.txt"));
    } catch (Error e) {
        error ("%s", e.message);
    }
    store.delete_attachment (att);
}

void test_backup_rejects_failed_queries () {
    // The test runner redirects XDG_DATA_HOME to an isolated temporary database.
    string db_path = Path.build_filename (test_tmp_root, "data", "io.github.skyarse.Planlet", "database.db");
    Sqlite.Database fixture;
    assert_cmpint (Sqlite.Database.open (db_path, out fixture), CompareOperator.EQ, Sqlite.OK);
    var exporter = Services.BackupExporter.get_default ();
    string dest = Path.build_filename (test_tmp_root, "failed.zip");
    int count;

    // First a prepare error, then a step error after one successfully read row.
    assert_cmpint (fixture.exec ("ALTER TABLE Attachments RENAME TO SavedAttachments"), CompareOperator.EQ, Sqlite.OK);
    assert_null (exporter.export_to_json ());
    assert_cmpint (fixture.exec ("""
        CREATE VIEW Attachments AS
            SELECT 'file', 'task', 'text/plain', 'sample', '1', 'sample'
            UNION ALL SELECT abs(-9223372036854775808), '', '', '', '', '';
    """), CompareOperator.EQ, Sqlite.OK);
    assert_null (exporter.export_to_json ());
    assert_false (exporter.export_to_zip (dest, out count));
    assert_false (FileUtils.test (dest, FileTest.EXISTS));
    assert_cmpint (fixture.exec ("DROP VIEW Attachments; ALTER TABLE SavedAttachments RENAME TO Attachments"),
                   CompareOperator.EQ, Sqlite.OK);
    assert_nonnull (exporter.export_to_json ());
}

void test_dated_pages_project_fallback () {
    var store = Services.Store.instance ();
    var settings = Services.Settings.get_default ().settings;
    var util = Util.get_default ();

    var inbox = new Objects.Project ();
    inbox.id = "proj-dated-inbox";
    inbox.name = "Inbox";
    inbox.inbox_project = true;
    inbox.source_id = SourceType.LOCAL.to_string ();
    store.insert_project (inbox);
    settings.set_string ("local-inbox-project-id", inbox.id);

    var dated = new Objects.Project ();
    dated.id = "proj-dated-target";
    dated.name = "Дата: По дате";
    dated.source_id = SourceType.LOCAL.to_string ();
    store.insert_project (dated);

    // Unset -> configured is null, resolved falls back to Inbox.
    settings.set_string ("dated-pages-project-id", "");
    assert_null (util.get_configured_dated_pages_project ());
    var fallback_proj = util.get_dated_pages_project ();
    assert_nonnull (fallback_proj);
    assert_cmpstr (fallback_proj.id, CompareOperator.EQ, inbox.id);

    // Configured -> both return the dated project.
    settings.set_string ("dated-pages-project-id", dated.id);
    var configured = util.get_configured_dated_pages_project ();
    assert_nonnull (configured);
    assert_cmpstr (configured.id, CompareOperator.EQ, dated.id);
    assert_cmpstr (util.get_dated_pages_project ().id, CompareOperator.EQ, dated.id);

    // Archiving the dated project resets dated-pages-project-id back to "".
    dated.is_archived = true;
    store.archive_project (dated);
    assert_cmpstr (settings.get_string ("dated-pages-project-id"), CompareOperator.EQ, "");
    assert_cmpstr (util.get_dated_pages_project ().id, CompareOperator.EQ, inbox.id);

    // Unarchive, re-select, then delete -> also resets dated-pages-project-id to "".
    dated.is_archived = false;
    store.archive_project (dated);
    settings.set_string ("dated-pages-project-id", dated.id);
    var loop = new MainLoop ();
    store.delete_project.begin (dated, (obj, res) => {
        store.delete_project.end (res);
        loop.quit ();
    });
    loop.run ();
    assert_cmpstr (settings.get_string ("dated-pages-project-id"), CompareOperator.EQ, "");
    assert_cmpstr (util.get_dated_pages_project ().id, CompareOperator.EQ, inbox.id);

    // Overdue Tasks Indicator defaults to true and toggles cleanly in GSettings.
    assert_true (settings.get_boolean ("show-overdue-indicator"));
    settings.set_boolean ("show-overdue-indicator", false);
    assert_false (settings.get_boolean ("show-overdue-indicator"));
    settings.set_boolean ("show-overdue-indicator", true);
    assert_true (settings.get_boolean ("show-overdue-indicator"));
}

void test_subtask_uncheck_preserves_siblings () {
    var store = Services.Store.instance ();

    var proj = new Objects.Project ();
    proj.id = "proj-subtask-uncheck";
    proj.name = "Subtasks";
    proj.source_id = SourceType.LOCAL.to_string ();
    store.insert_project (proj);

    var parent = new Objects.Item ();
    parent.id = "item-uncheck-parent";
    parent.project_id = proj.id;
    parent.content = "Parent";
    store.insert_item (parent);

    var sub1 = new Objects.Item ();
    sub1.id = "item-uncheck-sub1";
    sub1.project_id = proj.id;
    sub1.parent_id = parent.id;
    sub1.content = "Sub 1";
    store.insert_item (sub1);

    var sub2 = new Objects.Item ();
    sub2.id = "item-uncheck-sub2";
    sub2.project_id = proj.id;
    sub2.parent_id = parent.id;
    sub2.content = "Sub 2";
    store.insert_item (sub2);

    // Completing parent marks parent and both subtasks checked.
    parent.checked = true;
    parent.completed_at = new GLib.DateTime.now_local ().to_string ();
    store.complete_item (parent, false);

    // Unchecking only sub1 reopens parent, but must keep sub2 checked in SQLite.
    sub1.checked = false;
    sub1.completed_at = "";
    store.complete_item (sub1, true);

    store.reset_cache ();

    var reloaded_parent = store.get_item (parent.id);
    var reloaded_sub1 = store.get_item (sub1.id);
    var reloaded_sub2 = store.get_item (sub2.id);
    assert_nonnull (reloaded_parent);
    assert_nonnull (reloaded_sub1);
    assert_nonnull (reloaded_sub2);
    assert_false (reloaded_parent.checked);
    assert_false (reloaded_sub1.checked);
    assert_true (reloaded_sub2.checked);
}

void test_zip_archive_rejects_overflow_offsets () {
    // Minimal 22-byte EOCD with cd_offset = 0xFFFFFFFF and cd_size = 1 (uint32 wrap to 0).
    uint8[] crafted = {
        0x50, 0x4b, 0x05, 0x06,
        0x00, 0x00, 0x00, 0x00,
        0x01, 0x00, 0x01, 0x00,
        0x01, 0x00, 0x00, 0x00,
        0xff, 0xff, 0xff, 0xff,
        0x00, 0x00
    };
    string bad_zip = Path.build_filename (test_tmp_root, "bad-overflow.zip");
    try {
        FileUtils.set_data (bad_zip, crafted);
    } catch (FileError e) {
        assert_not_reached ();
    }

    bool threw = false;
    try {
        new Utils.ZipArchive.Reader.from_file (bad_zip);
    } catch (Error e) {
        threw = true;
    }
    assert_true (threw);
}

void test_labels_unique_per_source_and_get_item_by_id () {
    var db = Services.Database.get_default ();
    var store = Services.Store.instance ();

    // Same label name in two different sources must both persist.
    var lbl_local = new Objects.Label ();
    lbl_local.id = "lbl-shared-local";
    lbl_local.name = "SharedTag";
    lbl_local.source_id = SourceType.LOCAL.to_string ();
    store.insert_label (lbl_local);

    var lbl_caldav = new Objects.Label ();
    lbl_caldav.id = "lbl-shared-caldav";
    lbl_caldav.name = "SharedTag";
    lbl_caldav.source_id = "caldav-source-a";
    store.insert_label (lbl_caldav);

    // Duplicate (name, source_id) must be rejected without caching a phantom label.
    var lbl_dup = new Objects.Label ();
    lbl_dup.id = "lbl-shared-dup";
    lbl_dup.name = "SharedTag";
    lbl_dup.source_id = SourceType.LOCAL.to_string ();
    assert_false (db.insert_label (lbl_dup));

    store.reset_cache ();
    assert_nonnull (store.get_label (lbl_local.id));
    assert_nonnull (store.get_label (lbl_caldav.id));
    assert_null (store.get_label (lbl_dup.id));

    // Non-existent item ID must return null rather than an empty Objects.Item.
    assert_null (db.get_item_by_id ("definitely-missing-item-id"));
}

void test_recurrence_from_completion_and_reset () {
    Util.get_default ().create_local_source ();
    var store = Services.Store.instance ();

    var proj = new Objects.Project ();
    proj.id = "proj-recur-comp";
    proj.name = "Recurrence";
    proj.source_id = SourceType.LOCAL.to_string ();
    store.insert_project (proj);

    var item = new Objects.Item ();
    item.id = "item-recur-comp";
    item.project_id = proj.id;
    item.content = "Water plants";
    store.insert_item (item);

    var due = new Objects.DueDate ();
    due.date = "2026-12-20T09:00:00";
    due.is_recurring = true;
    due.recurrency_type = RecurrencyType.EVERY_DAY;
    due.recurrency_interval = 3;
    due.recurrency_from_completion = true;
    due.recurrency_last_day_of_month = true;
    due.recurrency_count = 5;
    due.recurrency_end = "2027-01-31";
    due.recurrency_weeks = "1,3,5";

    item.update_due (due);
    assert_true (item.due.recurrency_from_completion);
    assert_true (item.due.recurrency_last_day_of_month);

    store.reset_cache ();
    var reloaded = store.get_item (item.id);
    assert_nonnull (reloaded);
    assert_true (reloaded.due.recurrency_from_completion);
    assert_true (reloaded.due.recurrency_last_day_of_month);

    // DueDate.reset () must clear all recurrence fields cleanly.
    due.reset ();
    assert_false (due.is_recurring);
    assert_false (due.recurrency_from_completion);
    assert_false (due.recurrency_last_day_of_month);
    assert_cmpint (due.recurrency_count, CompareOperator.EQ, 0);
    assert_cmpstr (due.recurrency_end, CompareOperator.EQ, "");
    assert_cmpstr (due.recurrency_weeks, CompareOperator.EQ, "");
}

void test_import_labeled_item_and_offline_queue_revision () {
    var db = Services.Database.get_default ();
    var store = Services.Store.instance ();

    // Item.from_import_json must resolve labels from provided list even when Store has no matching project,
    // and empty due strings must not crash.
    var imported_labels = new Gee.ArrayList<Objects.Label> ();
    var lbl = new Objects.Label ();
    lbl.id = "lbl-imp-1";
    lbl.name = "Important";
    lbl.source_id = "local";
    imported_labels.add (lbl);

    string item_json = """{
        "id": "item-imp-1",
        "content": "Restored task",
        "description": "",
        "added_at": "2026-12-01",
        "completed_at": "",
        "updated_at": "",
        "section_id": "",
        "project_id": "non-existent-pre-restore-project",
        "parent_id": "",
        "priority": 1,
        "child_order": 0,
        "checked": false,
        "is_deleted": false,
        "day_order": 0,
        "due": "",
        "collapsed": false,
        "pinned": false,
        "labels": ["Important", "MissingLabel"]
    }""";
    var parser = new Json.Parser ();
    try {
        parser.load_from_data (item_json);
    } catch (Error e) {
        assert_not_reached ();
    }
    var restored_item = new Objects.Item.from_import_json (parser.get_root (), imported_labels, "local");
    assert_cmpint (restored_item.labels.size, CompareOperator.EQ, 1);
    assert_cmpstr (restored_item.labels[0].id, CompareOperator.EQ, "lbl-imp-1");

    // OfflineQueue: editing a moved item must keep caldav:move + dest_project_id and advance revision.
    var proj_a = new Objects.Project ();
    proj_a.id = "proj-oq-a";
    proj_a.name = "OQ A";
    proj_a.source_id = "caldav-oq";
    store.insert_project (proj_a);

    var oq_item = new Objects.Item ();
    oq_item.id = "item-oq-1";
    oq_item.project_id = proj_a.id;
    oq_item.content = "Initial";
    store.insert_item (oq_item);

    var oq = Services.CalDAV.OfflineQueue.get_default ();
    oq.enqueue_move (oq_item, "proj-oq-dest", "", "etag-1");
    var q_before = db.get_all_queue ("caldav-oq");
    assert_cmpint (q_before.size, CompareOperator.EQ, 1);
    string first_rev = q_before[0].temp_id;
    assert_true (first_rev != "");

    oq_item.content = "Edited after move";
    oq.enqueue_update (oq_item, "", "etag-1", false);
    var q_after = db.get_all_queue ("caldav-oq");
    assert_cmpint (q_after.size, CompareOperator.EQ, 1);
    assert_cmpstr (q_after[0].query, CompareOperator.EQ, "caldav:move");
    assert_true (q_after[0].args.contains ("proj-oq-dest"));
    assert_cmpstr (q_after[0].temp_id, CompareOperator.NE, first_rev);

    // Stale revision must NOT remove the newer queued update.
    db.remove_queue_if_revision (q_after[0].uuid, first_rev);
    assert_cmpint (db.get_all_queue ("caldav-oq").size, CompareOperator.EQ, 1);

    // Matching revision removes it cleanly.
    db.remove_queue_if_revision (q_after[0].uuid, q_after[0].temp_id);
    assert_cmpint (db.get_all_queue ("caldav-oq").size, CompareOperator.EQ, 0);
}

void test_hidden_source_and_orphan_visibility () {
    var store = Services.Store.instance ();
    var all_items = Objects.Filters.AllItems.get_default ();
    var labels_filter = Objects.Filters.Labels.get_default ();
    var completed_filter = Objects.Filters.Completed.get_default ();

    var hidden_src = new Objects.Source ();
    hidden_src.id = "src-hidden-vis";
    hidden_src.source_type = SourceType.LOCAL;
    hidden_src.display_name = "Hidden Local";
    hidden_src.is_visible = false;
    store.insert_source (hidden_src);

    var hidden_proj = new Objects.Project ();
    hidden_proj.id = "proj-hidden-vis";
    hidden_proj.name = "Meet Planlet";
    hidden_proj.source_id = hidden_src.id;
    store.insert_project (hidden_proj);

    var hidden_lbl = new Objects.Label ();
    hidden_lbl.id = "lbl-hidden-vis";
    hidden_lbl.name = "HiddenTag";
    hidden_lbl.source_id = hidden_src.id;
    store.insert_label (hidden_lbl);

    all_items.count_update ();
    labels_filter.count_update ();
    completed_filter.count_update ();
    int base_all = all_items.item_count;
    int base_labels = labels_filter.item_count;
    int base_completed = completed_filter.item_count;

    var hidden_item = new Objects.Item ();
    hidden_item.id = "item-hidden-vis-1";
    hidden_item.project_id = hidden_proj.id;
    hidden_item.content = "Hidden tutorial task xyzzy";
    hidden_item.pinned = true;
    hidden_item.labels.add (hidden_lbl);
    store.insert_item (hidden_item);

    var hidden_done = new Objects.Item ();
    hidden_done.id = "item-hidden-vis-done";
    hidden_done.project_id = hidden_proj.id;
    hidden_done.content = "Hidden completed task";
    hidden_done.checked = true;
    store.insert_item (hidden_done);

    // Hidden source items must not pollute global filters, counts, or search.
    assert_false (store.is_item_visible (hidden_item));
    assert_cmpint (all_items.item_count, CompareOperator.EQ, base_all);
    assert_cmpint (labels_filter.item_count, CompareOperator.EQ, base_labels);
    assert_cmpint (completed_filter.item_count, CompareOperator.EQ, base_completed);
    assert_cmpint (store.get_all_items_by_search ("xyzzy").size, CompareOperator.EQ, 0);
    assert_cmpint (store.get_all_projects_by_search ("Meet Planlet").size, CompareOperator.EQ, 0);

    // Making the source visible updates global filter counts immediately via source_updated.
    hidden_src.is_visible = true;
    store.update_source (hidden_src);
    assert_true (store.is_item_visible (hidden_item));
    assert_cmpint (all_items.item_count, CompareOperator.EQ, base_all + 1);
    assert_cmpint (labels_filter.item_count, CompareOperator.EQ, base_labels + 1);
    assert_cmpint (completed_filter.item_count, CompareOperator.EQ, base_completed + 1);
    assert_cmpint (store.get_all_items_by_search ("xyzzy").size, CompareOperator.EQ, 1);

    // Hiding the source again removes them from counts and search immediately.
    hidden_src.is_visible = false;
    store.update_source (hidden_src);
    assert_cmpint (all_items.item_count, CompareOperator.EQ, base_all);
    assert_cmpint (labels_filter.item_count, CompareOperator.EQ, base_labels);
    assert_cmpint (completed_filter.item_count, CompareOperator.EQ, base_completed);
    assert_cmpint (store.get_all_items_by_search ("xyzzy").size, CompareOperator.EQ, 0);

    // Orphaned item (project_id does not exist in Store) is also excluded and does not crash filters.
    var orphan = new Objects.Item ();
    orphan.id = "item-orphan-vis";
    orphan.project_id = "proj-does-not-exist";
    orphan.content = "Orphan ghost task qqqq";
    orphan.labels.add (hidden_lbl);
    store.insert_item (orphan);

    assert_false (store.is_item_visible (orphan));
    assert_cmpint (all_items.item_count, CompareOperator.EQ, base_all);
    assert_cmpint (labels_filter.item_count, CompareOperator.EQ, base_labels);
    assert_cmpint (store.get_all_items_by_search ("qqqq").size, CompareOperator.EQ, 0);
    store.delete_item (orphan);
}

void test_checked_trigger_and_ical_url_index () {
    var store = Services.Store.instance ();
    var db = Services.Database.get_default ();

    var src = new Objects.Source ();
    src.id = "src-ical-idx";
    src.source_type = SourceType.CALDAV;
    src.display_name = "CalDAV Idx";
    src.is_visible = true;
    var caldav_data = new Objects.SourceCalDAVData ();
    caldav_data.server_url = "https://dav.example.test";
    caldav_data.username = "u";
    caldav_data.password = "p";
    src.data = caldav_data;
    store.insert_source (src);

    var proj = new Objects.Project ();
    proj.id = "proj-ical-idx";
    proj.name = "Indexed";
    proj.source_id = src.id;
    store.insert_project (proj);

    var item = new Objects.Item ();
    item.id = "item-ical-idx";
    item.project_id = proj.id;
    item.content = "Check trigger and URL index";
    item.extra_data = Util.generate_extra_data ("https://dav.example.test/cal/item-1.ics", "\"etag-1\"", "");
    store.insert_item (item);

    // O(1) canonical URL lookup hits immediately and removes on delete.
    var found = store.get_item_by_ical_url ("https://dav.example.test/cal/item-1.ics");
    assert_nonnull (found);
    assert_cmpstr (found.id, CompareOperator.EQ, item.id);

    // Completing the item fires after_update_checked_item trigger into OEvents.
    item.checked = true;
    store.complete_item (item, false);
    var events = db.get_events_by_item (item.id, 0, 1);
    bool saw_checked_event = false;
    foreach (var ev in events) {
        if (ev.object_key == ObjectEventKeyType.CHECKED) {
            saw_checked_event = true;
        }
    }
    assert_true (saw_checked_event);

    store.delete_item (item);
    assert_null (store.get_item_by_ical_url ("https://dav.example.test/cal/item-1.ics"));
}

int main (string[] args) {
    try {
        test_tmp_root = DirUtils.make_tmp ("planlet-db-test-XXXXXX");
    } catch (FileError e) {
        error ("Failed to create temporary test directory: %s", e.message);
    }

    Environment.set_variable ("XDG_DATA_HOME", Path.build_filename (test_tmp_root, "data"), true);
    Environment.set_variable ("XDG_CONFIG_HOME", Path.build_filename (test_tmp_root, "config"), true);

    Test.init (ref args);

    bool saw_is_opened_in_signal = false;
    var db = Services.Database.get_default ();
    db.opened.connect (() => {
        saw_is_opened_in_signal = db.is_opened;
    });
    db.init_database ();
    assert_true (saw_is_opened_in_signal);

    Test.add_func ("/core/db/integrity_and_persistence", test_integrity_and_persistence_roundtrip);
    Test.add_func ("/core/db/subtasks_move_and_cascade", test_subtasks_move_and_cascade_delete);
    Test.add_func ("/core/db/search_trash_and_inbox_fallback", test_search_trash_and_inbox_fallback);
    Test.add_func ("/core/db/backup_export_and_zip_roundtrip", test_backup_export_and_zip_roundtrip);
    Test.add_func ("/core/db/backup_rejects_failed_queries", test_backup_rejects_failed_queries);
    Test.add_func ("/core/db/dated_pages_project_fallback", test_dated_pages_project_fallback);
    Test.add_func ("/core/db/subtask_uncheck_preserves_siblings", test_subtask_uncheck_preserves_siblings);
    Test.add_func ("/core/db/zip_archive_rejects_overflow_offsets", test_zip_archive_rejects_overflow_offsets);
    Test.add_func ("/core/db/labels_unique_per_source_and_get_item_by_id", test_labels_unique_per_source_and_get_item_by_id);
    Test.add_func ("/core/db/recurrence_from_completion_and_reset", test_recurrence_from_completion_and_reset);
    Test.add_func ("/core/db/import_labeled_item_and_offline_queue_revision", test_import_labeled_item_and_offline_queue_revision);
    Test.add_func ("/core/db/hidden_source_and_orphan_visibility", test_hidden_source_and_orphan_visibility);
    Test.add_func ("/core/db/checked_trigger_and_ical_url_index", test_checked_trigger_and_ical_url_index);

    return Test.run ();
}
