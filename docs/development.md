# Build and verify GlyphAnki

[Back to GlyphAnki](../README.md)

## Build

Install JDK 21, Android SDK Platform 37.0 and Build Tools 36.0.0. Set `ANDROID_HOME` to your Android SDK directory. From the project root, run

```sh
./gradlew testDebugUnitTest lintDebug assembleCandidate assembleRelease
bash scripts/verify-apks.sh
```

The build downloads the pinned Nothing SDK from its [official repository](https://github.com/Nothing-Developer-Programme/GlyphMatrix-Developer-Kit) and checks its SHA-256. The first test run also downloads the Android 15, 16 and 17 Robolectric runtimes.

| Build | Package ID | Signing |
| --- | --- | --- |
| Candidate | `com.alcyon.glyphanki` | Optimized, signed with a local test key |
| Release | `com.alcyon.glyphanki` | Unsigned, sign separately with the key for the intended update path |
| Debug | `com.alcyon.glyphanki.debug` | Local test key, separate installation |

The candidate APK is at `app/build/outputs/apk/candidate/app-candidate.apk`. All variants use the same foreground controls. Use the debug variant to test alongside an installed release.

## Verify a release

The verification script checks package names, labels, signing, alignment, fonts, Toy metadata, package visibility and the absence of Internet permission and accessibility services.

To compare a signed APK with the unsigned build from the same commit, run the following command after building both variants. This extra check uses Python 3 and verifies every APK entry and the signing certificate.

```sh
bash scripts/verify-apks.sh /path/to/GlyphAnki-1.10.1.apk
```

The [1.10.1 release](https://github.com/R0uli078/GlyphAnki/releases/tag/v1.10.1) uses the same development signing certificate as the 1.9.1 pre-release. Its certificate SHA-256 is `db69fa21d89c63f8cc61eeb8160f964ff0953203f2e277dfe4c2a569a215fb45`. Never include a private signing key in the repository.

## Tests

The [Android workflow](https://github.com/R0uli078/GlyphAnki/actions) runs on pull requests, pushes to main or master and manual dispatch. The installable test artifact expires after 14 days.

Integration tests exercise the real SDK against simulated Nothing and AnkiDroid services. On a physical Phone (3), check notification recovery with and without the selected Toy. Try a short static card, scrolling text and stopping during an alert. Use a disposable deck because a live session writes grades to AnkiDroid.

## License

GlyphAnki is licensed under the [GPLv3](../LICENSE). The project uses the public [AnkiDroid content provider contract](https://github.com/ankidroid/Anki-Android/blob/main/api/src/main/java/com/ichi2/anki/FlashCardsContract.kt) and the Nothing Glyph SDK under its [SDK license](https://github.com/Nothing-Developer-Programme/GlyphMatrix-Developer-Kit/blob/main/LICENSE.md).

GlyphAnki is an independent open-source project and is not affiliated with or endorsed by Anki. “Anki” is a registered trademark of Ankitects Pty Ltd.
