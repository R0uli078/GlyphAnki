# GlyphAnki user guide

[First review and controls](../README.md#your-first-review) · [Audio](#card-audio) · [Volume buttons](#volume-buttons) · [Notifications](#notifications) · [Upgrading](#upgrading)

## Install and connect

GlyphAnki runs on Android 15 or later. **Phone screen** works without a Glyph Matrix. To use the rear display on a Nothing Phone (3) or Phone (4a) Pro, update Nothing OS and enable Glyph Matrix in the phone settings.

Download the file ending in `.apk` from the [latest release](https://github.com/R0uli078/GlyphAnki/releases/latest). Open it from Downloads. Keep Google Play Protect enabled and let it scan the file. If Android blocks the installation, save the exact message and [check your previous version](#upgrading) before removing anything.

**Want to try the rear display without AnkiDroid?** Leave **Glyph text** empty and tap **Test Glyph**. You can also type a message and tap **Show on Glyph**. The button changes to **Stop**, and your draft stays on the home screen.

### My decks are missing

1. Open [AnkiDroid](https://ankidroid.org/) and check that your decks are there. If its advanced settings include an API switch, turn it on.
2. Return to GlyphAnki. Tap **Grant AnkiDroid API** and approve database access. If you see **App permissions**, open it to review the permission in Android.
3. Tap **Refresh decks** if available. A green **Database connected** message in **Settings → Setup** means GlyphAnki can read the deck list.

### Find a deck

Tap the deck name to [search your decks](images/decks.png). Typing `grammar japanese` finds **Japanese / JLPT N3 / Grammar**. If only one result remains, press Search on the keyboard to select it. The dial shows how many cards are due, split into **New**, **Learning** and **Review**. These counts appear when AnkiDroid provides them.

## Card audio

Audio is optional. Android asks for permission to read audio files separately from access to the cards.

1. Open **Settings → Setup → Audio** and turn on audio.
2. Tap **Choose media folder**, open **AnkiDroid → collection.media** and tap **Use this folder**. If you cannot see `collection.media`, try selecting its parent folder, **AnkiDroid**.
3. Look for the green **Media folder connected** message. If a card is still silent, check its audio field in **Settings → Fields**. Tap **Replay audio** during a review to hear the current side again.

Android may hide folders inside another app's private storage. You can still review text. If a new folder cannot be opened, GlyphAnki keeps the previous selection.

## Card text and display

| Setup | Fields | Display |
| --- | --- | --- |
| ![Audio folder and AnkiDroid access](images/setup.png) | ![Text fields in priority order](images/fields.png) | ![Matrix preview and size controls](images/display.png) |

### Choose what appears on each side

**Fields** are the parts of an AnkiDroid note, such as a word, its meaning or a recording. In **Settings → Fields**, enter the names used in your deck. Use the arrows to put your preferred field first. GlyphAnki skips empty fields and looks for the first usable match. Tap **Undo** to restore a field you removed by mistake.

For cards with blanks to fill in or multiple question layouts, leave both text lists empty to use AnkiDroid's own card templates. **Reverse cards** swaps the two sides together with their audio.

### Adjust the Glyph Matrix

In **Settings → Display**, choose **Latin** or **Bitmap** to load an example, or type your own text. The preview updates as you adjust the sliders. A larger scroll value makes text move more slowly. **Show on Glyph** previews the result on your phone's rear display. Tap **Stop**, switch tabs or leave Settings to end the preview.

**Reset display** restores the classic thin style, sizes 10 and 12, and scroll speeds of 24 and 30 milliseconds per pixel. It keeps your screen dimming preference. The smaller 13 × 13 matrix limits the font sliders to 13. Larger imported sizes remain saved until you edit them.

## Volume buttons

During a review, keep GlyphAnki open and your phone unlocked. Short presses take effect when you release the button. Presses longer than 650 milliseconds cannot reveal or grade a card. Hold either button for at least 1.5 seconds and release to stop without grading the visible card.

**Black screen** keeps the front screen awake at minimum brightness. Anyone holding the phone can tap it to see the session. This uses more battery than locking your phone. Tap once or use Back to show the controls, then choose **Stop** or **Turn screen black**.

### The volume bar appears instead

1. Open **Settings → Setup → Controls → Test keys** and try both buttons. A [green counter](images/keys.png) means GlyphAnki received that button press. **Reset** starts the practice cards over.
2. If the counters stay at zero, check Android shortcuts and any apps that change how the volume buttons work. Try one change at a time.
3. If the problem started during a black screen session, stop the session and open **Test keys**. **Last black screen** shows how many presses reached the app and whether another window took focus. These counters stay in memory and reset on the next black screen.

**Hide app overlays during review** hides ordinary floating windows. Android may still show system controls or let another app handle the buttons. Outside a review or key test, the buttons control volume as usual.

## Notifications

### A notification covered my card

On Phone (3), you can give GlyphAnki [priority over notifications](https://github.com/Nothing-Developer-Programme/GlyphMatrix-Developer-Kit/blob/main/image/23111_25111_priority.svg) while its Glyph Toy is active.

1. Open **Settings → Setup → Controls → Manage Glyph Toys**. Add GlyphAnki to the list. If the shortcut is unavailable, use the Glyph Toys settings in Nothing OS.
2. Start a Glyph review. Press the rear Glyph Button to cycle to GlyphAnki.
3. Look for **Glyph Toy active** on the front screen. If the screen is black, tap once to see the status.

Switching to another Toy or reaching a system timeout ends this priority. Phone (4a) Pro uses the standard display mode. GlyphAnki refreshes a still card every two seconds and when the app regains focus. If a disconnection interrupts a button press, release the button and try again once the card returns.

### Can I review from a notification?

If you allow notifications, expand the session notification to reveal, grade or stop. It hides card text and requires unlocking to reveal or grade. You can decline notifications and use all in-app controls.

## Did my last answer save?

The session total counts confirmed answers, including repeated cards. If you stop just after grading, GlyphAnki waits up to six seconds for AnkiDroid. If you see **Answer unconfirmed**, check the card in AnkiDroid before trying again. GlyphAnki never retries a grade automatically.

## Upgrading

| Your version | How to move to 1.10.1 |
| --- | --- |
| 1.9.0, 1.9.1 or 1.10.0 test APK | Install the release APK over the existing app to keep settings and folder access. |
| 1.8.0 | The two apps can coexist. Follow the steps below to copy your settings. |
| 1.3 or earlier | Android cannot install this release over the old app because the signing key changed. Keep the working app until you have saved your settings where possible. Uninstalling clears local settings and permissions. |
| GitHub Actions build | The signing key may differ between builds. Keep your current installation if Android rejects the update. |

### Copy your settings

1. In the old app, tap **Settings → Backup → Export**. Save the file somewhere you can find it. The file is unencrypted and contains your preferences and field names. Your cards and review history stay in AnkiDroid.
2. Install the new version and tap **Open**. If you came from 1.8.0, both icons may look the same. Check the version in Settings.
3. Tap **Restore settings** on the home screen or **Settings → Backup → Restore**. Choose the file and confirm replacement of the current settings.
4. On a new installation, grant AnkiDroid access, pick a deck and select the audio folder again if needed. Add the new app to Glyph Toys if you use it. Check that reviews work before removing the old app.

[Back to GlyphAnki](../README.md)
