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
