package id.arthanesia.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import java.net.URL
import java.net.URLEncoder
import java.security.KeyStore
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal const val TRANSACTION_SYNC_SELECT_COLUMNS =
    "client_ref,type,amount,amount_base,currency,base_currency,exchange_rate,category,description,occurred_at"

internal fun cloudHttpErrorMessage(httpCode: Int?, fallback: String, serverMessage: String): String =
    when (httpCode) {
        401 -> "Sesi login perlu diperbarui. Silakan masuk kembali ke akun Arthanesia."
        403 -> "Akun tidak memiliki izin untuk menjalankan permintaan ini."
        404 -> "Layanan yang diminta tidak ditemukan. Periksa konfigurasi backend Arthanesia."
        429 -> "Permintaan terlalu banyak. Tunggu sebentar lalu coba lagi."
        500, 502, 503, 504, 521, 522, 523 ->
            "Layanan cloud Arthanesia sedang tidak merespons (HTTP $httpCode). Data tetap tersimpan di perangkat; coba lagi nanti."
        else -> serverMessage.ifBlank { fallback }
    }

internal fun transactionClientRefForSync(userId: String, transactionId: Long, cloudClientRef: String?): String =
    cloudClientRef?.takeIf { it.isNotBlank() } ?: "$userId-$transactionId"

internal fun localTransactionIdForClientRef(userId: String, clientRef: String): Long {
    val prefix = "$userId-"
    val localId = if (clientRef.startsWith(prefix)) clientRef.removePrefix(prefix).toLongOrNull() else null
    return localId ?: (clientRef.hashCode().toLong().let { if (it < 0) -it else it } + 1_000_000_000L)
}

internal fun transactionAmountInBaseCurrency(
    amountBase: Double?,
    originalAmount: Double,
    currency: String,
    baseCurrency: String,
    exchangeRate: Double
): Long {
    val resolved = amountBase?.takeIf { it.isFinite() }
        ?: if (currency == baseCurrency) originalAmount else originalAmount * exchangeRate
    return resolved.takeIf { it.isFinite() }?.toLong() ?: 0L
}

internal data class MarketData(
    val ratesPerIdr: Map<String, Double>,
    val goldIdrPerGram: Double,
    val fxUpdatedAt: String,
    val goldUpdatedAt: String,
    val fxSource: String = "unknown",
    val fxSourceType: String = "unknown",
    val fxDelaySeconds: Int? = null,
    val fxStale: Boolean = false,
    val antamRetailIdrPerGram: Double = 0.0,
    val antamRetailInclTaxIdrPerGram: Double = 0.0,
    val antamBuybackIdrPerGram: Double = 0.0,
    val antamUpdatedAt: String = "",
    val antamPriceDate: String = "",
    val antamSourceUpdatedAt: String = "",
    val antamStale: Boolean = true,
    val pph22PurchaseFinalConsumer: Double = 0.0,
    val pph22PurchaseMerchantWithNpwp: Double = 0.0025,
    val pph22PurchaseMerchantWithoutNpwp: Double = 0.005,
    val pph22BuybackThreshold: Long = 10_000_000L,
    val pph22BuybackWithNpwp: Double = 0.015,
    val pph22BuybackWithoutNpwp: Double = 0.03
)

internal data class CloudProfile(
    val fullName: String,
    val businessName: String,
    val baseCurrency: String,
    val darkMode: Boolean = false,
    val aiConsent: Boolean = false
)

internal data class CloudSession(
    val userId: String,
    val email: String,
    val accessToken: String,
    val refreshToken: String,
    val expiresAt: Long
)

