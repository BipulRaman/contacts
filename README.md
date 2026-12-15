# Private Contacts

A native Android address book (Kotlin, Jetpack Compose) that looks and works like **Google Contacts**, made to be your only contacts app: it keeps **all** your contacts, and any one you mark **hidden** stays **out of Android's shared contacts database**, so WhatsApp, Truecaller, social and other apps that read your phone's contacts can't see it. The others (**open** contacts) go on showing in WhatsApp, the phone app and everywhere else. One tap calls a contact or opens their WhatsApp chat.

| Calls | Contacts | Contact page | Organise |
|---|---|---|---|
| Your phone's calls with names, **hidden contacts' too** (the phone app shows only their numbers); **search** by name or number; **All · Missed · Hidden** filters; tap a call for its details, every call with that number, and **Block number**; one-tap **Call** and **WhatsApp** | **All · Open · Hidden**, each with its count, searched together, hidden ones marked with an eye; **Hide / Unhide** selected contacts (with Undo); search pill with a label filter, favourites on top, A–Z with sticky letters; names across the whole row, **swipe** one for **Call**, **Message** or **WhatsApp** (your pick, in Settings) | Photo or coloured initial, round **Call / WhatsApp / Message / Email** buttons, the **Hidden from other apps** switch, every number with its own WhatsApp and Message buttons (long-press: copy, default, block), recent calls, addresses, birthdays with age, labels | Merge & fix duplicates, labels, backup, import, export, move in phone contacts, trash |

---

## How it keeps contacts private

Apps that hold Android's contacts permission (WhatsApp, Telegram, Truecaller, social apps…) read the phone's shared contacts database. Private Contacts keeps every contact in its own app-private database and photo folder, which Android's app sandbox keeps from every other app, and **publishes only the open ones** to the shared database, under an account of its own (**Settings → Accounts → Private Contacts**): a moment after you add, edit, hide or unhide a contact, the shared copy follows. **Hidden** contacts are never written there, so other apps can't see them.

