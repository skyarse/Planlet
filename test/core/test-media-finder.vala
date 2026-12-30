/*
 * SPDX-License-Identifier: GPL-3.0-or-later
 *
 * Unit tests for Services.MediaFinderService URL validation, path safety, and JSON index parsing.
 */

namespace Planify.Tests.MediaFinder {
    void test_endpoint_url_validation () {
        assert_true (Services.MediaFinderService.is_valid_endpoint_url ("http://192.0.2.10:5678/webhook/episode-finder?format=json"));
        assert_true (Services.MediaFinderService.is_valid_endpoint_url ("https://media.example.org/api/episodes"));
        assert_true (Services.MediaFinderService.is_valid_endpoint_url ("  http://localhost:8080/index.json  "));

        assert_false (Services.MediaFinderService.is_valid_endpoint_url (""));
        assert_false (Services.MediaFinderService.is_valid_endpoint_url ("   "));
        assert_false (Services.MediaFinderService.is_valid_endpoint_url ("file:///etc/passwd"));
        assert_false (Services.MediaFinderService.is_valid_endpoint_url ("javascript:alert(1)"));
        assert_false (Services.MediaFinderService.is_valid_endpoint_url ("http://"));
        assert_false (Services.MediaFinderService.is_valid_endpoint_url ("not a url"));
    }

    void test_resolve_local_path_mapping_and_safety () {
        // Deduplicates overlapping root basename (e.g. /mnt/media/downloads + downloads/...)
        assert_cmpstr (
            Services.MediaFinderService.resolve_local_path ("/mnt/media/downloads", "downloads/serials/Show/Show.S01E04.mkv"),
            CompareOperator.EQ,
            "/mnt/media/downloads/serials/Show/Show.S01E04.mkv"
        );

        // Trailing slash on root path
        assert_cmpstr (
            Services.MediaFinderService.resolve_local_path ("/mnt/media/downloads/", "downloads/films"),
            CompareOperator.EQ,
            "/mnt/media/downloads/films"
        );

        // Parent mount without overlapping basename keeps full relative path
        assert_cmpstr (
            Services.MediaFinderService.resolve_local_path ("/mnt/media", "downloads/anime/Title/ep01.mkv"),
            CompareOperator.EQ,
            "/mnt/media/downloads/anime/Title/ep01.mkv"
        );

        // Relative path equal to root basename resolves to root itself
        assert_cmpstr (
            Services.MediaFinderService.resolve_local_path ("/mnt/media/downloads", "downloads"),
            CompareOperator.EQ,
            "/mnt/media/downloads"
        );

        // Path without leading downloads/ prefix
        assert_cmpstr (
            Services.MediaFinderService.resolve_local_path ("/mnt/media/downloads", "anime/Title/ep01.mkv"),
            CompareOperator.EQ,
            "/mnt/media/downloads/anime/Title/ep01.mkv"
        );

        // Security: reject traversal, absolute remote paths, backslashes, relative roots, and empty inputs
        assert_null (Services.MediaFinderService.resolve_local_path ("/mnt/media/downloads", "../etc/passwd"));
        assert_null (Services.MediaFinderService.resolve_local_path ("/mnt/media/downloads", "downloads/../../etc/passwd"));
        assert_null (Services.MediaFinderService.resolve_local_path ("/mnt/media/downloads", "/etc/passwd"));
        assert_null (Services.MediaFinderService.resolve_local_path ("/mnt/media/downloads", "downloads\\secret.mkv"));
        assert_null (Services.MediaFinderService.resolve_local_path ("relative/root", "downloads/a.mkv"));
        assert_null (Services.MediaFinderService.resolve_local_path ("", "downloads/a.mkv"));
        assert_null (Services.MediaFinderService.resolve_local_path ("/mnt/media/downloads", ""));
    }

