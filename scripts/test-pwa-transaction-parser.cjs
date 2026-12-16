const assert = require("node:assert/strict");
const fs = require("node:fs");
const vm = require("node:vm");

const html = fs.readFileSync("app/index.html", "utf8");
const inlineScripts = [...html.matchAll(/<script\b(?![^>]*\bsrc=)[^>]*>([\s\S]*?)<\/script>/gi)];
assert.ok(inlineScripts.length > 0, "PWA inline script must exist");

assert.ok(html.includes('id="togglePassword"'), "web login password must be hidden with a visibility toggle");
assert.ok(html.includes('const AUTH_REDIRECT_URL="https://arthanesia.github.io/app/";'), "auth emails must return to production URL");
assert.ok(html.includes('sb.auth.resend({type:"signup"'), "web app must support resending verification email");
assert.ok(!html.includes('id="goldGrams"') && !html.includes('id="goldBuybackManual"'), "gold ownership and manual buyback fields must be removed");
assert.ok(html.includes('resetPasswordForEmail'), "web login must expose password recovery");
assert.ok(html.includes('PASSWORD_RECOVERY'), "web app must handle the password recovery callback");
assert.ok(html.includes('function showPasswordRecovery()'), "password recovery callback must reveal the reset form");
assert.ok(html.includes('sb?.auth.onAuthStateChange(handleAuthStateChange);'), "auth session handling must use one state listener");
assert.ok(!html.includes('sb?.auth.getSession().then('), "parallel getSession entry must not race the recovery callback");
assert.ok(html.includes('function shouldEnterAppFromAuthEvent('), "auth event entry rules must be testable");
assert.ok(html.includes('identities.length===0'), "duplicate email sign-up must be recognized");


for (const [index, match] of inlineScripts.entries()) {
  new vm.Script(match[1], { filename: `app/index.html inline script ${index + 1}` });
}

const appScript = inlineScripts.map(match => match[1]).join("\n");
assert.ok(html.includes('id="aiConsent"'), "AI analysis must expose an explicit consent control");
assert.ok(html.includes('id="revokeAiConsent"'), "AI consent must be revocable from profile");
assert.ok(html.includes('href="./app.webmanifest"'), "PWA must link to the actual app.webmanifest file");
assert.ok(html.includes("apple-mobile-web-app-capable") && html.includes("apple-touch-icon-180.png"), "iOS Home Screen metadata and icon must exist");
assert.ok(html.includes("function hasAiConsent()") && html.includes("function setAiConsent("), "AI consent must be persisted and checked");
assert.ok(appScript.includes("body:{question,consent:true}"), "web AI requests must send explicit consent");
assert.ok(appScript.includes("if(!hasAiConsent())"), "web AI requests must stop when consent is absent");

const manifest = JSON.parse(fs.readFileSync("app/app.webmanifest", "utf8"));
assert.equal(manifest.start_url, "/app/", "PWA start URL must point to the app");
assert.ok(manifest.icons.some(icon => icon.src === "/assets/arthanesia-icon-192.png"), "PWA must include a 192px PNG icon");
assert.ok(manifest.icons.some(icon => icon.src === "/assets/arthanesia-icon-512.png"), "PWA must include a 512px PNG icon");

const sw = fs.readFileSync("app/sw.js", "utf8");
assert.ok(sw.includes("arthanesia-shell-v9"), "service worker cache must be versioned after the interface refresh");