- **No internet permission.** It declares `CALL_PHONE` (asked the first time you tap Call; refuse it and calls open in the dialer), `POST_NOTIFICATIONS` (for Caller ID on Android 13+), and, used only once you allow them, `READ_CONTACTS` and `WRITE_CONTACTS` (to publish the open contacts, and to move in the contacts kept in the phone's contact list before) and `READ_CALL_LOG` (the Calls tab, read only). Without contacts access everything works in the app, but other apps can't see the open contacts. A test keeps that list from growing.
- **Contacts leave the app only when you send them:** export, share, or the backup file you pick (below). The export dialog reminds you that anyone with the file can read it.
- **Backups.** Pick a file once (Organise → Backup), in Google Drive, OneDrive or on the phone, and every contact is saved to it a few seconds after every change. Drive or OneDrive upload it, so the app itself never goes online. Use the same file on a second phone to keep both in sync: changes from the other phone are shown to you before anything is applied. Contacts and photos also go into Android's cloud backup, but only when it's end-to-end encrypted with your screen lock, and into device-to-device transfers to a new phone. The backup file isn't encrypted.

### Hide and unhide contacts

The **Contacts** tab has three lists: **All**, **Open** (WhatsApp and other apps see them) and **Hidden** (only in this app). Search looks in all of them: on Open or Hidden, a search that finds people in the other list says so ("2 more in Hidden · Show all"). What you type stays until you clear it (✕, or Back once the keyboard is away), even on other tabs: Back with the keyboard up only puts the keyboard away.

- **Hide or unhide one contact:** the **Hidden from other apps** switch on its page (or in the editor). It takes effect at once, with Undo.
- **Hide or unhide several:** long-press them and tap the eye (or the open eye).
- **New contacts** are open, unless made on the Hidden list (the editor's switch shows which); imported files ask (**Hide from other apps**), and backups bring each contact back as it was.
- Contacts kept from before this version were all hidden, and stay hidden.

### Bring all your contacts here

Allow contacts access (the banner at the top of the list, or **Organise**), and the contacts you saved before in your Google account or on the phone are counted: **Move here** brings them in, with every detail, photo and label (details the app has no field for, like chat handles or Google's custom fields, go to the notes). The box says where they are ("From Google · you@gmail.com (3), This phone (2)") and names every account they'll be removed from. Someone already here (the same person, or linked to them in the phone's contact list) gets what's new added to them and otherwise stays as they are, hidden or open; nothing is replaced or sent to Trash. They're published under the app's account first, so WhatsApp never loses their names, and only then removed from your Google account and the phone's contact list (Google keeps deleted contacts in its Trash for 30 days). From then on, this app keeps them, so keep **Backup** on: Google doesn't any more.

Only your own contacts count: other apps' copies of them (WhatsApp, Telegram, Google Meet, Signal…, which sync read-only copies) are left alone. The app declares the apps that sync contacts or have accounts in its manifest, as Android 11+ requires before it shows one app another's contact sync; without that, those copies looked like yours and kept coming back after being moved in (fixed in 1.10.1, which also takes the bits of those apps' data that went to the notes back out).

### What WhatsApp sees

WhatsApp names a chat only after the numbers in the phone's contacts, so chats with open contacts show their names and chats with hidden contacts show their phone number (and the profile name they chose in WhatsApp). The WhatsApp button doesn't need the number saved anywhere: it opens the chat directly (via `wa.me`), in WhatsApp or WhatsApp Business.

### The phone's own features

Open contacts are ordinary contacts to the rest of the phone, with their name, numbers (the default one marked), photo and favourite star: the phone app names their calls and lists them in its favourites, Messages and WhatsApp name them, and so do the car's Bluetooth phonebook and voice assistants. Hidden contacts are strangers to all of these (that's the point); Private Contacts names them in its own **Calls** tab and, as the Caller ID app, when they call.

**Blocking numbers** works as it always has: Android keeps one block list, in the phone app, for calls and texts from any number, saved or not. Android lets only the phone and messaging apps change it, so **Block number** (on a number's long-press menu, or in a call's details) opens the phone app's **Blocked numbers** with the number copied: tap **Add a number** and paste.

---

## Features

- **Contacts list** like Google Contacts: search by any part of a name, company, email, note… (accents ignored), or by digits of a number in any format; favourites first, then A–Z with sticky letters; sort by first or last name and show "First Last" or "Last, First".
- **All · Open · Hidden** (tabs at the top of the Contacts list, each with its count): every contact, or only the open or the hidden ones. In All, hidden contacts carry a small eye badge. Every contact, open or hidden, is edited, labelled, merged, starred and deleted here alike. **+** creates an open contact, or on Hidden a hidden one.
- **Calls tab**: your phone's call history with names put to the numbers, hidden contacts' included (the phone's own call log can only show their numbers). Calls are grouped by day, and back-to-back calls with one person on one row with their count; missed calls are red. **Search calls** by name (anything the contact's search finds, or the name the phone had for a number) or by part of the number, within the filters **All**, **Missed**, **Hidden**. Tap a call for its details: who it was, whether they're hidden, Call / WhatsApp / Message, every call with that number, **View contact** (or for a number nobody has, **Create contact** or **Save as hidden contact**), and **Block number**. The keypad button opens the phone's dialer.
- **Filter by label**: the filter button at the end of the search bar shows only contacts in the labels you tick (in any of them), with a count of how many are ticked. Two special filters sit above the labels: **Untagged** (in no label) and **Multiple tagged** (in two or more); they combine with labels the same way. Chips under the search bar show the labels; tap one to drop it. Filtered to one label, **+** creates the new contact in it.
- **Swipe actions.** Rows show the whole name; swipe a contact to the left and its buttons slide in: **Call**, **Message** and/or **WhatsApp**, as chosen in **Settings → Swipe actions** (Call and WhatsApp to start with). One row stays open at a time; a tap or a scroll closes it. **Call** places the call straight away (or opens the dialer, if you prefer, in Settings). **WhatsApp** and **Message** use the contact's default number, else their first mobile. Numbers are saved with their country code; old ones without one use the country from Settings (by default the SIM's, else India). Long-press a button to choose another number. Screen readers offer the same buttons as the row's actions.
- **Contact page.** The **Hidden from other apps** switch, and with call history access, its **recent calls**. Tap a number to call it, long-press to copy it, make it the default or block it. Emails, addresses (opened in Maps) and websites open in their apps. Birthdays show the age.
- **Editing** with every field Google Contacts has: name prefix, first, middle, last and suffix, phonetic names, nickname, company, job title and department, phones, emails, addresses, birthday and other dates (year optional), websites, relationships, notes, labels and a photo from the system photo picker (no storage permission). Leaving with unsaved changes asks first.
- **Names in one piece** (Settings → **Save full name as first name**): the editor has one **Full name** field, saved whole as the first name, so nothing is split out as a prefix, middle or last name, or suffix. A contact saved in parts opens with its name joined, and is saved whole. Names searched for ("Create contact") and imported from vCard, CSV, Excel or LDIF files stay whole too (a vCard's own full name is kept as it is); backups restore and sync exactly as saved.
- **Country codes**, as in Google Contacts: each phone number has its country's flag and code beside it (the country from Settings, by default the SIM's, else India). Tap it to pick another country, or type or paste a number with its own "+code" and the country switches to match. Every number is saved with its code ("+91 98765 43210"), except short codes such as 121 or \*123#, which only dial as they are.
- **Select** contacts (long-press) to hide or unhide, delete, share, star, add to a label, export or merge them.
- **Labels:** create, rename, delete; add contacts to one; on a label's page, tap a contact to open it, or swipe it for **Remove from label** (with Undo) next to its Call / Message / WhatsApp buttons; share or export a whole label. **Untagged**, after the labels in Organise, lists everyone in no label.
- **Merge & fix** finds contacts sharing a full name, a number or an email, and merges each group into its richest contact (or dismisses it). Whenever the contacts being merged have different names (here, from a selection, or **Merge all**, one group after another, with **Skip**), it asks **which name to keep**; everything else is combined, and the extra copies go to Trash. Moving phone contacts in adds to the contact already here instead, keeping its name.
- **Trash** keeps deleted contacts for 30 days. Deleting also offers Undo.
- **Automatic backup** (Organise or Settings → Backup): pick or create a file once (in Google Drive, OneDrive or on the phone) and every contact, with photos, labels and Trash, is saved to it a few seconds after any change, and checked again when you open the app. Drive or OneDrive upload it as their own settings allow; the app itself has no internet access. The Backup screen shows the file, where it is and the last backup (or what needs you), with **Back up now**, **Use another file** and **Turn off**.
  - **New phone or reinstall:** tap **Restore from a backup** on the empty contacts screen (or **Use an existing backup file** in Backup) and pick the file. With no contacts on the phone yet, they come back as the file has them, and backups carry on to that file.
- **Syncing two phones (reviewed, never silent):** point both phones at the same backup file (on the second, **Use an existing backup file**) and they stay in sync through it. Guardrails:
  - **Fingerprint + reference copy:** each phone keeps the SHA-256 of the file it last wrote or synced, and a private copy of it. The file is only written over when it's still exactly that file.
  - **Three-way review:** a file changed elsewhere is compared three ways (last synced, this phone, the file). Only this phone's own changes are written without asking. Anything from the other phone shows a banner on the Contacts tab and a **review screen** listing each contact added, edited (which fields: name, phone numbers, notes…), moved to Trash, restored or deleted, on either side, and labels created or deleted. For contacts **changed on both phones** you pick which version to keep (the newer one is picked to start with). Then **Sync**, **Keep this phone's contacts**, or **Not now**.
  - **Warnings:** an **older copy** of the file (a save counter in the file catches it being put back to an earlier version, or both phones saving at once; this phone's newer versions are kept unless you choose otherwise), **many removals** at once (an extra confirmation is needed), and the **first sync** with a file (nothing is deleted, since deletions can't be told apart from additions, and the same contact added on both phones isn't doubled).
  - **Nothing is lost without a copy:** **Undo last sync** puts this phone's contacts back as they were (until they change again), and a replaced backup file (changed or damaged) is kept on the phone, with **Import contacts from it**.
  - **Checked again just before writing**, and every write read back and compared. Never written over: files that aren't Private Contacts backups, files from a newer version of the app, and a synced file that turns unreadable or empty (until you choose to replace it).
- **Caller ID** (Android 10+): shows the name when a hidden contact calls (see [Notes & limitations](#notes--limitations)).
- **Bottom tabs:** Calls, Contacts (where the app opens), Organise, Settings.
- **Settings** (the last tab at the bottom): sort and name format, full names saved as the first name, light/dark/system theme, Material You colours (Android 12+), the country for numbers without a code, one-tap calling, WhatsApp or WhatsApp Business, the buttons a swiped contact shows, Caller ID.
- `.vcf` files opened or shared from any app (Files, Gmail, WhatsApp…) go to the import preview.

### Import & export formats

| Format | Import | Export | Notes |
|---|:-:|:-:|---|
| **vCard** `.vcf` 2.1, 3.0, 4.0 | ✓ | ✓ | Google Contacts, iPhone/iCloud, Android, Outlook. Exports 3.0 by default; photos, custom labels and favourites included |
| **Google CSV** | ✓ | ✓ | Google Contacts' own CSV export and import format |
| **Outlook CSV** | ✓ | ✓ | Outlook, Outlook.com, Microsoft 365 |
| **Other CSV** | ✓ | | Any spreadsheet: headers like Name, Mobile No., Email ID are recognised, and files without a header too; `,` `;` or tab separated |
| **Excel** `.xlsx` | ✓ | ✓ | Exports Google CSV's columns; opens in Excel or Google Sheets |
| **LDIF** `.ldif` | ✓ | ✓ | Thunderbird and other address books (exported with Thunderbird's attributes) |
| **Full backup** `.json` | ✓ | ✓ | Everything, photos and labels included, to restore here |

The format is detected from the file's contents, not its name, and any text encoding works (UTF-8, UTF-16, the charset a vCard declares, else Windows-1252). Before importing, a preview counts the contacts and those you already have, and offers **Skip duplicates** or **Import all**.

---

## Stack

- **Kotlin** on the Android SDK with **Jetpack Compose + Material 3** (Google Contacts' own design system); besides Compose only `activity-compose`, `core-ktx` and `exifinterface`: no network, database or image libraries (SQLite and the CSV, vCard, LDIF, XLSX and JSON code are the app's own)
- **minSdk 26** (Android 8.0), **targetSdk 37** (Android 17), edge-to-edge, predictive back
- Android Gradle Plugin 9.4 (built-in Kotlin), Gradle 9.8 wrapper, JDK 17+
- Tests: JUnit + Robolectric (formats, storage, phone numbers, permissions, automatic backup and two-phone sync, publishing and moving in contacts through a fake contacts provider, and Compose UI tests of the swipe buttons, labels and Untagged, blocking, the All/Open/Hidden lists and Hidden switch, searching contacts and calls, picking the name when merging, the Calls tab and the Backup screen)

---

## Project layout

Everything lives inside [app/](app/), a single-module Gradle project. The repo root only holds repo-wide metadata.

```
contacts/                                  # repo root: metadata only
├─ README.md, LICENSE, CODE_OF_CONDUCT.md, .gitignore, .gitattributes
├─ .github/workflows/
│  ├─ build-and-release.yml                # builds the signed APK when a GitHub Release is published
│  └─ setup-keystore.yml                   # one-time: prints keystore for repo secret
└─ app/                                    # the Android project: run all Gradle commands here
   ├─ settings.gradle.kts, build.gradle.kts, gradle.properties, proguard-rules.pro
   ├─ gradlew, gradlew.bat, gradle/wrapper/
   └─ src/
      ├─ main/
      │  ├─ AndroidManifest.xml            # 5 permissions (no internet), .vcf open/share filters, Caller ID service, the app's account
      │  ├─ java/in/bipul/contacts/
      │  │  ├─ ContactsApplication.kt      # the store, settings, automatic backup, publishing, the phone's calls, shared app-wide
      │  │  ├─ MainActivity.kt             # Compose host; .vcf files opened/shared from other apps
      │  │  ├─ data/
      │  │  │  ├─ Contact.kt               # the contact model (phones, emails, addresses, dates, labels…)
      │  │  │  ├─ ContactStore.kt          # private SQLite store: save, star, labels, trash, merge, import, applying a reviewed sync
      │  │  │  ├─ ContactJson.kt           # how a contact is stored (and backed up) as JSON
      │  │  │  ├─ ContactSync.kt           # three-way sync: what changed on each phone, conflicts, the merge the user agreed to
      │  │  │  ├─ Directory.kt             # list order, search, duplicate finding and merging
      │  │  │  ├─ Photos.kt                # contact photos: upright, square, 512 px JPEG
      │  │  │  └─ Settings.kt, Sync.kt     # preferences; what the backup file carries between phones
      │  │  ├─ formats/                    # import and export
      │  │  │  ├─ Formats.kt               # format detection, import/export entry points
      │  │  │  ├─ VCardReader.kt, VCardWriter.kt   # vCard 2.1 / 3.0 / 4.0
      │  │  │  ├─ Csv.kt, CsvImport.kt, SpreadsheetCsv.kt   # CSV parsing; Google, Outlook and other CSVs
      │  │  │  ├─ Xlsx.kt                  # Excel workbooks (read and write)
      │  │  │  ├─ Ldif.kt                  # LDIF (Thunderbird)
      │  │  │  ├─ JsonBackup.kt             # full backups
      │  │  │  └─ ContactBuilder.kt, Dates.kt, TextDecoding.kt   # shared by the readers
      │  │  ├─ actions/
      │  │  │  ├─ QuickActions.kt          # call, dial, SMS, email, maps, web, WhatsApp intents; sharing as .vcf
      │  │  │  ├─ PhoneNumbers.kt          # numbers saved with their country code, formatting, matching numbers
      │  │  │  └─ CallingCodes.kt          # country calling codes and flags (from libphonenumber's metadata)
      │  │  ├─ phone/
      │  │  │  ├─ PhoneBook.kt             # the phone's address book: open contacts published there; contacts saved there before, read and removed
      │  │  │  ├─ PhoneMirror.kt           # keeps it in step with the app (a moment after each change); moving contacts in
      │  │  │  └─ AccountService.kt        # the app's own account (no password, never syncs), which published contacts are in
      │  │  ├─ calls/CallHistory.kt        # the phone's call history, read only
      │  │  ├─ callerid/                   # Caller ID: CallScreeningService + its notification
      │  │  ├─ backup/                     # automatic backup to the file the user picks, and reviewed two-phone sync through it (fingerprint, three-way review, undo)
      │  │  └─ ui/
      │  │     ├─ App.kt, Navigation.kt    # screens and back stack
      │  │     ├─ theme/Theme.kt           # Material 3 colours (+ Material You), 3D gradients
      │  │     ├─ components/              # contact rows and their swipe buttons, avatars, dialogs
      │  │     ├─ home/                    # bottom tabs; Contacts (All / Open / Hidden, label filter) and Organise
      │  │     ├─ calls/                   # the Calls tab and a call's details
      │  │     ├─ phone/                   # contacts access, moving in, the Hidden switch
      │  │     ├─ details/, edit/          # contact page, editor
      │  │     ├─ screens/                 # label, trash, merge, backup and sync review screens, and the Settings tab
      │  │     └─ transfer/Transfer.kt     # import preview, export formats, file pickers
      │  └─ res/
      │     ├─ drawable/                   # vector icons, launcher layers
      │     ├─ mipmap-anydpi/ic_launcher.xml  # adaptive launcher icon (+ themed monochrome layer)
      │     └─ values*/, xml/              # colours, strings, themes, backup rules, file sharing paths, the account
      └─ test/java/in/bipul/contacts/      # JVM + Robolectric tests (mirrors the packages above)
```

---

## Run locally

Requires **JDK 17+** and the **Android SDK** (Android Studio installs both). Open the `app/` folder in Android Studio and press Run, or:

```powershell
cd app
.\gradlew installDebug          # build + install on a connected device/emulator
.\gradlew testDebugUnitTest     # unit + Robolectric tests
.\gradlew lintRelease           # Android Lint, as the release build runs it
```

---

## Releasing an APK

APKs are built **only when a GitHub Release is published**. Pushes and merges to `main` never build or publish anything.

### Updates

The app never checks for updates itself. Release APKs are signed with a permanent key, and each release has a higher `versionCode`, so with Private Contacts already installed you just install the newer APK and Android updates the app in place, **keeping your contacts**.

That only holds while the key stays the same. It lives in the repository secret `DEBUG_KEYSTORE_BASE64` (alias `androiddebugkey`, password `android`), and a release build fails if the secret is missing or the APK ends up signed with any other key. **Never delete or replace that secret**: an APK signed with a different key can't update existing installs, so people would have to uninstall first and **lose their contacts** (export a backup first).

### One-time setup — generate a stable signing keystore

1. Push this repo to GitHub.
2. Go to **Actions → "Setup signing keystore (run once)" → Run workflow**.
3. Open the finished run and find the **"Print setup instructions"** step. It prints a base64 block between `BEGIN` / `END` markers.
4. Go to **Settings → Secrets and variables → Actions → New repository secret**:
   - **Name:** `DEBUG_KEYSTORE_BASE64`
   - **Value:** the base64 block from step 3 (no surrounding whitespace)
5. Save, keep a private backup of the keystore, and delete the workflow run (its log contains the key).

The keystore is **never committed to the repo**, only kept in the secret.

### Publish a release

1. **Releases → Draft a new release**, create a tag with a semantic version such as `v1.2.3` (or `1.2.3`) on the commit you want to ship, and **Publish**.
2. [.github/workflows/build-and-release.yml](.github/workflows/build-and-release.yml) runs the tests and Android Lint, builds the minified release APK, signs it, and attaches it to that release as `PrivateContacts-v1.2.3.apk` (usually within a few minutes).

The tag version is stamped into the APK: `versionName` = `1.2.3`, `versionCode` = `10203` (major × 10000 + minor × 100 + patch), so every newer version installs as an update over older ones. If the tag isn't in that format, or minor/patch reach 100, the release build fails.

**Install it:** download the APK from the release, copy it to your phone and tap to install (allow "Install unknown apps" once). If Private Contacts is already installed, this updates it in place and keeps your contacts.

### Build locally

```powershell
cd app
.\gradlew assembleRelease
```

The APK lands at `app/build/outputs/apk/release/PrivateContacts-release.apk`. Without extra configuration it is signed with your local debug key. To sign with the stable keystore instead, set `CONTACTS_KEYSTORE` to the keystore path (and, if they differ from the Android defaults, `CONTACTS_KEYSTORE_PASSWORD`, `CONTACTS_KEY_ALIAS`, `CONTACTS_KEY_PASSWORD`). Pass `-PversionCode=<n> -PversionName=<x.y.z>` to set the version.

---

## Before you publish — checklist

- `applicationId` (`in.bipul.contacts`) in [app/build.gradle.kts](app/build.gradle.kts): **must be globally unique** for the Play Store. Changing it makes it a different app: existing installs won't upgrade in place.
- App name: `app_name` in [app/src/main/res/values/strings.xml](app/src/main/res/values/strings.xml).
- Launcher icon: vector layers `ic_launcher_background.xml` / `ic_launcher_foreground.xml` / `ic_launcher_monochrome.xml` in `app/src/main/res/drawable/`.

---

## Notes & limitations

- **Android only** (8.0+).
- **Only on this phone, unless you back it up.** Contacts aren't synced to any account (the app's account only lets other apps see the open ones). Uninstalling the app deletes them from the phone, and the open ones from other apps (WhatsApp then shows numbers until you reinstall and restore), so turn on **Automatic backup** (Organise → Backup) to a file in Google Drive or OneDrive, or keep an encrypted Android backup on. Clearing the app's storage deletes them from the app, but the open ones stay in other apps and are read back once you allow contacts access again (hidden ones and labels need the backup).
- **Turning contacts access off** (or Android taking it back from an app left unused for months) takes the open contacts out of other apps: the app can no longer keep them in step, so a contact you hid meanwhile would stay visible. Allowing access again puts them back.
- **The backup file isn't encrypted**: anyone who can open it can read your contacts, so keep it in your own Drive or OneDrive, or on the phone. It's uploaded by Drive or OneDrive, as their own settings allow (Wi-Fi only, say); Private Contacts has no internet access of its own.
- **Syncing goes through the backup file**: both phones need the same one (in the same Drive, say), and Drive or OneDrive move it between them as fast as their own syncing allows. Changes from the other phone wait for your review, so they never come in in the background: open the app to see them. Android's own backup can't sync phones; it only restores once, when the app is installed.
- **Android's own backup** takes the contacts only when it's end-to-end encrypted with your screen lock (and in device-to-device transfers). Android decides when it runs, about once a day while the phone is charging and on Wi-Fi, and allows at most 25 MB per app, so automatic backup is the one to rely on.
- **Other apps show numbers, not names**, for hidden contacts: WhatsApp, the phone app's incoming-call screen and call log, Messages. That's the point: they can't read these contacts. Private Contacts' own **Calls** tab names them. For the same reason, phone settings that treat callers by whether they're contacts (Do Not Disturb's "calls from contacts only", screening or blocking "unknown" callers) treat hidden contacts as strangers.
- **Moving contacts in removes them from your Google account** (and the phone's contact list), on all your devices, once they're safely in the app and published; Google keeps deleted contacts in its Trash for 30 days. Contacts added to your Google account later (on another device, say), or changed there while moving in, show up as "still in your phone's contact list", to move in too. Ones with nothing the app keeps (only a photo) stay where they are.
- **Edit contacts only here.** Open contacts are copies the app keeps in step: changes made to them in another contacts app are overwritten the next time they change here. Labels stay in the app (they're not published as groups).
- **Two phones**: update the app on both. A backup file from this version can't be written by an older one (it says so), as that would hide every open contact.
- **Call history** is only read, never changed. Android treats it as a restricted permission: on recent Android versions, an app installed from a downloaded APK may first need **App info → ⋮ → Allow restricted settings**. Google Play lets only default phone apps ask for it, so a Play Store build would have to leave the Calls tab out.
- **Caller ID** (Android 10+) makes the name visible anyway when a hidden contact calls: in **Settings → Caller ID**, make Private Contacts Android's **Caller ID & spam app**, and allow notifications. A notification then shows who's calling (on the lock screen just "A private contact is calling"). It never blocks, silences or rejects a call; numbers you block in the phone app stay blocked, and the phone app's own spam protection keeps working. Android allows one Caller ID & spam app at a time, so this replaces any other one you chose (a spam blocker like Truecaller, say).
- **Calls** use your phone app; with one-tap calling on, Private Contacts asks for the **Phone calls** permission the first time. Refuse and it opens the dialer instead.
- **WhatsApp** opens through its public `wa.me` chat links, so WhatsApp has to know the number's country code: numbers saved without one use the country in Settings.
- **Photos** linked by URL in a vCard aren't downloaded (the app has no internet access); photos embedded in the file are imported.
- **Toolchain:** compileSdk 37 with Compose BOM 2026.09 (Compose 1.12, Material 3 1.4). Newer Compose releases need the compileSdk 37.1 platform.

---

## License

MIT — do whatever you want.