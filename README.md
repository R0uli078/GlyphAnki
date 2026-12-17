# GlyphAnki

Review AnkiDroid cards on the rear Glyph Matrix of a Nothing phone, or on the phone screen. Use the volume keys to reveal and grade while GlyphAnki is open. The interface is in English. No accessibility service or Internet permission is required.

**[Download GlyphAnki 1.10.1 for Android 15+](https://github.com/R0uli078/GlyphAnki/releases/download/v1.10.1/GlyphAnki-1.10.1.apk)** · [Release notes and checksum](https://github.com/R0uli078/GlyphAnki/releases/tag/v1.10.1) · [Installation](#try-it-on-your-phone)

**Before installing** — The APK uses the same signing certificate as the 1.9.1 pre-release. Android cannot install it over the differently signed v1.3 release. Keep your existing installation if Android reports a signature conflict. See [upgrading](#upgrading) for other versions.

| Choose a deck | Search subdecks | Review | Practise |
| --- | --- | --- | --- |
| ![Home with due counts](docs/images/home.png) | ![Deck list and parent names](docs/images/decks.png) | ![Answer and grading controls](docs/images/session.png) | ![Volume key counters](docs/images/keys.png) |

Screenshots use sample data. Try **Settings → Setup → Controls → Test keys** before connecting to AnkiDroid. A live review writes grades to your collection.

## Display priority on Phone (3)

A notification has higher [display priority](https://github.com/Nothing-Developer-Programme/GlyphMatrix-Developer-Kit/blob/main/image/23111_25111_priority.svg) than an ordinary app. The selected, active Glyph Toy has priority over notifications on Phone (3).

1. Open **Settings → Setup → Controls → Manage Glyph Toys** in GlyphAnki and add **GlyphAnki** to the carousel. If the shortcut is unavailable, open Glyph Toys in Nothing OS settings.
2. Start a **Glyph Matrix** review. Use the rear Glyph Button to cycle to **GlyphAnki**. You can also try **Test Glyph** first without connecting to AnkiDroid.
3. **Glyph Toy active** appears on the front session screen while Nothing OS binds the Toy. If the front screen is black, tap once to see the status. Keep GlyphAnki in the foreground for the volume keys.

The Toy mirrors only the current session. It cannot start a review or grade a card. Cycling away or a system timeout returns GlyphAnki to ordinary app display. Other Toys can still take priority. Phone (4a) Pro uses ordinary app display.

In ordinary mode a notification can temporarily cover a card. GlyphAnki resends the cached pixels of a static card every two seconds and when the window regains focus. Scrolling text already sends new frames. No notification access or Do Not Disturb changes are needed. Nothing OS ultimately controls which frame is visible. A temporary SDK disconnection pauses grading for up to five seconds while the app waits for reconnection. After reconnection, grading resumes once the SDK has received a frame. Release the key and press again if a disconnection interrupted a tap.

## Review with the volume keys

1. Open **Settings → Setup → Controls → Test keys** to practise without connecting AnkiDroid. GlyphAnki uses foreground controls and has no accessibility service.
2. Select your deck and choose **Phone screen** or **Glyph Matrix**. For a Glyph review you can also turn on **Black screen**. Tap **Start session**.
3. Briefly press and release either volume key to reveal the answer. On the answer, use **+** for Good or **−** for Again. Review actions happen on release. A press longer than 650 ms will never reveal or grade a card.
4. To stop without looking at the screen, **hold either volume key for at least 1.5 seconds and release it**. This works in both review modes with Black screen on or off. The gesture leaves the current card ungraded. Some phones report the hold only when the key is released.
5. While the screen is black, **tap the front display once**, double-tap or use Back. This reveals the controls at normal brightness without grading. Tap **Stop** in the top right or **Turn screen black** to continue reviewing on the back of the phone.

**Black screen is off by default.** It keeps the unlocked screen awake at minimum brightness, even if session dimming is disabled. This uses more power than locking the device. Anyone with the phone can tap to reveal the session. A brief interruption cancels the current key gesture. GlyphAnki requests focus on the black surface again when the window regains focus. Leaving the app restores visible controls on return.

Android may route volume keys elsewhere when another app has focus or the phone is actually locked. Keep GlyphAnki open and avoid pressing the power button during black screen reviews.

If you allow notifications, the ongoing notification also offers **Show answer**, **Again**, **Good** and **Stop** as applicable. Expand it to see the buttons. The notification never contains card text and requires unlocking for reveal and grading. An old answer button cannot grade a later card. Denying notifications leaves in-app review available.

## Home screen

- Tap the deck name to search the entire deck path. For example, **grammar japanese** finds **Japanese / JLPT N3 / Grammar**. Each row shows the parent path and the due count when available. Tap a result to select it, or press Search on the keyboard if there is only one match. Rotating the screen keeps the search open. Closing the list keeps the previous selection.
- The dial shows the total due and the share of each category. **New**, **Learning** and **Review** use the selected deck's AnkiDroid counts. They refresh when returning to the home screen. If the provider omits these values, the counters stay hidden.
- Switch between **Glyph Matrix** and **Phone screen**. The black screen option only applies to Glyph reviews.
- Type text under **Glyph text** for a local live preview. Only **Show on Glyph** or **Test Glyph** sends it to the rear display. The same button becomes **Stop** while your text is on the matrix. Stopping keeps your draft on the home screen.
- **Replay audio** repeats the current side. The session summary counts confirmed responses. Reviewing a card twice counts as two responses.

## Try it on your phone

1. On your phone, open the [release](https://github.com/R0uli078/GlyphAnki/releases/tag/v1.10.1) and download **GlyphAnki-1.10.1.apk** under **Assets**. Open the APK from Downloads.
2. Keep Google Play Protect enabled. Let Android scan the APK if prompted. If installation is blocked, stop and save the exact message. A valid APK signature does not guarantee Play Protect approval.
3. Open **GlyphAnki**. Tap **Test Glyph** with the text field empty, or enter your own text and tap **Show on Glyph**. Tap **Stop** to return control to Glyph Toys. This test works without AnkiDroid.
4. Open AnkiDroid, finish setup and enable its API in advanced settings if present. In GlyphAnki, tap **Grant AnkiDroid API** and grant database access.
5. For card audio, open **Settings → Setup → Audio → Choose media folder**. Select `AnkiDroid/collection.media` and confirm access. Skip this step for text-only reviews.
6. Choose a deck and either **Glyph Matrix** or **Phone screen**, then tap **Start session**. Use a disposable deck for testing. All builds write real grades to AnkiDroid.

### Upgrading

- **1.9.0, 1.9.1 and 1.10.0 test APKs** — The 1.10.1 release uses the same private development key. Install over the existing app to preserve settings and folder grants. The signing certificate SHA-256 is `db69fa21d89c63f8cc61eeb8160f964ff0953203f2e277dfe4c2a569a215fb45`.
- **v1.3 and older releases** — The original distribution key is required for an in-place update. Export settings where available before switching signing keys. Uninstalling clears local settings and grants.
- **CI artifacts** — The test keys can change between builds. Keep your working installation if Android rejects the update.

#### Moving from 1.8.0

GlyphAnki 1.10.1 uses the original Android package ID, `com.alcyon.glyphanki`. Android keeps the 1.8.0 installation and its settings separate. Both icons can have the same name.

1. In 1.8.0, open **Settings → Backup → Export** and save the JSON file.
2. Install 1.10.1 and tap **Open** in the installer. Look for version 1.10.1 in Settings to confirm you have the right app.
3. Tap **Restore settings** on the home screen and confirm the import. After connecting to AnkiDroid you can still import from **Settings → Backup → Restore**.
4. Grant AnkiDroid access, pick your deck and select the media folder again if you use audio. If you use Glyph Toys, add the new installation in Nothing OS. Check that reviews work before removing the old installation.

## Display and settings

| Setup | Fields | Display |
| --- | --- | --- |
| ![Audio folder and access checks](docs/images/setup.png) | ![Ordered text and audio fields](docs/images/fields.png) | ![Local matrix preview and sliders](docs/images/display.png) |

- **Setup → Audio** is optional. Turn on audio and tap **Choose media folder**. Select `AnkiDroid/collection.media` and confirm with **Use this folder**. Android may open a different location. If necessary, choose the AnkiDroid folder containing `collection.media`. A separate folder grant is required even with database access.
- **Fields** sets the lookup order for text and audio on each side. Use the arrows to change priority. Tap **Undo** after removing a field to put it back in its previous position.
- **Display** shows a local preview automatically. Choose **Latin** or **Bitmap** to load an example, or type your own text. Tap **Show on Glyph** to try the same changes on a compatible device. **Stop**, switching tabs or leaving Settings ends the rear preview. This works without starting a review.
- **Settings → Display** defaults to **Latin 10** and **Bitmap 12**, with **Thin text (classic)** enabled. On a 13 × 13 matrix the font controls stop at 13. Importing larger values from another device preserves the saved sizes until you edit them. For a direct comparison, try the same text with different sizes. The two scroll speeds default to 24 and 30 milliseconds per pixel. **Reset display** restores these sizes, speeds and thin text while preserving screen dimming and other preferences.
- Green means the chosen media folder is readable or the AnkiDroid deck query succeeded. Red means an action is required. Audio is optional.

## Transfer settings

1. Open **Settings → Backup → Export** and choose a destination. The unencrypted JSON file contains your ordered field names, reverse mode, audio switch, overlay preference, black screen, dimming, type sizes, stroke style and scrolling speeds.
2. On the other installation select **Settings → Backup → Restore**, open the file and confirm replacement. Cancelling leaves the current configuration intact. Existing folder access on the destination stays in place.
3. On a new installation, select the deck and grant the permissions you use. The file excludes cards, grades, deck IDs, sample text, media locations, Android permissions and settings in other apps. Automatic Android backups are limited to field and display preferences.

## Volume panel troubleshooting

1. Open **Settings → Setup → Controls → Test keys**, then press either volume key to reveal the answer, then press Up for Good or Down for Again. Two examples cycle through the review engine without connecting to AnkiDroid. You can try it before granting any permissions.
2. Each key has a counter that turns green on the first press. **Last action** shows the last accepted review action. Rotating the screen preserves the current sample and counts. Tap **Reset** to start over.
3. If both counters stay at zero, check that the phone is unlocked and GlyphAnki is visible. Check system shortcuts and any apps that remap your volume buttons. Repeat the test after changing one setting at a time. GlyphAnki does not inspect enabled accessibility services.
4. **Hide app overlays during review** asks Android to hide ordinary floating windows while a review or key test is visible. It cannot stop another app from taking the keys or hide trusted accessibility overlays and system UI. Turn it off under **Settings → Setup → Controls** to compare.

If keys stop working partway through a black screen session, tap once, choose **Stop**, then open **Settings → Setup → Controls → Test keys** before starting another black screen. **Last black screen** shows how many volume presses reached the app and how often the window lost focus. It also indicates if the app left the foreground. An interruption can come from a system dialog or another app. These counters cannot identify which app intercepted a key. They stay in memory only, reset on the next black screen and contain no card text.

Outside reviews and the key test, volume keys keep their usual function, including while previewing custom text.

## Controls

| During review | Volume keys | Touch |
| --- | --- | --- |
| Front | Either key | Show answer |
| Back | Up | Good |
| Back | Down | Again |
| Either side | Hold either key for 1.5 seconds and release to stop | Stop (tap once first if the screen is black) |

Use **Stop** in the app or the ongoing notification. Notifications are optional. While GlyphAnki is open, volume controls work without an accessibility service. Touch controls and in-app keys remain available.

## Compatibility and setup

- Android 15 or later. The Nothing Matrix SDK 2.0 identifies Phone (3) and Phone (4a) Pro. Direct app control requires a compatible Nothing OS build. Enable Glyph Matrix and update Nothing OS before testing. Phone screen mode works without Matrix hardware.
- Select the AnkiDroid field names in **Settings → Fields**, in priority order. The first field with readable text wins. Empty markup and sound-only fields are skipped. A raw cloze expression triggers template rendering for that side. If no match exists for a side, GlyphAnki asks AnkiDroid to render that side of the card. Leave both lists empty to use AnkiDroid templates for reversed and cloze cards.
- For optional audio, select the folder containing your audio files, usually `collection.media`, using Android’s folder picker. You can also select its parent. Local storage lookups address the file directly. If a folder change fails, the previous selection is retained. Android may hide another app’s private media directory. Text reviews work without folder access.
- Pressing **Stop** just after grading gives AnkiDroid up to six seconds to confirm the answer. If a grade is unconfirmed, check the card in AnkiDroid before trying again. GlyphAnki never retries a write automatically.

## Build and verification

Use JDK 21, the Android SDK platform 37.0 and Build Tools 36.0.0. The Gradle wrapper downloads the pinned Nothing SDK from its [official repository](https://github.com/Nothing-Developer-Programme/GlyphMatrix-Developer-Kit) and checks its SHA-256. Review the [SDK licence](https://github.com/Nothing-Developer-Programme/GlyphMatrix-Developer-Kit/blob/main/LICENSE.md) before use. The first test run also downloads the Android 15, 16 and 17 Robolectric runtimes.

```sh
./gradlew testDebugUnitTest lintDebug assembleCandidate assembleRelease
bash scripts/verify-apks.sh
```

| Build | Package ID | Signing |
| --- | --- | --- |
| Candidate | `com.alcyon.glyphanki` | Optimized, signed with a local test key |
| Release | `com.alcyon.glyphanki` | Unsigned, sign separately with the key for the intended update path |
| Debug | `com.alcyon.glyphanki.debug` | Local test key, separate installation |

The test APK is at `app/build/outputs/apk/candidate/app-candidate.apk`. All variants use the same foreground controls. Never include a private signing key in the repository. To verify a signed release against the local unsigned release and the certificate used since 1.9.1, run `bash scripts/verify-apks.sh /path/to/GlyphAnki-1.10.1.apk` after building both variants. The extra verification requires Python 3 and checks that signing preserved every APK entry.

The [Android workflow](https://github.com/R0uli078/GlyphAnki/actions) runs on pull requests, pushes to main or master and manual dispatch. The installable test artifact expires after 14 days. The verification script checks package names, labels, signing, alignment, fonts, Toy metadata, package visibility and the absence of Internet permission and accessibility services. Integration tests exercise the real SDK against simulated Nothing and AnkiDroid services. On a physical device, verify notification recovery with and without the selected Toy on a Phone (3), including a short static card, scrolling text and a stop during an alert. Use a disposable deck.

## License

GlyphAnki is licensed under the [GPLv3](./LICENSE).

This project uses the public [AnkiDroid content provider contract](https://github.com/ankidroid/Anki-Android/blob/main/api/src/main/java/com/ichi2/anki/FlashCardsContract.kt) and [GlyphSDK](https://github.com/Nothing-Developer-Programme/GlyphMatrix-Developer-Kit/blob/main/LICENSE.md), which is distributed under the Glyph SDK EULA License.

GlyphAnki is an independent open-source project and is not affiliated with or endorsed by Anki. "Anki" is a registered trademark of Ankitects Pty Ltd.

