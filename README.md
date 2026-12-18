# BirrPulse

BirrPulse is an Android app built with Kotlin and Jetpack Compose. It turns CBE and telebirr SMS
into a transaction ledger and includes bill reminders, spending analytics, the Adviser, and
Smart USSD shortcuts.

The app parses and stores bank SMS on the phone. The optional Adviser sends a financial
summary and recent chat context to the selected AI provider using your API key.

## What it does

- **Account discovery:** scans the whole inbox (back to Dec 2024 and earlier), lists every
  account found, and you choose which ones to track (⚙ in the top bar to change later).
  CBE account keys use the same masked identifier for full and masked numbers. Incoming transfers
  use the recipient account and outgoing transfers use the sender account. The CBE account with the
  most messages identifying it as yours appears first and is marked Primary. Ties have no Primary label.
- **Balance-chain accuracy:** every CBE/telebirr SMS states the new balance. For each account the
  app orders messages in time and checks `new balance − previous balance` against the amount
  (+ fees) in the SMS:
  - ✅ **Verified:** they match.
  - 🔵 **Derived:** unknown SMS wording; the amount comes from the balance change.
  - 🟠 **Gap:** the balance moved more than the SMS explains (missing/deleted SMS). The
    difference is added as its own entry, so totals always equal the real balance movement.
  - Messages from the same minute that arrive out of order are reordered to fit the chain.
  - Duplicates are dropped using the bank reference number.
- **Current year by default:** Overview and Transactions show this year; earlier years and
  "All time" are chips you can pick. The app always reopens on the current year.
- **Review tab:** bank SMS in a wording the parser doesn't know yet (copy them to add support),
  and bank-looking SMS from personal phone numbers (possible scams, never counted).
- **New SMS:** picked up automatically (the app re-reads the inbox shortly after an SMS arrives
  and every time it is opened).

## Project layout

```
app/src/main/java/com/mysuperapp/
  parser/   SmsParser.kt   – one regex per known SMS wording (add new formats here)
            Models.kt      – ParsedSms, Kind, account keys
  ledger/   Ledger.kt      – balance-chain verification, gaps, reordering, dedupe
            Periods.kt     – year / all-time periods, totals, monthly grouping
  data/     InboxSync.kt   – copies bank SMS from the inbox into a private SQLite DB
            SmsStore.kt    – that DB (raw text is kept; parsing happens on load)
            SmsReceiver.kt – re-sync shortly after a new SMS arrives
            Prefs.kt       – tracked accounts
  ui/       App.kt, Tabs.kt, AppViewModel.kt, Theme.kt, Format.kt
app/src/test/… – parser and ledger tests (run these after every parser change)
```

## Supported formats (from a real inbox, Dec 2024 – Dec 2026)

- **Official senders only:** `CBE` and `127` (telebirr). Other short codes that mention telebirr
  (994/251994 airtime balance, ads) are ignored, so the airtime balance never pollutes the wallet.
- **CBE:** debit, credit, "successfully transferred … from account", "transfered … to NAME on … at …",
  debit transaction, "received … from account X (NAME) to your account Y", loan disbursed.
- **telebirr:** received from person, received from bank, sent to person/number, sent to bank,
  package, airtime, merchant/goods, bill (EEU, water, pay bill), education, ATM via secret code,
  agent/account credited, reversal, failed (insufficient balance), saving deposit/withdraw,
  Endekise/other credit usage, credit repayments.
- **Saving:** each move gives two SMS (telebirr + Sinq copy). Both are booked on one
  "telebirr saving" account and the copy is dropped as a duplicate. Small rises with no SMS are
  shown as **saving interest**.
- **Dates:** a date printed in the SMS is used only if it is within 2 days of arrival (Sinq SMS
  print the year 2611).
- **CBE "total" vs amount + fees:** when they disagree, whichever matches the balance is used.
- **Internal transfers:** wallet ↔ saving, and CBE ↔ telebirr (same amount within 30 min) are not
  counted as money in/out when both accounts are tracked.
- **Gaps:** CBE sends no SMS for some ATM/card withdrawals and some incoming transfers. Those show as
  "Likely ATM / card withdrawal (no SMS)" or "Money in (no SMS from bank)".

## Checking the parser against a real inbox (developer)

Export the app's database from a phone with USB debugging (debug builds only):

```powershell
cmd /c "adb exec-out run-as com.mysuperapp cat databases/messages.db > messages.db"
```

Convert it to `id<TAB>sender<TAB>receivedAt<TAB>body` lines (newlines as `\n`), then:

```powershell
$env:INBOX_TSV="C:\path\inbox.tsv"; .\gradlew.bat testDebugUnitTest --tests "*RealInboxReport"
```