    void test_parse_index_json () {
        string sample_json = """
        {
            "updatedAt": "2026-12-23T20:00:00Z",
            "planletByUid": {
                "uid-series": {
                    "summary": "Show — S01E04-E05",
                    "title": "Show",
                    "category": "serials",
                    "diskFolderPath": "downloads/serials/Show.S01",
                    "nextFile": {
                        "episode": "S01E04",
                        "name": "Show.S01E04.mkv",
                        "path": "downloads/serials/Show.S01/Show.S01E04.mkv",
                        "size": 1073741824
                    },
                    "unwatchedFiles": [
                        {
                            "episode": "S01E04",
                            "name": "Show.S01E04.mkv",
                            "path": "downloads/serials/Show.S01/Show.S01E04.mkv",
                            "size": 1073741824
                        },
                        {
                            "episode": "S01E05",
                            "name": "Show.S01E05.mkv",
                            "path": "downloads/serials/Show.S01/Show.S01E05.mkv",
                            "size": 2147483648
                        }
                    ]
                },
                "uid-fallback-next": {
                    "title": "Anime Title",
                    "category": "anime",
                    "diskFolderPath": "downloads/anime/Title",
                    "unwatchedFiles": [
                        {
                            "episode": "1 серия",
                            "name": "Title [01].mkv",
                            "path": "downloads/anime/Title/Title [01].mkv",
                            "size": 500000000
                        }
                    ]
                },
                "uid-online-only": {
                    "title": "Online Stream",
                    "category": "anime",
                    "link": "https://stream.example.org/watch/123-demo.html",
                    "diskFolderPath": null,
                    "nextFile": null,
                    "unwatchedFiles": []
                },
                "uid-unmatched": {
                    "title": "Not Downloaded Yet",
                    "category": "anime",
                    "link": "",
                    "diskFolderPath": null,
                    "nextFile": null,
                    "unwatchedFiles": []
                }
            }
        }
        """;

        string updated_at;
        try {
            var map = Services.MediaFinderService.parse_index_json (sample_json, out updated_at);
            assert_cmpstr (updated_at, CompareOperator.EQ, "2026-12-23T20:00:00Z");
            assert_true (map.size == 3);
            assert_true (map.has_key ("uid-series"));
            assert_true (map.has_key ("uid-fallback-next"));
            assert_true (map.has_key ("uid-online-only"));
            assert_false (map.has_key ("uid-unmatched"));

            var online = map["uid-online-only"];
            assert_false (online.has_folder);
            assert_false (online.has_playable);
            assert_true (online.has_link);
            assert_cmpstr (online.link, CompareOperator.EQ, "https://stream.example.org/watch/123-demo.html");

            var series = map["uid-series"];
            assert_true (series.has_folder);
            assert_true (series.has_playable);
            assert_cmpstr (series.disk_folder_path, CompareOperator.EQ, "downloads/serials/Show.S01");
            assert_cmpstr (series.folder_display_name (), CompareOperator.EQ, "Show.S01");
            assert_cmpstr (series.next_file.episode, CompareOperator.EQ, "S01E04");
            assert_cmpstr (series.next_file.path, CompareOperator.EQ, "downloads/serials/Show.S01/Show.S01E04.mkv");
            assert_true (series.unwatched_files.size == 2);

            var fallback = map["uid-fallback-next"];
            assert_true (fallback.has_playable);
            assert_cmpstr (fallback.next_file.episode, CompareOperator.EQ, "1 серия");
        } catch (Error e) {
            assert_not_reached ();
        }
    }

    void test_episode_selection () {
        string updated;
        try {
            var map = Services.MediaFinderService.parse_index_json ("""
            {"planletByUid":{
                "gap":{"nextFile":null,"missingEpisodes":["1"],
                    "unwatchedFiles":[{"episode":"2","path":"downloads/Show/02.mkv"}]},
                "one":{"nextFile":{"episode":"3","path":"downloads/Show/03.mkv"}},
                "many":{"nextFile":{"episode":"4","path":"downloads/Show/04.mkv"},
                    "unwatchedFiles":[{"episode":"4","path":"downloads/Show/04.mkv"},
                        {"episode":"5","path":"downloads/Show/05.mkv"}]},
                "split":{"nextFile":{"path":"downloads/Show/06.mkv"},
                    "unwatchedFiles":[{"path":"downloads/Show/07.mkv"}]},
                "link":{"link":"https://example.org/online","nextFile":null}
            }}
            """, out updated);
            assert_true (map["gap"].has_episodes);
            assert_true (map["gap"].needs_episode_menu);
            assert_false (map["gap"].has_playable);
            assert_null (map["gap"].next_file);
            assert_true (map["one"].has_playable);
            assert_false (map["one"].needs_episode_menu);
            assert_true (map["one"].unwatched_files.size == 1);
            assert_true (map["many"].needs_episode_menu);
            assert_true (map["many"].unwatched_files.size == 2);
            assert_true (map["split"].unwatched_files.size == 2);
            assert_cmpstr (map["split"].unwatched_files[0].path, CompareOperator.EQ, "downloads/Show/06.mkv");
            assert_false (map["link"].has_episodes);
        } catch (Error e) {
            assert_not_reached ();
        }
    }

