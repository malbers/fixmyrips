# FixMyRips

An APK for the Eversolo DMP (tested on DMP-A6) that finds and fixes the errors in CDs ripped on an Eversolo streamer. It checks every album against its release, corrects the tags it can fix safely, and tells you which discs need ripping again.

**Bonus: scan a CD with your phone.** Snap the barcode on any CD on your shelf and your phone tells you if it's already ripped, ripped with problems, or still to do. [More below](#scan-a-cd-with-your-phone-is-it-ripped).

Built for the Eversolo DMP-A6, whose CD Ripper leaves gaps in the tags: track numbers that start at 0, no track total, no disc number on multi-disc sets. It runs on the device itself, so there is no PC, no network share and no tagging software involved.

![Results for a 143-album library: 113 fixable, 5 to re-rip, 12 OK, 14 not checked](docs/screenshots/3-results.jpg)

### 📷 Plus: scan a CD with your phone to see if it's ripped

Stand at your shelf with your phone. No app to install, just its browser. It even tells you when the CD in your hand is a different edition from the one you ripped, and Stack mode builds your to-rip list as you go.

<img src="docs/screenshots/inventory-4-ripped.jpg" alt="Phone answer: Ripped, 14 tracks, matches this CD" width="260">

**[See how it works ↓](#scan-a-cd-with-your-phone-is-it-ripped)**

> **Made by Michael Albers.** I make honest videos about budget audio equipment, including a lot of Eversolo DMP-A6 how-tos. If this app helped you, come find more on my YouTube channel: **[youtube.com/@malbers](https://www.youtube.com/@malbers)**

[![Downloads to date](https://img.shields.io/github/downloads/malbers/fixmyrips/total?label=downloads%20to%20date&color=2ea043)](https://github.com/malbers/fixmyrips/releases)

**Contents**

- [Check and fix your rips](#check-and-fix-your-rips)
- [Scan a CD with your phone: is it ripped?](#scan-a-cd-with-your-phone-is-it-ripped)
- [Staying up to date](#staying-up-to-date)
- [What it never does](#what-it-never-does)
- [Download](#download)
- [Install](#install)
  - [Option A: from a USB thumb drive](#option-a-from-a-usb-thumb-drive)
  - [Option B: the Eversolo's upload page](#option-b-the-eversolos-upload-page)
  - [Option C: copy it over the network, then tap to install](#option-c-copy-it-over-the-network-then-tap-to-install)
- [What's new](#whats-new)
- [Tested on](#tested-on)
- [Building from source](#building-from-source)
- [Credits](#credits)
- [Licence](#licence)
- [My other apps](#my-other-apps)

## Check and fix your rips

1. **Pick a folder** on the internal storage or an attached drive, e.g. `EverSoloMusic`, and tap **Scan this folder**. Every folder with audio files counts as an album. You can scan a whole library or one artist.

   ![Choosing the EverSoloMusic folder](docs/screenshots/1-choose-folder.jpg)

2. **Watch it check.** Each album is compared with its release on MusicBrainz. Nothing is changed while it checks.

   ![Checking album 15 of 143](docs/screenshots/2-checking.jpg)

3. **Read the results.** Every album lands in one of four groups: **Fixable** (tags it can correct), **Re-rip** (missing, empty or cut-short tracks that only ripping again will fix), **OK**, and **Not checked** (it couldn't match the album with confidence, so it leaves it alone). Problems show up while it's still checking; here it caught two discs of a Beatles box set that only half ripped:

   ![1967-1970 Disc 2: 3 of 14 tracks, needs a re-rip](docs/screenshots/rerip-found.jpg)

4. **Tap an album** to see exactly what would change, file by file, and tap **why** for a plain-words explanation.

   ![Abbey Road: the track count is missing from all 17 files](docs/screenshots/4-album-detail.jpg)

5. **Fix it.** Tap **Fix this album**, or **Fix all** on the results screen for the whole list. It tells you what will happen before it does anything.

   ![Fix The Beatles, Abbey Road? 17 tag changes in 17 files](docs/screenshots/5-confirm.jpg)

6. **Update your library** on the Eversolo afterwards so it reads the new tags. It may start on its own. Changed your mind? **Undo history** puts the old tags back. It keeps its records in `Download/FixMyRips/undo` on the Eversolo's own storage, so don't delete that folder if you want to be able to undo.

   ![Fixed The Beatles, Abbey Road](docs/screenshots/6-fixed.jpg)

**Save report** keeps the full list, including what needs re-ripping, as a text file in the Eversolo's Download folder.

**What it fixes**
- **Track numbers that start at 0.** The Eversolo CD Ripper numbers the first track 0. Fixed only when every file is exactly one below the number in its file name.
- **A missing track total**, so players can show "track 3 of 17". Added only when the rip check found the album complete.
- **A missing disc number and disc total** on multi-disc sets, taken from "Disc 1", "Disc 2" folder names, and only when the sibling discs run 1 to N.
- **Second discs in a dated folder.** When an album's folder name is already taken, the Eversolo CD Ripper puts the next disc in a folder like `Album-20250824181140` instead of "Disc 2". FixMyRips matches each folder's track titles against the release on MusicBrainz and adds the right disc numbers. The folder names stay as they are. A dated folder that turns out to be a second copy of the same disc is pointed out instead, and left alone.

- **Song titles for a disc the CD Ripper didn't recognise.** When the Eversolo can't find a disc online, it labels the songs "Track-01", "Track-02" and so on. Give the album its artist and album name and FixMyRips does the rest: it finds the album on MusicBrainz and adds the real song titles. It uses an edition only if it has exactly as many tracks as your rip, each within 3 seconds of your file's length; if two such editions disagree on the titles, it adds none. Titles you already have are never changed. FLAC only, for now.
- **File names like `01 Track-01.flac`**, renamed to `01 Make It With You.flac`. Only when you tick it on the confirm screen. A cue sheet or playlist that lists the files by name is updated with them, and Undo renames everything back.

- **One artist spelled two ways** ("Beatles" and "The Beatles"). You choose the spelling; only artist tags that exactly match the other spelling change, so guest credits ("feat.") stay as they are. FLAC only, for now.

Every rule skips when it can't be sure, and says why. **A wrong tag is worse than a missing one.** Works on FLAC and MP3.

## Scan a CD with your phone: is it ripped?

You're standing at your CD shelf, a disc in your hand, and you can't remember: did I already rip this one? Was it the one that stopped halfway? Is it even the same edition? If you have a few hundred CDs, the hardest question is often the simplest one, and scrolling the library on the Eversolo to find out gets old fast.

This one is for you. **Rip Inventory** answers it from the shelf, with the phone already in your pocket. Snap the barcode, get an answer, put the CD back or on the to-rip pile, pick up the next one.

1. On the Eversolo, open FixMyRips and tap **Rip Inventory**. It shows a web address for your home network. Keep that screen open while you scan.

   <!-- TODO(1.0.2): retake from the current build; the screen's wording has changed since this shot. -->
   ![Rip Inventory on the Eversolo, showing the address to open on your phone](docs/screenshots/inventory-1-eversolo.jpg)

2. Open that address in your phone's browser (Safari or Chrome). No app to install on the phone.
3. Tap **Snap a CD barcode** and take a photo of the barcode on the back of the case. Or type an artist or album.
4. It answers in one line: **Ripped**, **Ripped, but needs a re-rip** (and which tracks), **Ripped, but a different edition** (this CD has 17 tracks, your rip has 14), or **Not ripped yet**.

| Snap a barcode | Not ripped yet | Ripped, and it matches |
|---|---|---|
| ![The phone page](docs/screenshots/inventory-2-phone.jpg) | ![A CD that isn't in the library](docs/screenshots/inventory-3-not-ripped.jpg) | ![A CD that is ripped, with its folder](docs/screenshots/inventory-4-ripped.jpg) |

Turn on **Stack mode** and anything that still needs ripping goes on a list as you work through the shelf, so you finish with a pile and a to-do list.

It judges editions by track count, not by catalogue number. Several pressings of the same album share one disc, so a different number on the case doesn't mean a different CD. A different track list does.

**Where its answers come from.** Rip Inventory answers from the library list FixMyRips saves each time a folder scan finishes, so scan your music folder first. If your music lives in more than one folder (say `Music` and `EverSoloMusic`), scan each one: every scan adds that folder's albums to the same list and leaves the others in place. Rescan a folder after you rip more CDs into it.

The list is saved as `Download/FixMyRips/library.json` on the Eversolo's own storage, next to the undo records in `Download/FixMyRips/undo`. Leave that `FixMyRips` folder in place: delete it and Rip Inventory has nothing to answer from until you scan again, and Undo history loses the fixes it could put back.
The phone page only works on your home network, only while that screen is open on the Eversolo, and it only reads. The barcode is looked up on MusicBrainz, the free music database.

### 🖼️ Also from me: AddMyCoverArt

Rips with a blank disc where the cover should be? **[AddMyCoverArt](https://github.com/malbers/addmycoverart)** finds the missing album art for every album in a folder and saves it next to your tracks, right on the Eversolo. Same install as this one, same approach: it never changes your music, it only adds a `folder.jpg`. Fix the tags with FixMyRips, then fill in the covers.

### 📊 Also from me: EverSignal

Ever wondered whether your music really reaches your DAC untouched? **[EverSignal](https://github.com/malbers/eversignal)** is a now-playing screen for the Eversolo DMP-A6 that shows the whole signal path, from the file to the output port, and tells you whether it's bit-perfect. Plus five pages of every stat the player reports. It only reads, it never writes. Same install as this one.

### 👂 Also from me: EverEQ

Had a hearing test? **[EverEQ](https://github.com/malbers/evereq)** turns your audiogram into a Parametric EQ for your Eversolo. You type in the chart with the remote, it works out the EQ, walks you through entering it on the Eversolo's own EQ screen, then reads it back and tells you whether every band landed. It only reads, it never changes anything on your player. Free, and it installs the same way.

## Staying up to date

Once a day it checks for a new version. When one is out, an **Update available** button appears; one tap downloads it to the Download folder, and you install it from the Files app. No computer needed.

## What it never does

- It never changes the music. Only the tags (the labels stored inside each file) change. Each file's audio is fingerprinted before and after a fix; if anything other than the tags changed, the file is put back straight away.
- It never moves or deletes a file or folder. It renames files only when you tick **Also rename** on the confirm screen (placeholder names like `01 Track-01.flac`), and never renames a folder.
- It never changes anything until you tap **Fix**, and it shows you every change first.
- Every fix can be undone. **Undo history** puts the old tags back, one album at a time or a whole **Fix all** run with **Undo all**. The undo records are kept in `Download/FixMyRips/undo`, so they survive reinstalling the app. Don't delete that folder.
- The only other files it writes go to `Download/FixMyRips` and the Download folder: the library list, a saved report, or a downloaded update.
- No Google Play, no Google services, no accounts, no analytics.

The app contacts only `musicbrainz.org`, pacing its requests to stay well inside MusicBrainz's limits, plus GitHub (`api.github.com`) at most once a day to see whether a newer version is out. Nothing about you or your music is sent beyond the album or barcode being looked up.

## Download

Get the latest `FixMyRips-<version>.apk` from the [releases page](https://github.com/malbers/fixmyrips/releases/latest).

Download it to your laptop or desktop, not to the Eversolo. The next section shows how to get it from your computer onto the Eversolo.

## Install

**What you're doing:** an `.apk` file is an Android app. The Eversolo runs Android underneath, so it can install apps that aren't in its app store, a process usually called "sideloading". There are three ways to get the file onto the Eversolo. Each takes a couple of minutes, and you only do this once.

**For Options B and C:** your computer and the Eversolo must be on the same home network (the same Wi-Fi, or plugged into the same router).

### Option A: from a USB thumb drive

No network needed.

1. **Copy the APK onto a USB thumb drive** (FAT32, exFAT or NTFS, which covers almost any drive).
2. **Plug it into a USB port on the back of the Eversolo.**
3. **Open the Files app**, pick the USB drive in the list on the left, and go to the folder with the APK.
4. **Tap `FixMyRips-<version>.apk`, then Install.** If it asks to allow installs from unknown sources, turn that on for Files.
5. **Tap Done**, then find it in the **Apps** tab.

**Tip:** one thumb drive can carry all four of my Eversolo apps (FixMyRips, [AddMyCoverArt](https://github.com/malbers/addmycoverart), [EverEQ](https://github.com/malbers/evereq) and [EverSignal](https://github.com/malbers/eversignal)), so you can install them in one go.

### Option B: the Eversolo's upload page

1. **Find the Eversolo's address.** On the Eversolo, go to **Settings > Network Settings > Transfer**. Under **Method 1** it shows a web address that starts with `http://` and ends in `:9587`. Yours will have its own numbers in place of the `192.168.1.x` you'll see in these examples.

   ![Eversolo Transfer screen, Method 1](docs/install/1-transfer-screen.jpg)

2. **Open that address on your computer.** Type it exactly as shown, including the `:9587` at the end, into the address bar of any browser (Chrome, Safari, Edge) and press Enter. The Eversolo's upload page opens. Click **Upload Apk** at the right.

   ![Eversolo web upload page with the Upload Apk button](docs/install/2-upload-page.jpg)

3. **Send the app.** Click **Select APK File**, find `FixMyRips-<version>.apk` where you downloaded it (usually your Downloads folder), and choose it. It uploads and installs on the Eversolo by itself.

   ![Select APK File](docs/install/3-select-apk.jpg)

4. **Find it on the Eversolo.** On the home screen, open the **Apps** tab. FixMyRips is listed there.

### Option C: copy it over the network, then tap to install

Use this if the upload page doesn't work for you, or if you already copy music to the Eversolo this way.

1. **Find the network share address.** On the same **Transfer** screen, **Method 2** shows an address for Windows (starts with `\\`) and one for Mac (starts with `smb://`).
2. **Open it on your computer.**
   - **Windows:** open File Explorer, click in the address bar at the top, type the `\\` address and press Enter.
   - **Mac:** in Finder, choose **Go > Connect to Server** (or press Cmd+K), type the `smb://` address and click Connect. If it asks how to connect, choose **Guest**.
3. **Copy the APK** into any folder on the Eversolo, for example the `Download` folder on its SSD. Drag it in like any other file.
4. **Install it from the Eversolo.** On the Eversolo, open the built-in **Files** app, go to the folder you used, tap `FixMyRips-<version>.apk` and tap **Install**. (If you already have an older version, it says it will install an update instead. That's fine: your undo history is kept.)

   <!-- TODO(1.0.2): screenshot of the Install prompt (Michael). -->

5. **Tap Open** to start it now, or find it later in the **Apps** tab.

   <!-- TODO(1.0.2): screenshot of the Apps tab with FixMyRips (Michael's homescreen shot). -->

   <!-- Option B step 4 ("Find it on the Eversolo") can reuse the same Apps tab shot. -->

### First launch: give it access to your music

The first time you open it, the app asks for permission to read your music folders and, when you tap Fix, correct their tags. Android asks this in two steps, and both are needed.

1. **Tap Grant access.** The screen explains what the app will and won't do with your files.

   ![Permission screen](docs/install/first-1.jpg)

2. **Turn on the switch** next to **Allow access to manage all files**. Android's wording sounds alarming because this is a broad permission. FixMyRips uses it only to read your folders, change tags when you tap Fix, and save its list, undo records, reports and updates to Download. Then press the back arrow (top left) to return to the app.

   ![All files access](docs/install/first-2.jpg)

3. **Tap Allow** on the pop-up that follows. The app opens on the list of your drives, ready to pick a music folder.

   ![Allow access pop-up](docs/install/first-3.jpg)

### Updating later

When a new version is out, tap **Update available** at the bottom left of the folder screen, next to **Rip Inventory**. It downloads the new version to the Eversolo's Download folder. Then open the **Files** app, choose **Storage** on the left (the Eversolo's own storage, not the SSD), open **Download**, tap the new FixMyRips APK and tap **Install**. It installs over the old version; your undo history is kept.

You can also download any version from the [releases page](https://github.com/malbers/fixmyrips/releases) on your computer and use any of the options above.

### Is this file really from me?

Every official release is signed with the same key. If you want to check a copy you got somewhere else, its SHA-256 certificate fingerprint should be:

```
b65d2e5f181f31fc839b91d5c37004aea3ba742a3e93aab2696430492feb159b
```

An APK with a different signer did not come from here.

## What's new

Newest first. Every version is also on the [releases page](https://github.com/malbers/fixmyrips/releases).

**1.0.3** (13 December 2026)
- **New: song titles for a disc the CD Ripper didn't recognise.** Instead of "Track-01", "Track-02"…, FixMyRips adds the real song titles from MusicBrainz, once the album has its artist and album name. It only uses an edition whose every track matches your rip's length within 3 seconds. On my own library it named all 20 songs of Bread's *Anthology of Bread*. FLAC for now.
- **New: rename `01 Track-01.flac` to `01 Make It With You.flac`.** Optional, ticked on the confirm screen. A cue sheet that lists the files is updated too, and Undo puts the old names back.

**1.0.2** (2 November 2026)
- **New: Undo all.** A Fix all run can now be undone in one tap from Undo history, instead of album by album. (Fixes made with older versions still undo one album at a time.) Undo history also has a search box and a Newest / A-Z sort, so one album is easy to find in a long list.
- **New: folder dates.** The folder browser shows each folder's date, so two copies of the same album are easy to tell apart.
- **Better second-copy spotting.** When a first rip lost a track and the CD Ripper left it as an untagged `Track-12.flac`, a later re-rip of the same disc is now recognised as a second copy, not left as "couldn't confirm". Second copies are also labelled **2nd copy** in the results list, so they don't hide behind "OK".
- **New: artist names spelled two ways.** One album says "Beatles", the rest "The Beatles", so the Eversolo lists two artists. FixMyRips spots it, tells you which spelling most of your albums use, and lets you pick the one to keep. It never picks on its own. FLAC for now; MP3 albums are listed but not changed yet.
- Undo history now says when an album's folder was moved or renamed after a fix, instead of failing when you tap Undo.
- The buttons moved to the bottom left, out of the way of the Eversolo's on-screen navigation.

**1.0.1** (31 October 2026)
- **New: second discs in a dated folder.** The CD Ripper sometimes names disc 2 `Album-20250824181140` instead of "Disc 2", so players show the set as two unrelated albums. FixMyRips now works out which disc each folder is from its track titles on MusicBrainz and adds the disc numbers, without renaming anything. On my own library it sorted out Mellon Collie and a Three Dog Night set, and flagged a second copy of another album instead of calling it disc 2.
- The confirm screen scrolls, so the full explanation is readable when you fix many albums at once.

**1.0.0** (31 October 2026)
- First release. Checks every album against MusicBrainz, fixes track numbers that start at 0, missing track totals and missing disc numbers, and lists the discs that need re-ripping.
- Every fix shows its changes first, fingerprints the audio before and after, and can be undone.
- Rip Inventory: scan a CD's barcode with your phone to see if it's already ripped.
- FLAC and MP3.

## Tested on

Eversolo DMP-A6 (Gen 1), Android 11, with CD Ripper FLAC rips. It should work on other Android-based streamers, but that is untested.

## Building from source

Java, plain Android SDK, no third-party libraries in the app code. The phone page decodes barcodes with [@zxing/library](https://github.com/zxing-js/library), bundled unmodified (see [THIRD_PARTY.md](THIRD_PARTY.md)). JDK 17, then:

```
gradlew assembleRelease testDebugUnitTest
```

Release builds are signed with a key kept outside the repo (`scripts/new-signing-key.ps1`); without it they fall back to the debug key.

## Credits

Album, release and barcode data from [MusicBrainz](https://musicbrainz.org), run by the MetaBrainz Foundation. Barcode reading by [ZXing](https://github.com/zxing-js/library).

## Licence

Copyright 2026 Michael Albers ([@malbers](https://www.youtube.com/@malbers)). Licensed under the [Apache License 2.0](LICENSE).

You're welcome to use it, modify it, build on it and send improvements. If you redistribute it or something built from it, keep the [NOTICE](NOTICE) file with it so the credit travels along. The licence doesn't cover the name: please don't publish a modified version as "FixMyRips" or as coming from me.

Contributions are welcome. Anything you submit to this repository is accepted under the same Apache 2.0 licence.

## My other apps

Free, and made for the same Eversolo:

- 📊 **[EverSignal](https://github.com/malbers/eversignal): see what your Eversolo is really playing.** A now-playing screen for Eversolo streamers that shows the whole signal path, from the file to the output port, and tells you in plain words whether it's bit-perfect. It also measures each album's dynamic range and shows lyrics in time with the music. **[Get EverSignal](https://github.com/malbers/eversignal#download)**
- 🖼️ **[AddMyCoverArt](https://github.com/malbers/addmycoverart): fill in the missing album art.** Finds the missing cover for every album in a folder and saves it next to your tracks, right on the Eversolo. It never changes your music, it only adds a `folder.jpg`. **[Get AddMyCoverArt](https://github.com/malbers/addmycoverart#download)**
- 👂 **[EverEQ](https://github.com/malbers/evereq): tune your Eversolo to your hearing.** Type in your hearing test (audiogram) with the remote and EverEQ works out a Parametric EQ for it, walks you through entering it on the Eversolo's own EQ screen, then reads it back and tells you if every band landed. It only reads, it never changes anything on your player. **[Get EverEQ](https://github.com/malbers/evereq#download)**

All of them install the same way as this one. And the videos that go with all four: **[youtube.com/@malbers](https://www.youtube.com/@malbers)**