`report.txt` appears next to the TSV: kinds found, per-account verified/gap counts, the largest
gaps, and any unrecognized formats (masked). Keep real SMS files out of the repository.

## Adding a new SMS format

1. Copy the message from the app's **Review** tab and replace names/numbers.
2. Add a test with it in `SmsParserTest.kt`.
3. Add a `Kind` and a `Regex` + branch in `SmsParser.kt`.
4. Run the tests, rebuild, reinstall. Old messages are re-parsed automatically.

## Build & install (Windows)

Tools installed on this PC: JDK 17 (`%USERPROFILE%\.android-tools`), Android SDK
(`%LOCALAPPDATA%\Android\Sdk`). `JAVA_HOME`, `ANDROID_HOME` and `adb` on PATH are set for the user.

```powershell
.\gradlew.bat testDebugUnitTest      # run the tests
.\gradlew.bat assembleDebug          # build app\build\outputs\apk\debug\app-debug.apk
adb install -r app\build\outputs\apk\debug\app-debug.apk   # phone with USB debugging on
```

Reinstalling with `-r` keeps the app's data.

## Ideas for later

- Categories (food, transport, rent…) with rules per counterparty.
- Treat transfers between your own tracked accounts (CBE → telebirr) as internal, not spending.
- More formats: airtime, merchant/QR payments, agent cash-out, ATM, bank ↔ telebirr.
- Export to CSV, home-screen widget, monthly budget alerts.

## BirrPulse UI, app lock and backup (v0.2)

- **Design**: emerald BirrPulse theme (`ui/Theme.kt` → `Brand`). Screens: `Overview.kt` (hero balance, wallet
  cards, searchable ledger, detail sheet), `Analytics.kt` (KPIs, monthly chart, counterparties, categories, insights),
  `RulesAccounts.kt` (SMS engine / export, accounts manager, app lock, backup). Eye button hides amounts.
  Scope pills / wallet cards isolate accounts in view (not saved).
- **App lock** (`ui/AppLock.kt`): system BiometricPrompt, fingerprint/face or phone PIN. Re-locks after 1 min
  in the background.
- **Backup**:
  - Android Google backup of `messages.db` + `settings.xml`, only when end-to-end encrypted
    (`res/xml/data_extraction_rules.xml`, `backup_rules.xml`).
  - "Back up now / Restore" writes an AES-256-GCM, password-encrypted `.bpbackup` file
    (`data/Backup.kt`) to any picker location, e.g. Google Drive. Restore merges; nothing is deleted.
  - Messages are deduplicated by sender + time + text. Inbox ids from another phone are detached on first run
    (`noBackupFilesDir/install.marker`), so restores never duplicate or block new SMS.

## Goals and AI adviser (v0.3)

- **Goals tab** (`ui/Goals.kt`, `goals` table in `messages.db`, included in both backups): add what you're
  saving for, with an optional deadline. Tap the circle to cross it off when it's bought or paid. Each goal shows
  the monthly saving needed and your recent pace.
- **Adviser tab** (`advisor/`): chat with Google Gemini using your own API key, set in Settings → AI financial
  adviser. Get one at https://aistudio.google.com/apikey.
  - Replies in English, Amharic or Afaan Oromoo (`AdvisorLanguage`).
  - The model calls tools in `FinanceTools`: summary, categories, counterparties, transaction search, goals,
    add_goal. These are computed on the phone from the ledger.
  - Raw SMS text is never sent. Names are sent only when "Share names" is on.
  - The key is encrypted with the Android Keystore (`data/Secrets.kt`) and kept out of backups.
  - The model is auto-picked from the key's model list (newest `gemini-X-flash`). It is re-picked if Google
    retires the saved one.

## Gemini + Groq with automatic fallback (v0.3.1)

- `advisor/Gemini.kt` has three parts:
  - `LlmBackend`, with `GeminiBackend` and `GroqBackend` (OpenAI-compatible `api.groq.com/openai/v1`).
  - `AdvisorAgent`, which tries the preferred model, then up to 2 more of the same provider, then the other
    provider if its key is saved.
  - Errors that move on to the next model: 429 (free-tier limit), 5xx (overloaded), 404 (model retired),
    timeouts and tool-format errors. A 5xx or dropped connection is retried once on the same model first.
- A key starting with `gsk_` is saved as Groq; anything else is saved as Gemini.
- Free tiers allow few requests per minute per model. Recent months and top categories are therefore in the
  system prompt, so most questions need 0–1 tool calls.
- `LiveAdvisorCheck` (a unit test) calls the real APIs with sample data. It is skipped unless `BP_GEMINI_KEY`
  or `BP_GROQ_KEY` is set.