    void test_player_preference () {
        string last = "example.Player.desktop";
        assert_cmpstr (Services.MediaPlayer.preferred_id ("last", last, false), CompareOperator.EQ, last);
        assert_cmpstr (Services.MediaPlayer.preferred_id ("app:other.desktop", last, false), CompareOperator.EQ, "other.desktop");
        foreach (var mode in new string[] { "system", "ask", "unknown", "last", "app:other.desktop" }) {
            assert_cmpstr (Services.MediaPlayer.preferred_id (mode, last, true), CompareOperator.EQ, "");
        }
        assert_cmpstr (Services.MediaPlayer.preferred_id ("ask", last, false), CompareOperator.EQ, "");
        assert_cmpstr (Services.MediaPlayer.preferred_id ("system", last, false), CompareOperator.EQ, "");
    }

    void test_parse_invalid_json_throws () {
        string updated_at;
        bool threw = false;
        try {
            Services.MediaFinderService.parse_index_json ("{not valid", out updated_at);
        } catch (Error e) {
            threw = true;
        }
        assert_true (threw);

        threw = false;
        try {
            Services.MediaFinderService.parse_index_json ("""{"summary":{}}""", out updated_at);
        } catch (Error e) {
            threw = true;
        }
        assert_true (threw);
    }

    void test_extract_http_url_and_host () {
        assert_cmpstr (
            Services.MediaFinderService.extract_first_http_url ("Watch here: https://stream.example.org/watch/42-title.html."),
            CompareOperator.EQ,
            "https://stream.example.org/watch/42-title.html"
        );
        assert_cmpstr (
            Services.MediaFinderService.extract_first_http_url ("[Episode](https://media.example.org/ep/1)"),
            CompareOperator.EQ,
            "https://media.example.org/ep/1"
        );
        assert_cmpstr (
            Services.MediaFinderService.extract_first_http_url ("file:///etc/passwd"),
            CompareOperator.EQ,
            ""
        );
        assert_cmpstr (
            Services.MediaFinderService.url_host_display ("https://stream.example.org/watch/42"),
            CompareOperator.EQ,
            "stream.example.org"
        );
        assert_cmpstr (
            Services.MediaFinderService.url_host_display ("not a url"),
            CompareOperator.EQ,
            ""
        );
    }

    void test_sortbox_ipc_framing_and_parsing () {
        try {
            string payload = """{"action":"list_downloads","page":"https://stream.example.org/tip/tv/42-demo.html"}""";
            var frame = Services.MediaFinderService.encode_ipc_frame (payload);
            unowned uint8[] raw = frame.get_data ();
            assert_true (raw.length == 4 + payload.length);
            uint32 decoded_len = Services.MediaFinderService.decode_ipc_length (raw[0:4]);
            assert_true (decoded_len == (uint32) payload.length);

            string sortbox_resp = """
            {
                "ok": true,
                "files": [
                    {
                        "id": 15,
                        "name": "Demo Title — 25 серия.mp4",
                        "folder": "Видео",
                        "page": "https://stream.example.org/tip/tv/42-demo.html",
                        "available": true
                    },
                    {
                        "id": 16,
                        "name": "Gone File.mp4",
                        "folder": "Видео",
                        "page": "https://stream.example.org/tip/tv/42-demo.html",
                        "available": false
                    }
                ]
            }
            """;

            var match = Services.MediaFinderService.parse_sortbox_list_response (
                "uid-sb",
                "Demo Title - 25 серия",
                "https://stream.example.org/tip/tv/42-demo.html",
                sortbox_resp
            );
            assert_nonnull (match);
            assert_true (match.is_sortbox);
            assert_true (match.has_playable);
            assert_true (match.has_folder);
            assert_true (match.unwatched_files.size == 1);
            assert_true (match.next_file.sortbox_id == 15);
            assert_cmpstr (match.next_file.episode, CompareOperator.EQ, "25 серия");
            assert_cmpstr (match.folder_display_name (), CompareOperator.EQ, "Видео");

            var failed = Services.MediaFinderService.parse_sortbox_list_response (
                "uid-fail",
                "Demo",
                "https://stream.example.org/tip/tv/42-demo.html",
                """{"ok":false,"message":"disabled"}"""
            );
            assert_null (failed);
        } catch (Error e) {
            assert_not_reached ();
        }
    }

