"""Run the packaging gates from Actions without installing or publishing anything."""
import os
from pathlib import Path
import subprocess
import tempfile
import unittest

WORKFLOW = Path(".github/workflows/planlet.yml").read_text()


class PackageChecks(unittest.TestCase):
    def check(self, start, end, *, valid, library=None, missing=False, **env):
        body = WORKFLOW.split(start, 1)[1].split("\n", 1)[1]
        self.assertIn(end, body)
        body = body.split(end, 1)[0]
        with tempfile.TemporaryDirectory() as root:
            lib = Path(root, "AppDir/lib")
            if not missing:
                lib.mkdir(parents=True)
            if library:
                (lib / library).symlink_to("missing-target")
            script = """
                set -euo pipefail
                work_root=$PWD
                channel=dev
                flatpak() {
                    if [[ $1 == remotes && $3 == --columns=name ]]; then
                        echo planlet
                        return
                    fi
                    printf '%s\\n' "$DATA"
                    return "$STATUS"
                }
            """ + body + "\ntouch continued"
            result = subprocess.run(["bash", "-c", script], cwd=root, capture_output=True,
                                    text=True, env={**os.environ, "DATA": "", "STATUS": "0", **env})
            self.assertEqual((result.returncode == 0, Path(root, "continued").exists()),
                             (valid, valid), result.stderr)

    def test_remote(self):
        for data, status, valid in [
            ("other\tno-enumerate\nplanlet\tsystem", "0", True),
            ("planlet\tno-enumerate", "0", False),
            ("planlet\tuser, no-enumerate", "0", False),
            ("other\tuser", "0", False), ("", "0", False), ("planlet\tuser", "2", False),
        ]:
            with self.subTest(data=data, status=status):
                self.check("flatpak remote-add --user --if-not-exists planlet",
                           "dbus-run-session -- flatpak update --user --appstream planlet",
                           valid=valid, DATA=data, STATUS=status)

    def test_metadata(self):
        good = "sockets=wayland;pulseaudio;"
        for data, status, valid in [
            (good, "0", True), ("", "0", False), ("wayland", "0", False),
            ("pulseaudio", "0", False), (good, "2", False),
            (good + "\norg.gnome.evolution.dataserver=own", "0", False),
            (good + "\norg.gnome.OnlineAccounts=talk", "0", False),
        ]:
            with self.subTest(data=data, status=status):
                self.check('flatpak install --user --no-related --no-deps -y "$bundle"',
                           'test -f "$HOME/.local/share/flatpak/app/io.github.skyarse.Planlet/',
                           valid=valid, DATA=data, STATUS=status)

    def test_appimage_libraries(self):
        for library, missing, valid in [
            ("libglib.so", False, True), ("libecal-2.0.so", False, False),
            ("libgoa-1.0.so", False, False), (None, True, False),
        ]:
            with self.subTest(library=library, missing=missing):
                self.check('test -f "$work_root/AppDir/io.github.skyarse.Planlet.png"',
                           "unset FLATPAK_GPG_PRIVATE_KEY", valid=valid, library=library, missing=missing)


if __name__ == "__main__":
    unittest.main()
