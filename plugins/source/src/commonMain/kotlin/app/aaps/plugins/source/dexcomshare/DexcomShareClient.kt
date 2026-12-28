package app.aaps.plugins.source.dexcomshare

import app.aaps.core.data.model.TrendArrow
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** The Dexcom server an account belongs to. An account of one server does not exist on the other. */
enum class ShareRegion(val url: String) {

    OUTSIDE_US("https://shareous1.dexcom.com"),
    US("https://share2.dexcom.com");

    companion object {

        fun fromName(name: String): ShareRegion = entries.firstOrNull { it.name == name } ?: OUTSIDE_US
    }
}

/** What the user signs in with. SENSITIVE: never log it. */
class ShareAccount(val user: String, val password: String, val region: ShareRegion)

/** One reading of the sensor. [timestamp] is the time the sensor measured it, not the time it was fetched. */
data class ShareReading(val timestamp: Long, val mgdl: Double, val trendArrow: TrendArrow)

/** The answer of the server to one request. */
class ShareResponse(val code: Int, val body: String)

/** Sends one POST request with a JSON [body]. Throws when the server cannot be reached. */
fun interface ShareTransport {

    suspend fun post(url: String, body: String): ShareResponse
}

sealed interface ShareResult {

    /** The readings the server has, oldest first. Can be empty. */
    data class Readings(val readings: List<ShareReading>) : ShareResult

    /** Wrong user name or password, or too many tries. Do not try again by yourself: Dexcom can lock the account. */
    data object LoginRefused : ShareResult

    /** No network, or an error on the server. Trying again is fine. [reason] holds no personal data. */
    data class Failed(val reason: String) : ShareResult
}

/**
 * Reads the glucose values of a Dexcom account from the Dexcom Share server.
 *
 * The requests are the ones of `DexcomShareSourceTask` in GlucoDataHandler (Copyright (c) 2023 Michael Pach, MIT
 * License, https://github.com/pachi81/GlucoDataHandler). The code is written new for AAPS.
 *
 * Not safe to call from two coroutines at once. The caller does one [read] at a time.
 */
class DexcomShareClient(private val transport: ShareTransport) {

    /** SENSITIVE: it gives access to the readings until it runs out. */
    private var sessionId: String? = null

    /** Forgets the session, so the next [read] signs in again. */
    fun reset() {
        sessionId = null
    }

    /** The readings of the last [minutes] minutes. */
    suspend fun read(account: ShareAccount, minutes: Int): ShareResult =
        try {
            val hadSession = sessionId != null
            val result = readOnce(account, minutes)
            // A session runs out after some time. Then sign in once more and ask again.
            if (hadSession && sessionId == null && result is ShareResult.Failed) readOnce(account, minutes) else result
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ShareResult.Failed(e::class.simpleName ?: "error")
        }

    private suspend fun readOnce(account: ShareAccount, minutes: Int): ShareResult {
        val session = sessionId ?: when (val login = login(account)) {
            is Login.Ok      -> login.id.also { sessionId = it }
            is Login.Stopped -> return login.result
        }
        val range = minutes.coerceIn(READING_MINUTES, MAX_MINUTES)
        val count = range / READING_MINUTES
        val response = transport.post("${account.region.url}$PATH_READ?sessionId=$session&minutes=$range&maxCount=$count", "")
        if (response.code != HTTP_OK) {
            sessionId = null
            return failure(response)
        }
        return ShareResult.Readings(parseReadings(response.body))
    }

    private sealed interface Login {
        class Ok(val id: String) : Login
        class Stopped(val result: ShareResult) : Login
    }

    private suspend fun login(account: ShareAccount): Login {
        val accountId = when (val step = loginStep(account, PATH_AUTHENTICATE, "accountName", account.user)) {
            is Login.Ok      -> step.id
            is Login.Stopped -> return step
        }
        return loginStep(account, PATH_LOGIN, "accountId", accountId)
    }