const assistantFunction = fs.readFileSync("supabase/functions/artha-assistant/index.ts", "utf8");
assert.ok(assistantFunction.includes("if (body.consent !== true)"), "AI backend must enforce explicit consent server-side");
const androidApi = fs.readFileSync("mobile/android/app/src/main/java/id/arthanesia/app/SupabaseApi.kt", "utf8");
assert.ok(androidApi.includes('.put("consent", true)'), "Android AI requests must send explicit consent");
const androidDatabase = fs.readFileSync("mobile/android/app/src/main/java/id/arthanesia/app/ArthanesiaDatabase.kt", "utf8");
assert.ok(androidDatabase.includes("saving_goals_cloud_id_unique") && androidDatabase.includes("cloud_id"), "Android goals must retain stable cloud identifiers across installs");
assert.ok(androidApi.includes("suspend fun syncGoals") && androidApi.includes("/rest/v1/financial_goals"), "Android saving goals must sync with the existing Supabase goals table");
assert.ok(androidApi.includes("dark_mode") && androidApi.includes("ai_consent"), "Android profile sync must persist theme and AI consent in Supabase");
const androidApp = fs.readFileSync("mobile/android/app/src/main/java/id/arthanesia/app/MainActivity.kt", "utf8");
assert.ok(androidApp.includes("SupabaseApi.syncGoals(active, goals)") && androidApp.includes("Tersinkron ke cloud"), "Android account sync must upload and restore financial goals");
assert.ok(appScript.includes("persistAccountPreferences") && appScript.includes("dark_mode") && appScript.includes("ai_consent"), "PWA theme and AI consent must be cloud-persisted per account");
assert.ok(androidApp.includes("aiConsentGranted") && androidApp.includes("ai_consent:"), "Android consent must be persisted per account");
assert.ok(androidApp.includes('LocalDate.now(ZoneId.of("Asia/Jakarta"))'), "Android default and reporting dates must use Asia/Jakarta");
assert.ok(androidApp.includes(".addOnCompleteListener {") && androidApp.includes("recognizer.close()"), "Android OCR recognizer must be released after each scan");
assert.ok(androidApp.includes("ActivityResultContracts.TakePicture()") && androidApp.includes("ReceiptSourceDialog("), "Android receipt capture must offer a native camera and gallery source picker");
assert.ok(androidApp.includes("FileProvider.getUriForFile") && androidApp.includes("pendingReceiptCameraFile?.delete()"), "Android camera image must use a scoped content URI and clean up temporary receipt photos");
assert.ok(androidApp.includes("EXTRA_MAX_RESULTS, 3"), "VoiceCash should consider multiple speech recognition alternatives");

const website = fs.readFileSync("index.html", "utf8");
assert.ok(website.includes('id="platforms"') && website.includes('href="/ios/"'), "website must explain iOS and platform availability");
const iosGuide = fs.readFileSync("ios/index.html", "utf8");
assert.ok(iosGuide.includes("Add to Home Screen") && iosGuide.includes("App Store"), "iOS guide must explain Safari installation and App Store status");

