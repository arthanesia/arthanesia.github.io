# Arthanesia

Arthanesia is a financial-management product for Indonesian small businesses. The production website and Android app are published from this repository.

## Production links

- Website: https://arthanesia.github.io/
- Web app: https://arthanesia.github.io/app/
- Android download: https://arthanesia.github.io/download/
- iPhone/iPad installation guide: https://arthanesia.github.io/ios/
- Admin sign-in: https://arthanesia.github.io/admin/
- Privacy policy: https://arthanesia.github.io/privacy/
- Terms: https://arthanesia.github.io/terms/
- Source repository: https://github.com/arthanesia/arthanesia.github.io
- Separate prototype repository: https://github.com/arthanesia/prototipe

## Android app

The native Android application uses Kotlin + Jetpack Compose, SQLite for offline persistence, and Supabase Auth/REST for account sessions and transaction sync.

The maintained Android source/build target is `mobile/android/`. The root `app/` directory is the web PWA plus a legacy Gradle scaffold; do not use the root Gradle project to produce Android releases.

Next source build: **0.7.4** (versionCode 14; not yet published). Latest public early-access APK: **0.7.3** (debug-signed).

Included:
- Email/password signup and login; existing accounts can use previous passwords, and account recovery is available via a reset-email flow.
- Session encryption using Android Keystore (AES-GCM).
- Local transaction persistence with per-user partitioning on shared devices.
- Offline-first transaction sync to Supabase.
- Network-aware status: the app distinguishes validated device internet from Supabase/cloud availability, retries sync when connectivity returns, and retries pending account sync every five minutes while the app remains open.
- Transaction currency selection: IDR, USD, EUR, GBP, JPY, SGD, AUD, MYR.
- Original amount, FX rate snapshot, and IDR base value stored separately.
- VoiceCash using Android speech recognition with structured amount, description, transaction type, and category suggestions.
- Receipt OCR using on-device ML Kit with safer total-label priority, item-line extraction, merchant/category suggestions, and manual review when no reliable total is detected; photos are processed locally and are not saved as attachments.
- Suggested voice/OCR transaction fields are reviewed by the user before saving.
- Professional A4 bookkeeping PDF, Android print dialog, and CSV export.
- Cashflow summary and transaction-derived seven-day candlestick chart.
- Gold zakat calculator using the 85g nisab, one-year haul check, 2.5% rate, and ANTAM retail/buyback reference feed; the nisab uses ANTAM buyback as cited by BAZNAS. Income zakat uses BAZNAS 2026 threshold.
- Optional Artha AI online analysis through the authenticated Supabase Edge Function. The user must explicitly grant consent before transaction aggregates (amounts, category/type totals, and dates) are sent to Gemini; receipt photos and transaction descriptions are excluded. Consent is stored per user on the device and can be revoked. Requires `GEMINI_API_KEY` in Supabase Edge Function Secrets.

Build requirements: JDK 17, Android SDK Platform 36, Android Build Tools 36.0.0, and Gradle 9.3.1.

Build:
```bash
gradle --no-daemon -p mobile/android :app:assembleDebug
```

APK output:
`mobile/android/app/build/outputs/apk/debug/app-debug.apk`

GitHub Actions creates debug APK artifacts for CI validation. Stable releases are published only from version tags (`v*`) by the separate signed-release workflow; that workflow requires the Android signing secrets described below.

## Web app

The installable PWA lives at `app/`. It uses Supabase email/password authentication and RLS-protected user-owned transactions. It supports:
- User sign-up / sign-in.
- Profile and business settings.
- Transaction entry and history.
- Currency conversion using the market-data function; historical rate and IDR amount are stored on the transaction.
- In-browser receipt OCR using Tesseract.js; the selected image is processed in the browser and not uploaded or stored as an attachment.
- VoiceCash via the browser Web Speech API where supported; browser speech recognition may depend on an online recognition service.
- CSV export and browser print-to-PDF.
- Optional Artha AI invocation after an explicit, revocable consent choice. The server enforces `consent: true` before reading transactions and sends transaction aggregates only; receipt photos and descriptions are excluded.

The web app is a cross-platform PWA available in desktop/mobile browsers and installable from Safari on iPhone/iPad. It remains an MVP and does not yet have feature parity with every native Android screen. Receipt OCR and VoiceCash now provide prefilled transaction suggestions in the browser; Android uses on-device ML Kit OCR and native speech recognition. On both clients, users review suggested values before saving.

## iPhone and iPad (iOS)

Arthanesia is available on iPhone and iPad as an installable web app (PWA). Open https://arthanesia.github.io/ios/ in Safari and follow the steps: Share → Add to Home Screen → enable Open as Web App → Add. The PWA uses the same /app/ web application and Supabase account.