internal class SecureSessionStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("secure_session", Context.MODE_PRIVATE)
    private val alias = "arthanesia_session_key"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = ks.getKey(alias, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }

    fun save(session: CloudSession) {
        val plain = JSONObject().apply {
            put("userId", session.userId)
            put("email", session.email)
            put("accessToken", session.accessToken)
            put("refreshToken", session.refreshToken)
            put("expiresAt", session.expiresAt)
        }.toString().toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(plain)
        val blob = cipher.iv + encrypted
        prefs.edit().putString("session", Base64.encodeToString(blob, Base64.NO_WRAP)).apply()
    }

    fun load(): CloudSession? = runCatching {
        val raw = prefs.getString("session", null) ?: return null
        val blob = Base64.decode(raw, Base64.NO_WRAP)
        require(blob.size > 12)
        val iv = blob.copyOfRange(0, 12)
        val payload = blob.copyOfRange(12, blob.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        val obj = JSONObject(String(cipher.doFinal(payload), Charsets.UTF_8))
        CloudSession(
            userId = obj.getString("userId"),
            email = obj.optString("email"),
            accessToken = obj.getString("accessToken"),
            refreshToken = obj.getString("refreshToken"),
            expiresAt = obj.optLong("expiresAt")
        )
    }.getOrElse {
        clear()
        null
    }

    fun clear() {
        prefs.edit().remove("session").apply()
    }
}

internal object SupabaseApi {
    private const val BASE_URL = "https://ixihqkifpmxruvjyfnrk.supabase.co"
    private const val AUTH_REDIRECT_URL_ENCODED = "https%3A%2F%2Farthanesia.github.io%2Fapp%2F"
    private const val PUBLIC_KEY = "sb_publishable_-kbqcW7De6AgeVLgBkTaPg_iD1EicRt"

    private data class HttpResult(val code: Int, val body: String)