const jakartaDateStart = appScript.indexOf("function jakartaDateKey(");
const jakartaDateEnd = appScript.indexOf("\nfunction renderAchievements", jakartaDateStart);
assert.ok(jakartaDateStart >= 0 && jakartaDateEnd > jakartaDateStart, "Jakarta date helper must exist");
const dateSandbox = {};
vm.runInNewContext(appScript.slice(jakartaDateStart, jakartaDateEnd) + "\nthis.dateKey = jakartaDateKey;", dateSandbox);
assert.equal(dateSandbox.dateKey("2026-12-13T20:00:00Z"), "2026-12-14", "transaction dates must follow Jakarta time, not UTC");
assert.ok(!html.includes('<script src="https://cdn.jsdelivr.net/npm/tesseract.js@7.0.0/dist/tesseract.min.js"></script>'), "OCR engine must not block the initial app page load");
assert.ok(!html.slice(html.indexOf("<style>"), html.indexOf("</style>")).includes("\\n"), "PWA style sheet must not contain escaped newline characters");
assert.ok(html.includes(":focus-visible"), "interactive controls must have visible keyboard focus");
assert.ok(html.includes("prefers-reduced-motion:reduce"), "UI must honor reduced-motion preferences");
assert.ok(html.includes("min-height:44px"), "mobile controls must provide accessible touch targets");
assert.ok(appScript.includes("async function ensureTesseract()"), "OCR engine must load only when a receipt scan is requested");
assert.ok(appScript.includes("function jakartaDateKey("), "Jakarta date helper must exist for the initial transaction date");
assert.ok(appScript.includes('$("txDate").value=jakartaDateKey(Date.now());'), "initial transaction date must use Asia/Jakarta, not UTC");
assert.ok(appScript.includes('const date=$("txDate").value||jakartaDateKey(Date.now());'), "transaction date fallback must use Asia/Jakarta");
assert.ok(appScript.includes('timeZone:"Asia/Jakarta",year:"numeric",month:"numeric"'), "zakat monthly/yearly summaries must use Asia/Jakarta calendar periods");
const authRuleSource = appScript.split("\n").find(line => line.trim().startsWith("function shouldEnterAppFromAuthEvent("));
assert.ok(authRuleSource, "auth recovery state rule must be present");
const authSandbox = {};
vm.runInNewContext(authRuleSource + "\nthis.authRule = shouldEnterAppFromAuthEvent;", authSandbox);
assert.equal(authSandbox.authRule("INITIAL_SESSION", { user: {} }, false), true, "normal saved sessions should enter the app");
assert.equal(authSandbox.authRule("SIGNED_IN", { user: {} }, false), true, "normal sign-ins should enter the app");
assert.equal(authSandbox.authRule("INITIAL_SESSION", { user: {} }, true), false, "recovery sessions must not be redirected into the app");
assert.equal(authSandbox.authRule("SIGNED_IN", { user: {} }, true), false, "recovery mode must not be overridden by a sign-in callback");
assert.equal(authSandbox.authRule("PASSWORD_RECOVERY", { user: {} }, false), false, "recovery events must render the reset form, not the app");
assert.equal(authSandbox.authRule("INITIAL_SESSION", null, false), false, "empty sessions must not enter the app");
assert.ok(!html.includes('id="marketAmount"') && !html.includes('id="marketCurrency"') && !html.includes('id="marketTarget"'), "read-only FX board must not ask for an amount or conversion pair");
assert.ok(html.includes('id="fxRateList"') && appScript.includes("function renderFxRates()"), "currency screen must render a read-only list of indicative rates");
assert.ok(html.includes('id="fxRefresh"'), "currency screen must offer manual rate refresh");
assert.ok(html.includes('id="marketFxStamp"'), "currency screen must display rate observation time");
for (const code of ["IDR","USD","EUR","GBP","JPY","SGD","AUD","MYR"]) {
  assert.ok(appScript.includes('["' + code + '"'), "currency board must include the supported " + code + " currency");
}
const fxRateHelperSource = appScript.split("\n").find(line => line.trim().startsWith("function rateToIdr("));
assert.ok(fxRateHelperSource, "transaction FX snapshot rate helper must remain available");
const fxSandbox = { market: { rates: { USD: 0.00006, EUR: 0.000055, SGD: 0.000077 } } };
vm.runInNewContext(fxRateHelperSource + "\nthis.rate = rateToIdr;", fxSandbox);
assert.ok(Math.abs(fxSandbox.rate("USD") - 16666.6666667) < 0.01, "one USD must display its equivalent IDR value using the IDR base");
assert.ok(Math.abs(fxSandbox.rate("SGD") - 12987.012987) < 0.01, "one SGD must display its equivalent IDR value using the IDR base");
assert.equal(fxSandbox.rate("CAD"), 0, "unsupported currencies must not receive an invented exchange rate");
assert.equal(fxSandbox.rate("IDR"), 1, "IDR must remain the base currency for the read-only board and transaction snapshots");

const parserStart = appScript.indexOf("function categoryFor");
const parserEnd = appScript.indexOf("async function readReceipt", parserStart);
assert.ok(parserStart >= 0 && parserEnd > parserStart, "PWA transaction parser functions must be present");

const parserSource = appScript.slice(parserStart, parserEnd) +
  "\nthis.__arthanesiaParser = { parseVoice, parseReceiptText, calculateIncomeZakat, normalizeReceiptAmount };";
const sandbox = {};
vm.runInNewContext(parserSource, sandbox, { filename: "app transaction parser" });
const { parseVoice, parseReceiptText, calculateIncomeZakat, normalizeReceiptAmount } = sandbox.__arthanesiaParser;

