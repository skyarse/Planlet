#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
export PYTHONDONTWRITEBYTECODE=1

# actionlint 1.7.12 predates the ubuntu-26.04 runner.
SHELLCHECK_OPTS='--severity=warning' actionlint -ignore '^label "ubuntu-26\.04" is unknown\.'

msgfmt --check -o /dev/null po/ru.po
python3 - <<'PY'
from pathlib import Path
import xml.etree.ElementTree as ET

def keys(folder):
    root = ET.parse(Path("android/app/src/main/res") / folder / "strings.xml")
    return {(element.tag, element.attrib["name"]) for element in root.getroot()
            if element.get("translatable") != "false"}

different = keys("values") ^ keys("values-ru")
if different:
    raise SystemExit(f"Android translation mismatch: {sorted(different)}")
PY

stage=$(mktemp -d)
trap 'rm -rf -- "$stage"' EXIT
rustc --edition=2021 --test core/Utils/markdown_spans.rs -o "$stage/markdown"
"$stage/markdown"

setup=()
if [[ -f builddir/meson-private/coredata.dat ]]; then
    setup=(--reconfigure)
fi
meson setup "${setup[@]}" builddir . --prefix=/usr --libdir=lib --buildtype=release \
    -Dprofile=default -Dportal=true -Dspelling=enabled
meson compile -C builddir -j 2
DESTDIR="$stage" meson install -C builddir --no-rebuild
schemas="$stage/usr/share/glib-2.0/schemas"
glib-compile-schemas "$schemas"
GSETTINGS_SCHEMA_DIR="$schemas" GSETTINGS_BACKEND=memory \
    meson test -C builddir --suite core --suite cli --suite caldav --suite data --print-errorlogs
runner=()
if command -v utaru-dev >/dev/null; then
    runner=(utaru-dev)
fi
"${runner[@]}" python3 -m unittest discover -s test/caldav -p test_mock_safety.py
python3 test/test_package_checks.py

cd android
gradle --no-daemon --max-workers=1 \
    -Dorg.gradle.jvmargs="-Xmx1350m -XX:ActiveProcessorCount=2 -Dfile.encoding=UTF-8" \
    -Pkotlin.compiler.execution.strategy=in-process testDebugUnitTest
