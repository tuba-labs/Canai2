package org.tubalabs.canai.integration.notification.matrix.trixnity

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpRequestRetry
import io.ktor.client.plugins.HttpResponseValidator
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull

/** GetKeys.Response drops malformed device entries. Only a complete, empty lookup permits creation. */
internal class DeviceCheck(
  private val engine: HttpClientEngine?, private val rateLimit: (Long) -> Unit
) {
  val configure: HttpClientConfig<*>.() -> Unit = {
    followRedirects = false
    install(HttpRequestRetry) { noRetry() }
    install(HttpTimeout) { requestTimeoutMillis = 15_000 }
    HttpResponseValidator {
      validateResponse { response ->
        if (!response.status.isSuccess()) failure(response)
      }
    }
  }

  private suspend fun failure(response: HttpResponse): Nothing {
    val status = response.status.value
    if (status == 401) throw DeviceTokenRejected()
    if (status == 408 || status >= 500) reject("NETWORK")
    if (status !in 400..499) reject("REJECTED")
    val body = try {
      Json.parseToJsonElement(response.checkedBody("REJECTED")) as? JsonObject
    } catch (_: Rejected) {
      null
    }
    val code = body?.get("errcode")
    if (status == 429 || code == JsonPrimitive("M_LIMIT_EXCEEDED")) {
      val until = response.headers[HttpHeaders.RetryAfter]?.let { retryAt(it) } ?: 0L
      val millis = (body?.get("retry_after_ms") as? JsonPrimitive)?.longOrNull ?: 5000L
      val retry = maxOf(until, System.currentTimeMillis() + millis.coerceIn(1, Long.MAX_VALUE / 2))
      rateLimit(retry)
      throw RateLimited(retry)
    }
    if (code == JsonPrimitive("M_UNKNOWN_TOKEN") || code == JsonPrimitive("M_MISSING_TOKEN")) {
      throw DeviceTokenRejected()
    }
    throw Refused(status, status == 404 && code == JsonPrimitive("M_NOT_FOUND")
      && "event_id" !in body.orEmpty())
  }

  private fun retryAt(header: String): Long {
    header.toLongOrNull()?.let {
      return System.currentTimeMillis() + it.coerceIn(0, Long.MAX_VALUE / 2000) * 1000
    }
    return runCatching {
      ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
    }.getOrDefault(0L)
  }

  suspend fun verify(
    server: String, sender: String, device: String, token: String, signing: String?, curve: String?
  ) {
    val client = if (engine == null) HttpClient(configure) else HttpClient(engine, configure)
    client.use {
      val response = it.post("$server/_matrix/client/v3/keys/query") {
        bearerAuth(token)
        contentType(ContentType.Application.Json)
        setBody(Json.encodeToString(mapOf("device_keys" to mapOf(sender to listOf(device)))))
      }
      check(response.status == HttpStatusCode.OK)
      val result = Json.parseToJsonElement(response.checkedBody("ENCRYPTION")).jsonObject
      check(result["failures"]?.jsonObject.isNullOrEmpty())
      val devices = result.getValue("device_keys").jsonObject.getValue(sender).jsonObject
      if (signing == null) {
        check(devices.isEmpty())
      } else {
        val entry = devices.getValue(device).jsonObject
        check(entry["user_id"] == JsonPrimitive(sender) && entry["device_id"] == JsonPrimitive(device))
        val keys = entry.getValue("keys").jsonObject
        check(keys["ed25519:$device"] == JsonPrimitive(signing))
        check(keys["curve25519:$device"] == JsonPrimitive(curve))
      }
    }
  }
}