    void test_local_folder_matching_and_truncation () {
        var files = new Gee.ArrayList<Services.LocalMediaFile> ();

        var f1 = new Services.LocalMediaFile ();
        f1.full_path = "/mnt/hdd/anime2/Безжалостная леди Ния Листон Единственная в своём роде история в (1).mp4";
        f1.folder_path = "/mnt/hdd/anime2";
        f1.name = "Безжалостная леди Ния Листон Единственная в своём роде история в (1).mp4";
        f1.norm_base = Services.MediaFinderService.normalize_match_text (
            Services.MediaFinderService.strip_filename_noise (f1.name)
        );
        f1.size = 150000000;
        f1.mtime = 1000;
        files.add (f1);

        var f2 = new Services.LocalMediaFile ();
        f2.full_path = "/mnt/hdd/anime2/Безжалостная леди Ния Листон Единственная в своём роде история в (2).mp4";
        f2.folder_path = "/mnt/hdd/anime2";
        f2.name = "Безжалостная леди Ния Листон Единственная в своём роде история в (2).mp4";
        f2.norm_base = Services.MediaFinderService.normalize_match_text (
            Services.MediaFinderService.strip_filename_noise (f2.name)
        );
        f2.size = 160000000;
        f2.mtime = 2000;
        files.add (f2);

        var f_noise = new Services.LocalMediaFile ();
        f_noise.full_path = "/mnt/hdd/anime2/_720_1478669876.mp4";
        f_noise.folder_path = "/mnt/hdd/anime2";
        f_noise.name = "_720_1478669876.mp4";
        f_noise.norm_base = Services.MediaFinderService.normalize_match_text (
            Services.MediaFinderService.strip_filename_noise (f_noise.name)
        );
        f_noise.mtime = 3000;
        files.add (f_noise);

        var match = Services.MediaFinderService.match_task_to_local_files (
            "uid-local",
            "Безжалостная леди Ния Листон: Единственная в своём роде история воительницы-богоубийцы - (2 - 12) серии",
            "https://stream.example.org/tip/tv/4030-nia-liston.html",
            files
        );
        assert_nonnull (match);
        assert_true (match.is_absolute_folder);
        assert_true (match.unwatched_files.size == 2);
        // Newest file comes first
        assert_cmpstr (match.next_file.path, CompareOperator.EQ, f2.full_path);

        var no_match = Services.MediaFinderService.match_task_to_local_files (
            "uid-none",
            "Completely Unrelated Show - 1 серия",
            "https://stream.example.org/tip/tv/9999-unrelated.html",
            files
        );
        assert_null (no_match);
    }

    public void register_tests () {
        Test.add_func ("/core/media_finder/endpoint_url_validation", test_endpoint_url_validation);
        Test.add_func ("/core/media_finder/resolve_local_path", test_resolve_local_path_mapping_and_safety);
        Test.add_func ("/core/media_finder/parse_index_json", test_parse_index_json);
        Test.add_func ("/core/media_finder/episode_selection", test_episode_selection);
        Test.add_func ("/core/media_finder/player_preference", test_player_preference);
        Test.add_func ("/core/media_finder/parse_invalid_json", test_parse_invalid_json_throws);
        Test.add_func ("/core/media_finder/extract_http_url_and_host", test_extract_http_url_and_host);
        Test.add_func ("/core/media_finder/sortbox_ipc_and_parsing", test_sortbox_ipc_framing_and_parsing);
        Test.add_func ("/core/media_finder/local_folder_matching", test_local_folder_matching_and_truncation);
    }
}