    private fun request(
        method: String,
        path: String,
        body: String? = null,
        bearer: String? = null,
        prefer: String? = null
    ): HttpResult {
        var connection: HttpURLConnection? = null
        try {
            val activeConnection = (URL(BASE_URL + path).openConnection() as HttpURLConnection).apply {
                requestMethod = method
                useCaches = false
                connectTimeout = 12000
                readTimeout = 18000
                setRequestProperty("apikey", PUBLIC_KEY)
                setRequestProperty("Accept", "application/json")
                bearer?.let { setRequestProperty("Authorization", "Bearer $it") }
                prefer?.let { setRequestProperty("Prefer", it) }
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                }
            }
            connection = activeConnection
            if (body != null) activeConnection.outputStream.use {
                it.write(body.toByteArray(Charsets.UTF_8))
            }
            val code = activeConnection.responseCode
            val stream = if (code in 200..299) activeConnection.inputStream else activeConnection.errorStream
            val response = stream?.bufferedReader()?.use { it.readText() } ?: ""
            return HttpResult(code, response)
        } catch (error: UnknownHostException) {
            throw IllegalStateException(
                "Alamat server cloud tidak dapat ditemukan. Periksa DNS atau koneksi internet perangkat.",
                error
            )
        } catch (error: SocketTimeoutException) {
            throw IllegalStateException(
                "Koneksi ke server Arthanesia melewati batas waktu. Periksa jaringan atau coba lagi nanti.",
                error
            )
        } catch (error: ConnectException) {
            throw IllegalStateException(
                "Server Arthanesia tidak dapat dihubungi. Internet perangkat mungkin aktif, tetapi layanan cloud belum merespons.",
                error
            )
        } catch (error: SSLException) {
            throw IllegalStateException(
                "Koneksi aman ke server Arthanesia gagal diverifikasi. Periksa tanggal perangkat dan jaringan.",
                error
            )
        } catch (error: IOException) {
            throw IllegalStateException(
                "Permintaan ke server Arthanesia gagal karena gangguan jaringan. Data lokal tetap tersimpan.",
                error
            )
        } finally {
            connection?.disconnect()
        }
    }

    private fun sessionFrom(obj: JSONObject): CloudSession {
        val user = obj.optJSONObject("user") ?: throw IllegalStateException("Respons autentikasi tidak memuat pengguna.")
        val access = obj.optString("access_token")
        val refresh = obj.optString("refresh_token")
        if (access.isBlank() || refresh.isBlank()) throw IllegalStateException("Email perlu diverifikasi sebelum akun dapat digunakan.")
        val expiresAt = obj.optLong("expires_at", System.currentTimeMillis() / 1000 + obj.optLong("expires_in", 3600))
        return CloudSession(user.getString("id"), user.optString("email"), access, refresh, expiresAt)
    }

    suspend fun signIn(email: String, password: String): CloudSession = withContext(Dispatchers.IO) {
        val body = JSONObject().put("email", email.trim()).put("password", password)
        val result = request("POST", "/auth/v1/token?grant_type=password", body.toString())
        if (result.code !in 200..299) throw IllegalStateException(errorMessage(result.body, "Email atau password tidak benar.", result.code))
        sessionFrom(JSONObject(result.body))
    }

    suspend fun signUp(name: String, business: String, email: String, password: String): CloudSession? =
        withContext(Dispatchers.IO) {
            val metadata = JSONObject().put("full_name", name.trim()).put("business_name", business.trim())
            val body = JSONObject().put("email", email.trim()).put("password", password).put("data", metadata)
            val result = request("POST", "/auth/v1/signup?redirect_to=" + AUTH_REDIRECT_URL_ENCODED, body.toString())
            if (result.code !in 200..299) throw IllegalStateException(errorMessage(result.body, "Pendaftaran gagal.", result.code))
            val response = JSONObject(result.body)
            val responseUser = response.optJSONObject("user")
            val identities = responseUser?.optJSONArray("identities")
            if (identities != null && identities.length() == 0) {
                throw IllegalStateException("Email ini sudah terdaftar. Pilih Masuk atau gunakan Lupa password; jangan membuat akun kedua.")
            }
            if (response.has("access_token") && !response.isNull("access_token")) sessionFrom(response) else null
        }

    suspend fun recoverPassword(email: String) = withContext(Dispatchers.IO) {
        val address = email.trim()
        require(address.contains("@")) { "Masukkan alamat email yang valid terlebih dahulu." }
        val body = JSONObject().put("email", address)
        val result = request(
            "POST",
            "/auth/v1/recover?redirect_to=" + AUTH_REDIRECT_URL_ENCODED,
            body.toString()
        )
        if (result.code !in 200..299) {
            throw IllegalStateException(errorMessage(result.body, "Permintaan reset password gagal. Coba kembali beberapa saat lagi.", result.code))
        }
    }

    suspend fun resendSignupConfirmation(email: String) = withContext(Dispatchers.IO) {
        val address = email.trim()
        require(address.contains("@")) { "Masukkan alamat email yang valid terlebih dahulu." }
        val body = JSONObject().put("type", "signup").put("email", address)
        val result = request("POST", "/auth/v1/resend?redirect_to=" + AUTH_REDIRECT_URL_ENCODED, body.toString())
        if (result.code !in 200..299) {
            throw IllegalStateException(errorMessage(result.body, "Email verifikasi belum dapat dikirim ulang.", result.code))
        }
    }

    suspend fun refresh(session: CloudSession): CloudSession = withContext(Dispatchers.IO) {
        val body = JSONObject().put("refresh_token", session.refreshToken)
        val result = request("POST", "/auth/v1/token?grant_type=refresh_token", body.toString())
        if (result.code !in 200..299) throw IllegalStateException("Sesi berakhir. Silakan masuk kembali.")
        sessionFrom(JSONObject(result.body))
    }

    suspend fun fetchProfile(session: CloudSession): CloudProfile? = withContext(Dispatchers.IO) {
        val result = request(
            "GET",
            "/rest/v1/profiles?select=full_name,business_name,base_currency,default_currency,dark_mode,ai_consent&id=eq.${session.userId}&limit=1",
            bearer = session.accessToken
        )
        if (result.code !in 200..299) throw IllegalStateException(errorMessage(result.body, "Profil cloud belum dapat dibaca.", result.code))
        val rows = JSONArray(result.body)
        if (rows.length() == 0) null else {
            val row = rows.getJSONObject(0)
            CloudProfile(
                fullName = row.optString("full_name"),
                businessName = row.optString("business_name"),
                baseCurrency = row.optString("default_currency", row.optString("base_currency", "IDR")),
                darkMode = row.optBoolean("dark_mode", false),
                aiConsent = row.optBoolean("ai_consent", false)
            )
        }
    }

    suspend fun saveProfile(
        session: CloudSession,
        name: String,
        business: String,
        currency: String,
        darkMode: Boolean,
        aiConsent: Boolean
    ) = withContext(Dispatchers.IO) {
            val body = JSONArray().put(
                JSONObject()
                    .put("id", session.userId)
                    .put("full_name", name)
                    .put("business_name", business)
                    .put("base_currency", "IDR")
                    .put("default_currency", currency)
                    .put("dark_mode", darkMode)
                    .put("ai_consent", aiConsent)
            )
            val result = request(
                "POST",
                "/rest/v1/profiles?on_conflict=id",
                body.toString(),
                session.accessToken,
                "resolution=merge-duplicates,return=minimal"
            )
            if (result.code !in 200..299) throw IllegalStateException(errorMessage(result.body, "Profil cloud belum tersimpan.", result.code))
        }

    suspend fun syncTransactions(session: CloudSession, local: List<MoneyEntry>): List<MoneyEntry> =
        withContext(Dispatchers.IO) {
            // Pull first so imported rows can retain their original client_ref before any upsert.
            val response = request(
                "GET",
                "/rest/v1/transactions?select=$TRANSACTION_SYNC_SELECT_COLUMNS&user_id=eq.${session.userId}&order=occurred_at.asc",
                bearer = session.accessToken
            )
            if (response.code !in 200..299) throw IllegalStateException(errorMessage(response.body, "Data cloud belum dapat dibaca.", response.code))

            val rows = JSONArray(response.body)
            val merged = local.toMutableList()
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                val clientRef = row.optString("client_ref")
                if (clientRef.isBlank()) continue
                val id = localTransactionIdForClientRef(session.userId, clientRef)
                val existingIndex = merged.indexOfFirst { it.id == id }
                if (existingIndex >= 0) {
                    val existing = merged[existingIndex]
                    if (existing.cloudClientRef.isNullOrBlank()) {
                        merged[existingIndex] = existing.copy(cloudClientRef = clientRef)
                    }
                    continue
                }

                val instant = runCatching { Instant.parse(row.getString("occurred_at")) }.getOrNull()
                val date = instant?.atZone(ZoneId.of("Asia/Jakarta"))?.toLocalDate()
                    ?.format(DateTimeFormatter.ofPattern("dd MMM yyyy", java.util.Locale("id", "ID")))
                    ?: LocalDate.now().format(DateTimeFormatter.ofPattern("dd MMM yyyy", java.util.Locale("id", "ID")))
                val originalAmount = row.optDouble("amount", 0.0)
                val currency = row.optString("currency", "IDR")
                val baseCurrency = row.optString("base_currency", "IDR")
                val exchangeRate = row.optDouble("exchange_rate", 1.0)
                val amountBase = if (row.isNull("amount_base")) null else row.optDouble("amount_base")
                merged += MoneyEntry(
                    id = id,
                    title = row.optString("description", "Transaksi"),
                    category = row.optString("category", "Lainnya"),
                    amount = transactionAmountInBaseCurrency(
                        amountBase, originalAmount, currency, baseCurrency, exchangeRate
                    ),
                    income = row.optString("type") == "income",
                    date = date,
                    currency = currency,
                    originalAmount = originalAmount,
                    fxRateToIdr = exchangeRate,
                    cloudClientRef = clientRef
                )
            }

            if (merged.isNotEmpty()) {
                val payload = JSONArray()
                merged.forEach { entry ->
                    val isoDate = runCatching {
                        LocalDate.parse(entry.date, DateTimeFormatter.ofPattern("dd MMM yyyy", java.util.Locale("id", "ID")))
                    }.getOrElse { LocalDate.now() }
                    payload.put(JSONObject()
                        .put("user_id", session.userId)
                        .put("client_ref", transactionClientRefForSync(session.userId, entry.id, entry.cloudClientRef))
                        .put("type", if (entry.income) "income" else "expense")
                        .put("amount", entry.originalAmount)
                        .put("currency", entry.currency)
                        .put("amount_base", entry.amount)
                        .put("base_currency", "IDR")
                        .put("exchange_rate", entry.fxRateToIdr)
                        .put("category", entry.category)
                        .put("description", entry.title)
                        .put("occurred_at", isoDate.atStartOfDay(ZoneId.of("Asia/Jakarta")).toInstant().toString())
                        .put("source", "manual"))
                }
                val upsert = request(
                    "POST",
                    "/rest/v1/transactions?on_conflict=user_id,client_ref",
                    payload.toString(),
                    session.accessToken,
                    "resolution=merge-duplicates,return=minimal"
                )
                if (upsert.code !in 200..299) throw IllegalStateException(errorMessage(upsert.body, "Sinkronisasi transaksi gagal.", upsert.code))
            }
            merged
        }

    suspend fun syncGoals(session: CloudSession, local: List<SavingGoal>): List<SavingGoal> =
        withContext(Dispatchers.IO) {
            val response = request(
                "GET",
                "/rest/v1/financial_goals?select=id,name,target_amount,current_amount,currency,deadline&user_id=eq.${session.userId}&order=created_at.asc",
                bearer = session.accessToken
            )
            if (response.code !in 200..299) {
                throw IllegalStateException(errorMessage(response.body, "Target cloud belum dapat dibaca.", response.code))
            }

            val rows = JSONArray(response.body)
            val merged = mutableListOf<SavingGoal>()
            val remoteIds = mutableSetOf<String>()
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                val cloudId = row.optString("id")
                if (cloudId.isBlank()) continue
                remoteIds += cloudId
                val deadline = if (row.isNull("deadline")) "Belum ditentukan" else row.optString("deadline")
                merged += SavingGoal(
                    name = row.optString("name", "Target keuangan"),
                    current = row.optDouble("current_amount", 0.0).toLong(),
                    target = row.optDouble("target_amount", 0.0).toLong(),
                    due = deadline,
                    cloudId = cloudId
                )
            }

            // Cloud rows are authoritative for previously synced goals. New/offline-only
            // local goals are appended and uploaded with their stable cloud_id.
            local.forEach { goal ->
                if (goal.cloudId !in remoteIds) merged += goal
            }

            if (merged.isNotEmpty()) {
                val payload = JSONArray()
                merged.forEach { goal ->
                    val deadline = goal.due.takeIf { it.matches(Regex("\\d{4}-\\d{2}-\\d{2}")) }
                    payload.put(JSONObject()
                        .put("id", goal.cloudId)
                        .put("user_id", session.userId)
                        .put("name", goal.name)
                        .put("target_amount", goal.target)
                        .put("current_amount", goal.current)
                        .put("currency", "IDR")
                        .put("deadline", deadline ?: JSONObject.NULL))
                }
                val upsert = request(
                    "POST",
                    "/rest/v1/financial_goals?on_conflict=id",
                    payload.toString(),
                    session.accessToken,
                    "resolution=merge-duplicates,return=minimal"
                )
                if (upsert.code !in 200..299) {
                    throw IllegalStateException(errorMessage(upsert.body, "Sinkronisasi target gagal.", upsert.code))
                }
            }
            merged
        }

    suspend fun deleteTransaction(session: CloudSession, id: Long, preferredClientRef: String? = null): Unit =
        withContext(Dispatchers.IO) {
            val lookup = request(
                "GET",
                "/rest/v1/transactions?select=client_ref&user_id=eq.${session.userId}",
                bearer = session.accessToken
            )
            if (lookup.code !in 200..299) {
                throw IllegalStateException(errorMessage(lookup.body, "Referensi transaksi cloud belum dapat dibaca.", lookup.code))
            }

            val refs = linkedSetOf<String>()
            preferredClientRef?.takeIf { it.isNotBlank() && localTransactionIdForClientRef(session.userId, it) == id }?.let(refs::add)
            val rows = JSONArray(lookup.body)
            for (i in 0 until rows.length()) {
                val clientRef = rows.getJSONObject(i).optString("client_ref")
                if (clientRef.isNotBlank() && localTransactionIdForClientRef(session.userId, clientRef) == id) {
                    refs += clientRef
                }
            }
            if (refs.isEmpty()) refs += transactionClientRefForSync(session.userId, id, null)

            refs.forEach { clientRef ->
                val encodedRef = URLEncoder.encode(clientRef, Charsets.UTF_8.name())
                val result = request(
                    "DELETE",
                    "/rest/v1/transactions?user_id=eq.${session.userId}&client_ref=eq.$encodedRef",
                    bearer = session.accessToken
                )
                if (result.code !in 200..299) {
                    throw IllegalStateException(errorMessage(result.body, "Transaksi lokal dihapus, tetapi penghapusan cloud gagal.", result.code))
                }
            }
        }

    suspend fun signOut(session: CloudSession): Unit = withContext(Dispatchers.IO) {
        request("POST", "/auth/v1/logout", bearer = session.accessToken)
    }

    suspend fun fetchMarketData(): MarketData = withContext(Dispatchers.IO) {
        val response = request("GET", "/functions/v1/market-data?refresh=" + System.currentTimeMillis())
        if (response.code !in 200..299) throw IllegalStateException(errorMessage(response.body, "Harga pasar tidak tersedia.", response.code))
        val obj = JSONObject(response.body)
        val ratesJson = obj.getJSONObject("rates")
        val rates = mutableMapOf<String, Double>()
        ratesJson.keys().forEach { code -> rates[code] = ratesJson.optDouble(code, 0.0) }
        val gold = obj.optJSONObject("gold") ?: JSONObject()
        val antam = obj.optJSONObject("antam") ?: JSONObject()
        val fx = obj.optJSONObject("fx") ?: JSONObject()
        MarketData(
            ratesPerIdr = rates,
            goldIdrPerGram = gold.optDouble("spotIdrPerGram", gold.optDouble("idrPerGram", 0.0)),
            fxUpdatedAt = fx.optString("updatedAt", obj.optString("rateUpdatedAt", "")),
            goldUpdatedAt = gold.optString("updatedAt"),
            fxSource = obj.optString("rateSource", fx.optString("source", "unknown")),
            fxSourceType = fx.optString("sourceType", "unknown"),
            fxDelaySeconds = if (fx.has("delaySeconds") && !fx.isNull("delaySeconds")) fx.optInt("delaySeconds") else null,
            fxStale = fx.optBoolean("stale", false),
            antamRetailIdrPerGram = antam.optDouble("retailIdrPerGram", antam.optDouble("idrPerGram", 0.0)),
            antamRetailInclTaxIdrPerGram = antam.optDouble("retailInclTaxIdrPerGram", antam.optDouble("retailIdrPerGram", antam.optDouble("idrPerGram", 0.0))),
            antamBuybackIdrPerGram = antam.optDouble("buybackIdrPerGram", 0.0),
            antamUpdatedAt = antam.optString("updatedAt", ""),
            antamPriceDate = antam.optString("priceDate", ""),
            antamSourceUpdatedAt = antam.optString("sourceUpdatedAt", ""),
            antamStale = antam.optBoolean("stale", true),
            pph22PurchaseFinalConsumer = antam.optJSONObject("tax")?.optDouble("purchasePph22FinalConsumer", 0.0) ?: 0.0,
            pph22PurchaseMerchantWithNpwp = antam.optJSONObject("tax")?.optDouble("purchasePph22MerchantWithNpwp", 0.0025) ?: 0.0025,
            pph22PurchaseMerchantWithoutNpwp = antam.optJSONObject("tax")?.optDouble("purchasePph22MerchantWithoutNpwp", 0.005) ?: 0.005,
            pph22BuybackThreshold = antam.optJSONObject("tax")?.optLong("buybackPph22ThresholdIdr", 10_000_000L) ?: 10_000_000L,
            pph22BuybackWithNpwp = antam.optJSONObject("tax")?.optDouble("buybackPph22WithNpwp", 0.015) ?: 0.015,
            pph22BuybackWithoutNpwp = antam.optJSONObject("tax")?.optDouble("buybackPph22WithoutNpwp", 0.03) ?: 0.03
        )
    }

    suspend fun askAssistant(session: CloudSession, question: String): String = withContext(Dispatchers.IO) {
        val payload = JSONObject()
            .put("question", question)
            .put("consent", true)
        val response = request(
            "POST",
            "/functions/v1/artha-assistant",
            payload.toString(),
            session.accessToken
        )
        if (response.code !in 200..299) {
            throw IllegalStateException(errorMessage(response.body, "Artha AI cloud belum tersedia.", response.code))
        }
        JSONObject(response.body).optString("answer").ifBlank { "AI belum memberikan jawaban." }
    }

    private fun errorMessage(raw: String, fallback: String, httpCode: Int? = null): String {
        val serverMessage = runCatching {
            val obj = JSONObject(raw)
            obj.optString("msg").ifBlank {
                obj.optString("message").ifBlank {
                    obj.optString("error_description").ifBlank {
                        obj.optString("error").ifBlank { obj.optString("hint").ifBlank { fallback } }
                    }
                }
            }
        }.getOrDefault(fallback)

        return cloudHttpErrorMessage(httpCode, fallback, serverMessage)
    }
}
