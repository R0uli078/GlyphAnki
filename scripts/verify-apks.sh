#!/usr/bin/env bash
# Run after assembleCandidate assembleRelease.
set -euo pipefail

tools="${ANDROID_HOME:?Set ANDROID_HOME to the Android SDK}/build-tools/36.0.0"
version=""
for variant in candidate release; do
    apk="app/build/outputs/apk/$variant/app-$variant.apk"
    package="com.alcyon.glyphanki"
    label="GlyphAnki"
    if [[ "$variant" == release ]]; then
        apk="app/build/outputs/apk/release/app-release-unsigned.apk"
    fi
    echo "Checking $apk"
    "$tools/zipalign" -c -P 16 4 "$apk"
    if [[ "$variant" != release ]]; then
        signer=$("$tools/apksigner" verify --print-certs "$apk" | awk '/certificate SHA-256 digest:/ {print $NF}')
        test -n "$signer"
    fi
    info=$("$tools/aapt" dump badging "$apk")
    grep -F "package: name='$package'" <<<"$info"
    current=$(awk '/^package: / {print $3, $4}' <<<"$info")
    test -n "$current"
    if [[ -n "$version" && "$version" != "$current" ]]; then
        echo "Candidate and release versions differ" >&2
        exit 1
    fi
    version="$current"
    grep -Fx "application-label:'$label'" <<<"$info"
    if grep -q '^application-debuggable' <<<"$info"; then
        echo "Unexpected debuggable APK" >&2
        exit 1
    fi
    manifest=$("$tools/aapt" dump xmltree "$apk" AndroidManifest.xml)
    if grep -Eqi 'android.permission.(INTERNET|QUERY_ALL_PACKAGES|SYSTEM_ALERT_WINDOW)|accessibilityservice|BIND_ACCESSIBILITY_SERVICE|BIND_NOTIFICATION_LISTENER_SERVICE' <<<"$manifest"; then
        echo "Unexpected sensitive permission or service" >&2
        exit 1
    fi
    # Only AnkiDroid and the Matrix provider need package visibility.
    packages=$(awk '/E: package / {getline; split($0, parts, "\""); print parts[2]}' <<<"$manifest" | sort -u)
    expected=$(printf '%s\n' com.ichi2.anki com.ichi2.anki.debug com.nothing.thirdparty | sort)
    if [[ "$packages" != "$expected" ]]; then
        echo "Unexpected Android package queries: $packages" >&2
        exit 1
    fi
    for declaration in com.nothing.glyph.TOY com.nothing.glyph.toy.name com.nothing.glyph.toy.image com.alcyon.glyphanki.glyph.GlyphToyService; do
        grep -Fq "\"$declaration\"" <<<"$manifest"
    done
    if unzip -p "$apk" 'classes*.dex' | LC_ALL=C grep -aF 'Landroid/accessibilityservice/AccessibilityService;' > /dev/null; then
        echo "Unexpected accessibility service class" >&2
        exit 1
    fi
    unzip -tq "$apk"
    entries=$(unzip -Z1 "$apk")
    grep -Fxq 'assets/fonts/UDDigiKyokashoN-R.ttf' <<<"$entries"
    grep -Fxq 'assets/fonts/Ndot-57.otf' <<<"$entries"
done

# Optional distribution check. A CI candidate may use a different local key.
if (( $# > 0 )); then
    signed=$1
    expected_signer="db69fa21d89c63f8cc61eeb8160f964ff0953203f2e277dfe4c2a569a215fb45"
    signer=$("$tools/apksigner" verify --print-certs "$signed" | awk '/certificate SHA-256 digest:/ {print $NF}')
    if [[ "$signer" != "$expected_signer" ]]; then
        echo "Unexpected signing certificate. This APK cannot update v1.9.1." >&2
        exit 1
    fi
    "$tools/zipalign" -c -P 16 4 "$signed"
    # APK Signature Schemes v2 and v3 store signatures outside ZIP entries.
    python3 - app/build/outputs/apk/release/app-release-unsigned.apk "$signed" <<'PY'
import sys
import zipfile

with zipfile.ZipFile(sys.argv[1]) as original, zipfile.ZipFile(sys.argv[2]) as signed:
    entries = original.namelist()
    if sorted(entries) != sorted(signed.namelist()) or len(entries) != len(set(entries)):
        sys.exit("Unexpected or duplicate files in signed release")
    for entry in entries:
        if original.read(entry) != signed.read(entry):
            sys.exit(f"Changed release content in {entry}")
    print(f"Verified the update certificate and all {len(entries)} release entries")
PY
fi
