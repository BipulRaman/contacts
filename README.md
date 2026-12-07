# Private Contacts

A native Android address book (Kotlin, Jetpack Compose) that looks and works like **Google Contacts**, but keeps your contacts **out of Android's shared contacts database**, so WhatsApp, Truecaller, social and other apps that read your phone's contacts can't see them. One tap calls a contact or opens their WhatsApp chat.

| Contacts | Contact page | Highlights | Organise |
|---|---|---|---|
| Search pill with a label filter, favourites on top, A–Z with sticky letters; one-tap **Call** and **WhatsApp** buttons on every row (long-press either to pick another number) | Photo or coloured initial, round **Call / WhatsApp / Message / Email** buttons, every number with its own WhatsApp and Message buttons, addresses, birthdays with age, labels | Favourites, upcoming birthdays and anniversaries (with a WhatsApp wishes button), recently added | Merge & fix duplicates, labels, import, export, move from phone contacts, trash |

---

## How it keeps contacts private

Apps that hold Android's contacts permission (WhatsApp, Telegram, Truecaller, social apps…) read the phone's shared contacts database: every contact of the phone, SIM and Google accounts. Private Contacts never writes there. Its contacts live in its own app-private database and photo folder, which Android's app sandbox keeps from every other app.

- **No contacts permission, and online only for your Google Drive backup.** It declares `CALL_PHONE` (asked the first time you tap Call; refuse it and calls open in the dialer), `POST_NOTIFICATIONS` (for Caller ID on Android 13+), `ACCESS_NETWORK_STATE` (granted without asking; it lets automatic backups tell Wi-Fi from mobile data) and `INTERNET`, used only to back up to your Google Drive once you link your Google account. It talks to nothing else. A test keeps that list from growing.
- **Contacts leave the app only when you send them:** export, share, or a backup (below). The export dialog reminds you that anyone with the file can read it.
- **Backups.** **Link your Google account** (Organise → Backup), like WhatsApp, and every contact is backed up to your Google Drive a few seconds after every change. They go into a hidden folder of your Drive that only this app can open, and come back when you link the same account on a new phone. Or keep them in a file you pick (Google Drive, OneDrive or the phone), synced the same way, and **Back up now** saves one wherever you choose. Contacts and photos also go into Android's cloud backup, but only when it's end-to-end encrypted with your screen lock, and into device-to-device transfers to a new phone; **Organise → Backup** shows when Android last backed them up, or what's stopping it. Google Drive backups and backup files aren't encrypted.

### Move contacts from your phone

1. In your phone's Contacts app, select the contacts to hide.
2. Tap **Share** and choose **Private Contacts**: they're imported (with a preview first).
3. Back in the Contacts app, **delete them**, so other apps can't see them any more. If they were synced to your Google account, deleting them on the phone removes them there too.

Or export them there as a `.vcf` file and use **Organise → Import from file**. The same steps are in **Organise → Move from phone contacts**.

### What WhatsApp sees

WhatsApp names a chat only after the numbers in the phone's contacts, so chats with private contacts show their phone number. The WhatsApp button doesn't need the number saved anywhere: it opens the chat directly (via `wa.me`), in WhatsApp or WhatsApp Business.

---

## Features

