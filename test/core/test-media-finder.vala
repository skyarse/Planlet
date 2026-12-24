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
                    "nextFile": null,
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

    public void register_tests () {
        Test.add_func ("/core/media_finder/endpoint_url_validation", test_endpoint_url_validation);
        Test.add_func ("/core/media_finder/resolve_local_path", test_resolve_local_path_mapping_and_safety);
        Test.add_func ("/core/media_finder/parse_index_json", test_parse_index_json);
        Test.add_func ("/core/media_finder/parse_invalid_json", test_parse_invalid_json_throws);
        Test.add_func ("/core/media_finder/extract_http_url_and_host", test_extract_http_url_and_host);
    }
}