    private suspend fun loginStep(account: ShareAccount, path: String, idName: String, id: String): Login {
        val body = buildJsonObject {
            put(idName, id)
            put("password", account.password)
            put("applicationId", APPLICATION_ID)
        }.toString()
        val response = transport.post(account.region.url + path, body)
        if (response.code != HTTP_OK) return Login.Stopped(failure(response))
        val answer = response.body.trim().trim('"')
        return when {
            answer == NO_ID              -> Login.Stopped(ShareResult.LoginRefused)
            !ID_PATTERN.matches(answer)  -> Login.Stopped(ShareResult.Failed("unexpected login answer"))
            else                         -> Login.Ok(answer)
        }
    }

    private fun failure(response: ShareResponse): ShareResult {
        val code = runCatching { Json.parseToJsonElement(response.body).jsonObject.text("Code") }.getOrNull()
        return if (code in LOGIN_REFUSED_CODES) ShareResult.LoginRefused
        else ShareResult.Failed("HTTP ${response.code} ${code.orEmpty()}".trim())
    }

    companion object {

        const val READING_MINUTES = 5
        const val MAX_MINUTES = 1440

        private const val PATH_AUTHENTICATE = "/ShareWebServices/Services/General/AuthenticatePublisherAccount"
        private const val PATH_LOGIN = "/ShareWebServices/Services/General/LoginPublisherAccountById"
        private const val PATH_READ = "/ShareWebServices/Services/Publisher/ReadPublisherLatestGlucoseValues"

        /** The id of the Dexcom Share app. All open source followers use it. It is not a secret. */
        private const val APPLICATION_ID = "d89443d2-327c-4a6f-89e5-496bbb0317db"
        private const val NO_ID = "00000000-0000-0000-0000-000000000000"
        private const val HTTP_OK = 200
        private val ID_PATTERN = Regex("[0-9a-fA-F-]{36}")
        private val LOGIN_REFUSED_CODES = setOf("AccountPasswordInvalid", "SSO_AuthenticateAccountNotFound", "SSO_AuthenticatePasswordInvalid", "SSO_AuthenticateMaxAttemptsExceeded")

        /** Values outside this range are codes of the sensor, not a glucose value. */
        private val VALID_MGDL = 39.0..401.0

        /** The old form of the trend is a number from 1 (two arrows up) to 7 (two arrows down). */
        private val TREND_BY_NUMBER = listOf(
            TrendArrow.NONE, TrendArrow.DOUBLE_UP, TrendArrow.SINGLE_UP, TrendArrow.FORTY_FIVE_UP, TrendArrow.FLAT,
            TrendArrow.FORTY_FIVE_DOWN, TrendArrow.SINGLE_DOWN, TrendArrow.DOUBLE_DOWN
        )
        private val DATE_PATTERN = Regex("""\((\d+)""")

        private fun JsonObject.text(name: String): String? = (this[name] as? JsonPrimitive)?.contentOrNull

        /** Reads the answer of the server. An entry that cannot be read is left out, so it never becomes a wrong value. */
        internal fun parseReadings(body: String): List<ShareReading> =
            Json.parseToJsonElement(body).jsonArray.mapNotNull { entry ->
                runCatching {
                    val data = entry.jsonObject
                    val timestamp = DATE_PATTERN.find(data.getValue("WT").jsonPrimitive.content)?.groupValues?.get(1)?.toLong()
                    val mgdl = data.getValue("Value").jsonPrimitive.content.toDouble()
                    val trend = data.text("Trend")
                    val arrow = trend?.toIntOrNull()?.let { TREND_BY_NUMBER.getOrElse(it) { TrendArrow.NONE } } ?: TrendArrow.fromString(trend)
                    if (timestamp == null || mgdl !in VALID_MGDL) null else ShareReading(timestamp, mgdl, arrow)
                }.getOrNull()
            }.sortedBy { it.timestamp }
    }
}