assert.ok(html.includes('id="openReceiptCamera"') && html.includes('id="openReceiptGallery"'), "PWA must offer separate camera and gallery choices");
assert.ok(html.includes('navigator.mediaDevices?.getUserMedia') && html.includes('facingMode:{ideal:"environment"}'), "PWA camera button must open a live rear-camera preview when supported");
assert.ok(html.includes('ActivityResultContracts') === false, "PWA must not depend on Android activity APIs");
assert.ok(html.includes('id="txReceiptCamera"') && html.includes('capture="environment"'), "PWA camera fallback must request the rear camera");
assert.ok(html.includes('id="receiptCameraPreview"') && html.includes('id="takeReceiptPhoto"'), "PWA must let users capture a photo from its in-app camera preview");

let parsed = parseVoice("pengeluaran 5000 beli bahan baku");
assert.equal(parsed.type, "expense");
assert.equal(parsed.amount, 5000);
assert.equal(parsed.title, "Beli bahan baku");
assert.equal(parsed.category, "Bahan Baku");

parsed = parseVoice("pengeluaran Rp50.000 untuk beli bahan baku");
assert.equal(parsed.type, "expense");
assert.equal(parsed.amount, 50000, "attached Rp prefix must not truncate a five-digit spoken amount");
assert.equal(parsed.title, "Beli bahan baku", "currency prefix and filler word must not leak into the description");
assert.equal(parsed.category, "Bahan Baku");

parsed = parseVoice("pengeluaran 50 000 untuk beli bahan baku");
assert.equal(parsed.amount, 50000, "speech recognition may split thousands into space-separated groups");
assert.equal(parsed.title, "Beli bahan baku");

parsed = parseVoice("pengelaran lima puluh ribu untuk beli bahan baku");
assert.equal(parsed.type, "expense", "common speech recognition typo must still be recognized as expense");
assert.equal(parsed.amount, 50000);
assert.equal(parsed.title, "Beli bahan baku");

parsed = parseVoice("pengeluaran lima ribu beli bahan baku");
assert.equal(parsed.amount, 5000);
assert.equal(parsed.category, "Bahan Baku");

parsed = parseVoice("pengeluaran 5 ribu beli bahan baku");
assert.equal(parsed.amount, 5000);
assert.equal(parsed.category, "Bahan Baku");

parsed = parseVoice("pengeluaran 50 beli air minum");
assert.equal(parsed.amount, 50);
assert.equal(parsed.category, "Utilitas");

parsed = parseVoice("pemasukan 250000 jasa desain");
assert.equal(parsed.type, "income");
assert.equal(parsed.amount, 250000);
assert.equal(parsed.category, "Pendapatan Jasa");

const receipt = parseReceiptText(`
TOKO MAKMUR
Tepung Terigu 1 KG 15.000
Gula Pasir 1 KG 18.000
Subtotal Rp 31.000
TOTAL Rp 33.000
`);
assert.equal(receipt.amount, 33000, "grand total should take precedence over subtotal");
assert.equal(receipt.category, "Bahan Baku");
assert.equal(receipt.title, "Belanja bahan baku", "receipt description should be a short business summary, not a product list");


const angkasaReceipt = parseReceiptText(`
ANGKASA MART
NGABLAK 02/05 PULUTAN SIDOREJO
MOMOGI STICK2 CHEESE 1 8,757 8,757
BOX MOMOGI 1 8,965 8,965
GANDUM LM 1KG 3 10,000 30,000
10 MINTI STIK 25GR 1 13,650 13,650
20 PILUS SP 2 9,095 18,190
KARET GELANG 1/2 ONS 1 4,000 4,000
KANTONG PLASTIK LEREK BESAR 1 300 300
ITEM : 10 Total : 83,862
@ITEM: 7 Bayar : 83,900
Kembali : 38
`);
assert.equal(angkasaReceipt.amount, 83862, "receipt expense must use Total, not Bayar or Kembali");
assert.equal(angkasaReceipt.amountPriority, 3, "standalone TOTAL label should be treated as a high-confidence total");
assert.equal(angkasaReceipt.category, "Bahan Baku", "gandum and receipt packaging should map to Bahan Baku");
assert.equal(angkasaReceipt.title, "Belanja bahan baku");

