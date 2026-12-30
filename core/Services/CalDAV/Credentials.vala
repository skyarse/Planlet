/*
 * Copyright © 2025 Alain M. (https://github.com/alainm23/planify)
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

public class Services.CalDAV.Credentials : Object {
    private static Secret.Schema schema () {
        return new Secret.Schema ("io.github.skyarse.Planlet.CalDAV", Secret.SchemaFlags.NONE,
            "account", Secret.SchemaAttributeType.STRING);
    }

    private static string key (Objects.Source source) {
        var data = source.caldav_data;
        return Checksum.compute_for_string (ChecksumType.SHA256,
            string.join ("\n", source.id, data.server_url, data.username, data.ignore_ssl.to_string ()));
    }

    // Unit tests must not use a developer's personal keyring.
    private static Gee.HashMap<string, string>? test_secrets;
    public static bool simulate_locked_keyring = false;

    private static string? lookup (string account) throws Error {
        if (Test.initialized () && simulate_locked_keyring) return null;
        if (Test.initialized ()) return test_secrets != null ? test_secrets[account] : null;
        return Secret.password_lookup_sync (schema (), null, "account", account);
    }

    public static bool save (Objects.Source source) {
        if (source.source_type != SourceType.CALDAV || source.data == null) return true;
        var data = source.caldav_data;
        if (data.password == "") return true;
        string account = key (source);
        if (data.saved_key == account) return true;
        try {
            if (Test.initialized ()) {
                if (simulate_locked_keyring) return false;
                if (test_secrets == null) test_secrets = new Gee.HashMap<string, string> ();
                test_secrets[account] = data.password;
            } else if (!Secret.password_store_sync (schema (), Secret.COLLECTION_DEFAULT,
                    "Planlet CalDAV", data.password, null, "account", account)) {
                return false;
            }
            if (lookup (account) != data.password) return false;
            data.saved_key = account;
            return true;
        } catch (Error e) {
            return false;
        }
    }

    public static void load (Objects.Source source) {
        try {
            source.caldav_data.password = lookup (key (source)) ?? "";
            if (source.caldav_data.password != "") source.caldav_data.saved_key = key (source);
        } catch (Error e) {
            debug ("CalDAV keyring unavailable");
        }
    }

    public static void remove (Objects.Source source) {
        if (source.source_type != SourceType.CALDAV || source.data == null) return;
        try {
            if (Test.initialized ()) {
                if (test_secrets != null) test_secrets.unset (key (source));
            } else {
                Secret.password_clear_sync (schema (), null, "account", key (source));
            }
        } catch (Error e) {
            debug ("Could not remove the CalDAV credential from the keyring");
        }
    }
}