- **Contacts list** like Google Contacts: search by any part of a name, company, email, note… (accents ignored), or by digits of a number in any format; favourites first, then A–Z with sticky letters; sort by first or last name and show "First Last" or "Last, First".
- **Filter by label**: the filter button at the end of the search bar shows only contacts in the labels you tick (in any of them), with a count of how many are ticked. Chips under the search bar show the labels; tap one to drop it. Filtered to one label, **+** creates the new contact in it.
- **One-tap actions.** **Call** places the call straight away (or opens the dialer, if you prefer, in Settings). **WhatsApp** opens the chat with the contact's default number, else their first mobile. Numbers are saved with their country code; old ones without one use the country from Settings (by default the SIM's, else India). Long-press either button to choose another number.
- **Contact page.** Tap a number to call it, long-press to copy it or make it the default. Emails, addresses (opened in Maps) and websites open in their apps. Birthdays show the age.
- **Editing** with every field Google Contacts has: name prefix, first, middle, last and suffix, phonetic names, nickname, company, job title and department, phones, emails, addresses, birthday and other dates (year optional), websites, relationships, notes, labels and a photo from the system photo picker (no storage permission). Leaving with unsaved changes asks first.
- **Names in one piece** (Settings → **Save full name as first name**): the editor has one **Full name** field, saved whole as the first name, so nothing is split out as a prefix, middle or last name, or suffix. A contact saved in parts opens with its name joined, and is saved whole. Names searched for ("Create contact") and imported from vCard, CSV, Excel or LDIF files stay whole too (a vCard's own full name is kept as it is); backups restore and sync exactly as saved.
- **Country codes**, as in Google Contacts: each phone number has its country's flag and code beside it (the country from Settings, by default the SIM's, else India). Tap it to pick another country, or type or paste a number with its own "+code" and the country switches to match. Every number is saved with its code ("+91 98765 43210"), except short codes such as 121 or \*123#, which only dial as they are.
- **Select** contacts (long-press) to share, export, delete, star, add to a label or merge them.
- **Labels:** create, rename, delete; add contacts to one, long-press one in it to take it out; share or export a whole label.
- **Merge & fix** finds contacts sharing a full name, a number or an email, and merges each group into its richest contact (or dismisses it).
- **Trash** keeps deleted contacts for 30 days. Deleting also offers Undo.
- **Backup** (Organise or Settings): when your contacts were last backed up, or what's stopping it (no screen lock, over Android's 25 MB per app, a backup that can't be reached any more).
  - **Google Drive**, like WhatsApp: tap **Link Google account**, pick the account and allow access. Every contact, with photos and labels, is then backed up to its Drive a few seconds after any change, when you open the app, and hourly in the background, with no waiting for charging. The card shows the account and the last backup, with **Back up now** and **Unlink**.
    - **New phone or reinstall:** tap **Restore from Google Drive** on the empty contacts screen, or link the account in Backup, and the contacts come back.
    - **Two phones** linked to the same account stay in sync: new contacts, edits (the later one wins), deletions and labels.
    - Backups go to a hidden app folder in your Drive that only Private Contacts can open. They aren't encrypted, and you can't see them among your Drive files.
    - **Unlink** stops backups on this phone. The backup stays in Drive, and other phones linked to the account carry on. To take the app's access to your Drive away altogether, for every phone, use [myaccount.google.com/connections](https://myaccount.google.com/connections).
    - When nothing changed, a backup costs one small request: the app keeps the backup's checksum and downloads it again only after another phone changes it.
  - **Automatic backup to a file**, for OneDrive, the phone or another Drive account: pick a file once (Google Drive, OneDrive or the phone) and every contact is saved to it a few seconds after any change. There's no waiting for charging or idle; Drive or OneDrive upload it as their own settings allow. It's off while a Google account is linked: automatic backups go to one place.
  - **Sync between two phones through a file**: on the second phone, turn on Automatic backup and choose **File from my other phone**, then pick the same file in Drive. Each phone then brings in the other's changes a few seconds after any change, when you open the app, and hourly in the background (for Caller ID): new contacts, edits (the later one wins), deletions and labels.
  - **Back up over mobile data** (on by default): turn it off and backups to the cloud wait for Wi-Fi, still without needing the charger.
  - **Back up now** saves a backup file wherever you choose, and **Restore** imports one.
  - Android's own encrypted backup is shown too, with when it last ran; **Backup settings** opens the phone's backup screen, which shows its Google account and has **Back up now**.