const noTotalReceipt = parseReceiptText(`
TOKO MAKMUR
Tepung Terigu 1 KG 15.000
Gula Pasir 1 KG 18.000
`);
assert.equal(noTotalReceipt.amount, null, "product prices must not be mistaken for receipt total");

const labelledReceipt = parseReceiptText(`
TOKO MAKMUR
Tepung Terigu 1 KG 15.000
Subtotal Rp 15.000
PPN Rp 1.650
TOTAL BAYAR Rp 16.650
Tunai Rp 20.000
Kembali Rp 3.350
`);
assert.equal(labelledReceipt.amount, 16650, "TOTAL BAYAR should win over subtotal, tax, cash and change");

const receiptWithCardNumber = parseReceiptText(`
TOKO MAKMUR
TOTAL BAYAR Rp 33.000 KARTU 12345678
`);
assert.equal(receiptWithCardNumber.amount, 33000, "card reference after total must not replace payment amount");

const ocrZeroReceipt = parseReceiptText(`
TOKO MAKMUR
TOTAL BAYAR Rp 33.OOO
`);
assert.equal(ocrZeroReceipt.amount, 33000, "OCR letter O in amount should normalize to zero");

const splitLineReceipt = parseReceiptText(`
TOKO MAKMUR
Tepung Terigu 1 KG
Rp 15.000
Gula Pasir 1 KG
Rp 18.000
TOTAL BAYAR
Rp 33.000
`);
assert.equal(splitLineReceipt.amount, 33000, "TOTAL BAYAR followed by amount on next line should parse");
assert.equal(splitLineReceipt.title, "Belanja bahan baku");

const splitLineNoTotal = parseReceiptText(`
TOKO MAKMUR
Tepung Terigu 1 KG
Rp 15.000
Gula Pasir 1 KG
Rp 18.000
`);
assert.equal(splitLineNoTotal.amount, null, "item prices on following lines must not be guessed as receipt total");
assert.equal(splitLineNoTotal.title, "Belanja bahan baku", "receipt description must not list every product");


assert.equal(normalizeReceiptAmount("33.000,00"), 33000, "Indonesian decimal suffix should not multiply totals by 100");
assert.equal(normalizeReceiptAmount("1.234.567"), 1234567, "Indonesian thousands separators should be normalized");
assert.equal(normalizeReceiptAmount("33.OOO"), 33000, "OCR O characters should normalize to zero");


const decimalTotalReceipt = parseReceiptText(`
TOKO MAKMUR
Tepung Terigu 1 KG
Rp 15.000
TOTAL BAYAR
Rp 33.000,00
`);
assert.equal(decimalTotalReceipt.amount, 33000, "TOTAL BAYAR with decimal cents should parse as rupiah");

const amountDueReceipt = parseReceiptText(`
MINI MARKET
AMOUNT DUE
IDR 125,000
Cash 150,000
Change 25,000
`);
assert.equal(amountDueReceipt.amount, 125000, "AMOUNT DUE on a separate line should win");

const totalWithReferenceReceipt = parseReceiptText(`
TOKO MAKMUR
TOTAL BAYAR Rp 33.000 KARTU 12345678
`);
assert.equal(totalWithReferenceReceipt.amount, 33000, "payment reference after total must not replace the amount");

let incomeZakat = calculateIncomeZakat(7640144, 7640144);
assert.equal(incomeZakat.basis, "monthly");
assert.equal(incomeZakat.zakatAmount, 191004);

incomeZakat = calculateIncomeZakat(5000000, 91681728);
assert.equal(incomeZakat.basis, "annual", "variable income can qualify on the annual threshold");
assert.equal(incomeZakat.zakatAmount, 2292043);

console.log("PWA tests passed: auth recovery, camera/gallery capture, VoiceCash normalization, sample receipt Total/Bayar/Kembali, FX board, and zakat.");
