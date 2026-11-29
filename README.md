# SMS Expense Tracker (offline), native Kotlin

Developed by **Kavisha Samarasinghe**.

Native Android rewrite (Kotlin, Jetpack Compose) of the Expo app in
[kavvisha/expenses-tracker-offline](https://github.com/kavvisha/expenses-tracker-offline). It has the same features, the
same `rules.json`, the same database schema and the same message ids. It imports an **SMS XML backup**, extracts bank
transactions with data-driven regex rules, categorises them, and shows a **Monthly Validation View**: every bank SMS of
the month and what the app did with it.

Everything runs on the phone. The app has no server and no `READ_SMS` permission. It reads only the backup files you
pick, and it stores only messages from the bank senders you choose. The `INTERNET` permission is used only to send a
bug report the user writes and confirms (see About & bug reports); SMS data is never sent.

## UI design

Follow [the UI design guidelines](docs/DESIGN_GUIDELINES.md) for all future UI changes and new screens unless the user requests a different design.

## Demo

[`docs/demo/sms-expense-tracker-demo.mp4`](docs/demo/sms-expense-tracker-demo.mp4) is a 3-minute captioned walkthrough
of the real app, recorded on an emulator. It covers the setup guide, Refresh from the Super Backup folder, month
detail, vendors with View SMS, SMS senders, verifying a month, and About / bug reports. It uses only made-up data:
[`samples/super-backup-demo.xml`](samples/super-backup-demo.xml), a Super Backup-format file covering September to
November 2026 with fake cards and accounts, a balance gap, a refund, a duplicate, an OTP, promotions, personal texts,
and an unknown "NTB Alerts" sender. The bug-report scene stops at the review step; nothing was sent.

## Build

Needs JDK 17 and the Android SDK (`local.properties` points at `%LOCALAPPDATA%\Android\Sdk`). The Gradle wrapper
downloads Gradle 8.13.

```bash
./gradlew :core:test
```

```bash
./gradlew :app:assembleRelease
```

The APK is written to `app/build/outputs/apk/release/app-release.apk`. It is minified with R8 and signed with the local
debug key, which is fine for sideloading. For the Play Store, add your own `signingConfig` in `app/build.gradle.kts`.

To build and install on a connected phone or emulator:

```bash
./gradlew :app:installDebug
```

The application id is `com.kavvisha.smsexpensetracker`, the same as the Expo build, so this app replaces it. The two
builds are signed with different keys, so uninstall the Expo build first. Uninstalling deletes its data; import the
backup again afterwards.

## Project layout

```
core/   pure Kotlin/JVM, no Android imports, unit-tested against real SQLite (sqlite-jdbc)
  core/Types.kt Money.kt Time.kt Hash.kt   records, formatting, Colombo time, sms ids
  core/rules/Compile.kt                     loads and validates rules.json, expands {AMT} {CUR} {BAL} {ACCT}
  core/rules/Engine.kt                      parse → classify → categorise
  core/xml/SmsXmlParser.kt                  streaming, lenient SMS XML parser (no DOM)
  core/Rebuild.kt                           dedupe, confirmations, FX, refunds, balance gaps, fingerprints
  core/db/                                  SqlDb interface, schema, importer, all queries
  src/main/resources/…/rules/rules.json     the bundled rules (unchanged from the Expo app)
app/    Android: SQLite adapter, Storage Access Framework, Compose UI
  data/AndroidSqlDb.kt  data/BackupFiles.kt
  ui/AppViewModel.kt  ui/AppRoot.kt  ui/ImportActions.kt
  ui/screens/  MonthListScreen, MonthScreen, SettingsScreen
  ui/components/  TxnRowView, TxnSheet, HighlightedSms, Basics
samples/demo-sms-backup.xml   synthetic 3-month backup (imported by DemoTest)
```

### Where each Expo file went

| Expo (`src/…`) | Kotlin |
| --- | --- |
| `core/types.ts`, `money.ts`, `time.ts`, `hash.ts` | `core/…/core/Types.kt`, `Money.kt`, `Time.kt`, `Hash.kt` |
| `core/rules/compile.ts`, `engine.ts`, `rules.json` | `core/…/rules/Compile.kt`, `Engine.kt`, `resources/…/rules.json` |
| `core/xml/smsXmlParser.ts`, `utf8.ts` | `core/…/xml/SmsXmlParser.kt` (UTF-8 is decoded by the JDK) |
| `core/rebuild.ts` | `core/…/Rebuild.kt` |
| `db/sql.ts`, `schema.ts`, `repo.ts`, `importer.ts` | `core/…/db/SqlDb.kt`, `Schema.kt`, `Repo.kt`, `Importer.kt` |
| `db/expoDb.ts` | `app/…/data/AndroidSqlDb.kt` |
| `services/files.ts` | `app/…/data/BackupFiles.kt` |
| `ui/AppContext.tsx`, `useImportActions.ts`, `useAsyncData.ts` | `app/…/ui/AppViewModel.kt`, `ImportActions.kt`, `produceState` in each screen |
| `app/index.tsx`, `month/[month].tsx`, `settings.tsx` | `app/…/ui/screens/*.kt` |
| `ui/components/*`, `theme.ts`, `labels.ts` | `app/…/ui/components/*`, `ui/theme/Theme.kt`, `ui/Labels.kt` |
| `core/__tests__/*`, `db/__tests__/*` | `core/src/test/…` (`RulesTest`, `XmlTest`, `RebuildTest`, `ImportTest`, `DemoTest`) |

## Getting SMS in: Super Backup

The app never reads SMS directly. It reads backups made by **Super Backup: SMS & Contacts** (Google Play,
`com.idea.backup.smscontacts`), whose SMS XML (`<allsms>` / `<sms address date type body …>`) the parser reads.

1. In Super Backup, set the **backup path** to a folder you can find again, and back up SMS (optionally on a schedule).
2. In this app, tap **Choose backup folder** and pick **the same folder**. **Refresh** reads the newest SMS backup
   there (`sms*.xml` preferred) and adds only new messages.

The month list shows this as a step-by-step guide while there is no data. Its first step opens Super Backup, or its
Google Play page when it is not installed. This uses a `<queries>` entry in the manifest; the Play Store app handles
the link.

## SMS senders (new in the Kotlin version)

**Settings → SMS senders** decides which senders are read as bank alerts, so promotions or texts from banks you have no
account with are never counted:

- Every sender from `rules.json` has a switch. A sender that is off is skipped on import and hidden from the months.
  Its already-stored messages come back when it is switched on again.
- **Add a sender from your backup**: scan a backup file, or the newest backup in your folder, to see every sender with
  a message count and its latest text. Add the one your bank uses and choose which bank's formats apply. Then
  **Import this backup now** reads its messages. The scan is in memory only; senders you don't add are never stored.

Choices are stored in the `sender_choice` table (schema V2) and applied to the rules in `withSenderChoices`
(`Compile.kt`). Every place that decides "is this a bank SMS" (import filter, parsing, rebuild) reads the same
`bankBySender` map. Tests: `SendersTest`.

## Spending by category over a period (new in the Kotlin version)

The **Spending by category** card on the month list opens totals for a period:

- **Presets:** **This year** (1 January to today) and **Last year** (the whole previous calendar year).
- **Last N months:** choose N from 2 to 11. The period runs from the first day of the month N−1 months ago to today,
  so it always includes the current month. On 12 Nov, Last 3 months is 1 Sep – 12 Nov.
- **Custom:** any range of days from a date-range picker.

The screen shows:

- **Totals:** everyday spending, cash, loans, transfers, and the total.
- **Monthly average:** over the months that had spending.
- **Categories:** each one's share. Tap a category to list its transactions, and tap a transaction to see its SMS.
- **Month-by-month bars:** tap a month to open it.
- **A data-coverage warning:** when the period starts before your first stored SMS.

Days follow Colombo time, the same as the month view, so a period's totals always equal the sum of its months. Code:
`core/Period.kt`, plus `periodSummary` and `periodTransactions` in `core/db/Repo.kt`, and
`ui/screens/TimelineScreen.kt`. Tests: `PeriodTest` and `PeriodSummaryTest`.

## Vendors & categories (new in the Kotlin version)

Many bank SMS name only the shop, so a vendor that matches no keyword gets a **guessed** category: the rule's default
(for example *Shopping – clothing, home & other*) or the foreign-currency fallback. The month screen has a **Vendors &
categories** card that opens a list of every vendor paid that month. Guessed vendors come first, and there is a search
box. Tap a vendor and pick a category. The choice is saved as a merchant → category correction
(`merchant_category` table), so it:

- updates that vendor's transactions in **every month** right away, so category totals recalculate;
- applies to **future imports**, because every rebuild reads the corrections first;
- shows as *Your choice* and can be undone with **Use automatic category** (here, in the transaction sheet, or in
  Settings → Your category corrections).

The category sheet has **View SMS**, which shows the original messages behind the vendor with the amount, merchant,
balance and account highlighted. It shows this month by default; **All months** shows every one
(`vendorTransactions` in `Repo.kt`).

**All vendors & categories** (a card on the month list, also linked from Spending by category) is the same list across
all months: every vendor once, with totals and counts over all months. Guessed vendors come first, and the card shows
how many are left (`allVendors` and `guessedVendorCount` in `Repo.kt`). The month list shows a "N vendors to
categorise" badge until a month's guessed vendors are assigned. Vendors are matched
by their upper-cased name as the SMS writes it, so two branches of a shop that the bank names differently are separate
vendors. Queries: `monthVendors` and `MonthSummary.vendorsToCategorise` in `core/db/Repo.kt`. Test:
`ImportTest.vendorAssignmentsApplyToEveryMonthAndToFutureImports`.

## About & bug reports

**Settings → About** shows the version and the developer, and has **Report a bug**. That button opens a short form:
title, what happened, steps, an optional name or contact, and an optional checkbox for app version, Android version and
phone model. Then a **review** step shows the exact title and text that will be sent. Reports never include SMS text,
amounts, accounts or vendors, only counts.

- **With the bug relay configured**, **Send to GitHub** posts the report to a small Cloudflare Worker
  ([`bug-relay/`](bug-relay/README.md)). The Worker creates the GitHub issue with a token it keeps as an encrypted
  secret, so **no GitHub token is in the APK**. The reporter needs no GitHub account or access to the repository. If
  sending fails, the app offers to open the prefilled page in the browser instead.
- **Without the relay**, **Open GitHub** opens the prefilled new-issue page in the browser, and the reporter submits
  it there.

### Setting up the relay

Follow [`bug-relay/README.md`](bug-relay/README.md): a free Cloudflare account (no credit card), a fine-grained
GitHub token set as a Worker secret, a random app key, and `npx wrangler@4 deploy`. Then add to `local.properties`
(git-ignored) and rebuild:

```properties
bugRelayUrl=https://sms-expense-bug-relay.<you>.workers.dev
bugRelayKey=<the Worker's APP_KEY>
# optional, for the browser fallback; defaults to ISSUES_REPO in core/BugReport.kt
githubIssuesRepo=kavvisha/expenses-tracker-offline
```

**What is in the APK:** the relay address and the app key. Anyone who extracts them can only send reports, which the
Worker validates and can rate-limit. They can't edit or close issues, and they can't read your repository. Replace the
key with `wrangler secret put APP_KEY` plus a rebuild if it is abused. The app needs the internet permission, used only
for this request.

Code: `core/BugReport.kt` (`DEVELOPER_NAME`, `ISSUES_REPO`, report text and browser URL), `core/BugRelay.kt` (relay
client, tested against a local fake relay in `BugRelayTest`), `ui/components/BugReportDialog.kt`, and
`bug-relay/src/index.js` (the Worker, tested with `npm test` in `bug-relay/`).

## Changes from the Expo version

- **The write lock is re-entrant** (`withWriteLock` in `Repo.kt`), so locked functions can call each other.
  `rebuildAll` takes the lock itself; there is no separate `rebuildWithLock`.
- **Regexes run on the platform engine.** `java.util.regex` runs the tests on the PC; Android's ICU-backed engine runs
  them on the phone. Patterns compile with `CASE_INSENSITIVE | UNICODE_CASE`, the equivalent of the JS `i` flag. Named
  groups must use letters and digits only (no `_`). Highlight offsets come straight from `Matcher.start(name)`, so the
  JS no-`d`-flag fallback is gone.
- **The XML parser is hand-written and streaming.** It reads 64 KB blocks, decodes entities including SMS Backup &
  Restore's surrogate-pair emoji (`&#55357;&#56832;`), and reports malformed messages as warnings instead of failing.
  It accepts both `<allsms>` and `<smses>` roots.
- **Internet is used only for bug reports** (see About & bug reports). SMS data is never sent. `allowBackup` is off, so
  the SMS database is never copied to a cloud backup.
- **minSdk 30 (Android 11)**, for SQLite UPSERT and named regex groups.

The rules file, schema, `sms.id` formula, watermark, duplicate and confirmation handling, FX conversion, refund
linking, balance check, verified fingerprints and every label and message are the same as the Expo app.

## Adding a bank or fixing a template

Edit `core/src/main/resources/com/kavvisha/smsexpensetracker/core/rules/rules.json`, or load a modified copy on the
phone from **Settings → Load rules JSON…**. The override is validated (a bad regex is rejected with its rule id), saved,
and every transaction is rebuilt. No new app build is needed. For every fix, add the real message, with its digits
masked, to `core/src/test/…/Samples.kt` and add a case to `RulesTest`.