- **Caller ID** (Android 10+): shows the name when a private contact calls (see [Notes & limitations](#notes--limitations)).
- **Settings** (the last tab at the bottom): sort and name format, full names saved as the first name, light/dark/system theme, Material You colours (Android 12+), the country for numbers without a code, one-tap calling, WhatsApp or WhatsApp Business, Caller ID.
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

- **Kotlin** on the Android SDK with **Jetpack Compose + Material 3** (Google Contacts' own design system); besides Compose only `activity-compose`, `core-ktx`, `exifinterface` and Google Play services' `play-services-auth` (linking the Google account for Drive backups): no network, database or image libraries (SQLite, the Drive calls and the CSV, vCard, LDIF, XLSX and JSON code are the app's own)
- **minSdk 26** (Android 8.0), **targetSdk 37** (Android 17), edge-to-edge, predictive back
- Android Gradle Plugin 9.4 (built-in Kotlin), Gradle 9.8 wrapper, JDK 17+
- Tests: JUnit + Robolectric (formats, storage, phone numbers, permissions, backup and sync against a local fake Google Drive, and Compose UI tests of the one-tap buttons)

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
      │  ├─ AndroidManifest.xml            # 3 permissions, .vcf open/share filters, Caller ID service, backup agent and job
      │  ├─ java/in/bipul/contacts/
      │  │  ├─ ContactsApplication.kt      # the store, settings and backup status, shared app-wide
      │  │  ├─ MainActivity.kt             # Compose host; .vcf files opened/shared from other apps
      │  │  ├─ data/
      │  │  │  ├─ Contact.kt               # the contact model (phones, emails, addresses, dates, labels…)
      │  │  │  ├─ ContactStore.kt          # private SQLite store: save, star, labels, trash, merge, import, sync merging
      │  │  │  ├─ ContactJson.kt           # how a contact is stored (and backed up) as JSON
      │  │  │  ├─ Directory.kt             # list order, search, duplicate finding and merging
      │  │  │  ├─ Photos.kt                # contact photos: upright, square, 512 px JPEG
      │  │  │  └─ Settings.kt, Sync.kt     # preferences; what the sync file carries between phones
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
      │  │  ├─ callerid/                   # Caller ID: CallScreeningService + its notification
      │  │  ├─ backup/                     # automatic backup and sync (to Google Drive or a file, + background jobs), Drive API calls, Google account linking, Auto Backup agent noting each run, backup status
      │  │  └─ ui/
      │  │     ├─ App.kt, Navigation.kt    # screens and back stack
      │  │     ├─ theme/Theme.kt           # Material 3 colours (+ Material You), 3D gradients
      │  │     ├─ components/              # contact rows, avatars, one-tap buttons, dialogs
      │  │     ├─ home/                    # Contacts (with the label filter), Highlights and Organise tabs
      │  │     ├─ details/, edit/          # contact page, editor
      │  │     ├─ screens/                 # label, trash, merge and backup screens, and the Settings tab
      │  │     └─ transfer/Transfer.kt     # import preview, export formats, file pickers
      │  └─ res/
      │     ├─ drawable/                   # vector icons, launcher layers
      │     ├─ mipmap-anydpi/ic_launcher.xml  # adaptive launcher icon (+ themed monochrome layer)
      │     └─ values*/, xml/              # colours, strings, themes, backup rules, file sharing paths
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

### One-time setup — Google Drive backup

**Link Google account** needs the app registered with Google, once, in a free Google Cloud project. Until then, linking says "Google sign-in isn't set up for this build of the app".

1. Open the [Google Cloud console](https://console.cloud.google.com/) and create a project (say *Private Contacts*).
2. **APIs & Services → Library**: enable the **Google Drive API**.
3. **Google Auth Platform → Branding**: set the app name (*Private Contacts*), a support email and a developer contact email. Leave the logo empty: adding one needs Google's brand review.
4. **Audience**: choose **External**, then **Publish app** (to production). The app asks only for `drive.appdata`, a non-sensitive scope, so Google doesn't review it. While it's in *Testing*, only the test users you add can link an account.
5. **Data Access → Add or remove scopes**: add `https://www.googleapis.com/auth/drive.appdata` (Google Drive API, "See, create, and delete its own configuration data in your Google Drive").
6. **Clients → Create client → Android**:
   - **Package name:** `in.bipul.contacts`
   - **SHA-1 certificate fingerprint** of the release signing key: `9C:C9:D4:9E:5D:86:28:46:2E:87:F3:55:04:77:35:33:F1:0A:65:D2` (`keytool -list -v` on the release keystore shows it).
   - Builds signed with another key need a client of their own: your local debug key (`keytool -list -v -keystore %USERPROFILE%\.android\debug.keystore -storepass android`), or Play's app signing key if Google Play signs the app.

There's no client ID or secret to put in the app: Google recognises it by its package name and signing key.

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
- Google Drive backup: the [Google Cloud setup](#one-time-setup--google-drive-backup), with an Android client for every signing key that ships (Play's app signing key too, if Google Play signs the app).

---

## Notes & limitations

- **Android only** (8.0+).
- **Only on this phone, unless you back it up.** Contacts aren't synced to any account except the Google account you link for backups (or the file you pick for **Automatic backup**). Uninstalling the app or clearing its storage deletes them from the phone, so link your Google account (Organise → Backup), turn on **Automatic backup** to a file, or keep an encrypted Android backup on.
- **Google Drive backup needs Google Play services** (on nearly every Android phone with Google apps) and the [one-time Google Cloud setup](#one-time-setup--google-drive-backup). Its backup isn't encrypted: it sits in a hidden app folder of your Drive that other apps and the Drive app can't open, but Google stores it like any Drive file. It counts against your Drive storage; if Drive is full, the Backup screen says so. **Unlink** stops backups on one phone; [myaccount.google.com/connections](https://myaccount.google.com/connections) takes the app's access away for every phone, and can delete its hidden data.
- **Android decides when its own backup runs**: about once a day, while the phone is idle, charging and on Wi-Fi. No app can change that, start a backup, or see which Google account it uses, so **Backup settings** opens the phone's own backup screen, which can do all three. Apps aren't told when it happens either, so Private Contacts notes each run itself; the Backup screen shows "Not backed up yet" until the first one. Android backs up at most 25 MB per app; it takes several hundred contact photos (each at most 512 px) to fill that, and the Backup screen says if it ever happens. Automatic backup has none of these limits.
- **Android's backup can't sync two phones**: it only restores once, when the app is installed, so syncing goes through your linked Google account or the backup file instead. With a file, the phones need the same one (in the same Drive, say); Drive or OneDrive move it between them. Of two edits of one contact made on different phones before they synced, the later one wins, so keep the phones' clocks right. A picked file that isn't a Private Contacts backup is never overwritten, and a file that suddenly reads empty (Drive offline) isn't either.
- **Other apps show numbers, not names**, for private contacts: WhatsApp, the phone app's incoming-call screen and call log, Messages. That's the point: they can't read these contacts.
- **Caller ID** (Android 10+) makes the name visible anyway when a private contact calls: in **Settings → Caller ID**, make Private Contacts Android's **Caller ID & spam app**, and allow notifications. A notification then shows who's calling (on the lock screen just "A private contact is calling"). It never blocks, silences or rejects a call. Android allows one Caller ID & spam app at a time, so this replaces any other one you chose.
- **Calls** use your phone app; with one-tap calling on, Private Contacts asks for the **Phone calls** permission the first time. Refuse and it opens the dialer instead.
- **WhatsApp** opens through its public `wa.me` chat links, so WhatsApp has to know the number's country code: numbers saved without one use the country in Settings.
- **Photos** linked by URL in a vCard aren't downloaded (the app goes online only for Google Drive backups); photos embedded in the file are imported.
- **Toolchain:** compileSdk 37 with Compose BOM 2026.09 (Compose 1.12, Material 3 1.4). Newer Compose releases need the compileSdk 37.1 platform.

---

## License

MIT — do whatever you want.