**This is not a native Apple App Store application.** No iOS SwiftUI/Xcode build, Apple signing, or App Store submission is included in this repository yet. Some browser APIs such as speech recognition may behave differently in iOS Safari; online login, cloud sync, FX, market data, and AI need internet access.
## Supabase production backend

Project: `arthanesia-production`  
Project ref: `ixihqkifpmxruvjyfnrk`  
Region: Singapore (`ap-southeast-1`)

Database tables include:
- `profiles`
- `transactions`
- `financial_goals`
- `ai_conversations` / `ai_messages`
- `exchange_rates` / `gold_prices`
- `admin_audit_logs`
- `support_access_requests`

The checked-in schema blueprint enables RLS on customer tables and defines owner-scoped policies. The live Supabase project was restored on **2026-12-09** and is currently `ACTIVE_HEALTHY`. A minimal `arthanesia_keepalive()` RPC returns only an `ok` flag and server timestamp; it does not access customer data. A GitHub Actions workflow calls it every 8 hours to provide three small database requests per day.

Edge Function source files (deployment status must be revalidated after the project is restored):
- `market-data`: gold spot + currency reference rates.
- `admin-dashboard`: checks server-managed `app_metadata.role=admin`, writes audit events, and returns limited profile records + aggregate counts (not transaction rows).
- `admin-support-transactions`: requires an owner-approved, live, time-limited support request bound to the requesting admin; writes audit before returning limited transaction details.
- `artha-assistant`: requires an authenticated user and server-enforced `consent: true`; queries the caller's RLS-protected rows and sends aggregates to Gemini only.

## Remaining owner setup for full production operation

1. **First admin account:** create/register the intended admin user through the web app or Android app, then provision `app_metadata.role = 'admin'` for that exact user from the Supabase SQL editor or trusted server-side administration. Never set roles in user-editable metadata. See `supabase/ADMIN-BOOTSTRAP.md`.
2. **Gemini:** add `GEMINI_API_KEY` (and optionally `GEMINI_MODEL`) to Supabase Edge Function secrets. After the project is restored and the Edge Function deployment is verified, the cloud AI function does not use a local fallback; it returns a configuration message until `GEMINI_API_KEY` exists.
3. **Auth URLs/email:** in Supabase Auth settings, allow `https://arthanesia.github.io/app/` as a redirect URL and verify that email confirmation mail delivery is configured.
4. **Supabase availability:** `arthanesia-production` has been restored and is `ACTIVE_HEALTHY`. Review live Auth redirect URLs, Storage, Edge Functions, logs, and Security Advisor findings before public launch. The Free Plan can still auto-pause after a week of low activity; the GitHub heartbeat is best-effort and scheduled workflows in public repositories can be disabled after 60 days without repository activity. A paid Supabase plan avoids inactivity auto-pausing.
5. **Android signing:** add GitHub Actions secrets `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, and `ANDROID_KEY_PASSWORD`. Never commit the keystore or passwords.
6. **Device QA:** test APK installation, account verification, network/offline sync (including queued deletions), transaction deletion, print-to-PDF, OCR, VoiceCash, and the AI consent/revocation flow on actual Android devices before a public stable release. Verify the iOS PWA on current iPhone/iPad Safari too.
7. **Auth hardening:** enable Supabase Leaked Password Protection; it was still reported disabled by the Security Advisor on 2026-12-14.

## Important data/provider limitations

- Currency reference data first attempts an indicative intraday feed from exchangerate.dev and falls back to open.er-api.com daily reference rates when unavailable. It is **not a guaranteed tick-by-tick or settlement FX quote**. The UI must show the actual source and observation time; transaction values retain the original currency and locked conversion snapshot.
- Gold market data includes global XAU spot plus an ANTAM 1g retail/buyback reference feed. ANTAM prices are snapshots refreshed on the provider's daily schedule, not tick-by-tick. The app must display the source date and mark stale values; the reference feed can be unavailable independently of the global spot price.
- Zakat and tax screens are estimates. The Android gold calculator currently uses an 85g nisab and one-year haul rule; income zakat and tax estimates still require review against the user's actual circumstances and relevant institution guidance. The PPh estimate uses net income after entered qualifying deductions and default PTKP TK/0; household status and allowable deductions must be verified.
- The currently published v0.7.3 file is a debug-signed early-access APK, not a production-signed Play Store binary. The release workflow now requires an owner-managed Android keystore and GitHub Actions secrets, and no production release should be published until device QA has passed.
- Android disables OS backup for the app, but transaction rows are still stored in app-private SQLite without SQLCipher-level database encryption. Treat device encryption and a strong screen lock as required; an encrypted-database migration remains a release-hardening task.

Android release signing setup is documented in [docs/ANDROID_RELEASE_SIGNING.md](./docs/ANDROID_RELEASE_SIGNING.md).

Never put Supabase secret/service-role keys or the Gemini API key in the website, Android source, or repository.
