package org.tubalabs.canai.integration.notification.matrix.trixnity

import de.connect2x.trixnity.api.client.MatrixApiClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.java.Java
import io.ktor.client.plugins.HttpResponseValidator
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.api.createClientPlugin
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.request
import io.ktor.http.HttpMethod
import io.ktor.http.encodedPath
import io.ktor.http.isSuccess
import io.ktor.http.takeFrom
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException
import java.net.http.HttpClient.Redirect
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLException

internal fun <T> withClient(
  homeserver: String,
  trust: SSLContext?,
  operation: suspend MatrixApiClient.() -> T
): T = runBlocking {
  Java.create {
    config {
      followRedirects(Redirect.NEVER)
      if (trust != null) sslContext(trust)
    }
  }.use { engine ->
    MatrixApiClient(httpClientEngine = engine) {
      followRedirects = false
      install(HttpTimeout) { requestTimeoutMillis = 15_000 }
      homeserver(homeserver)
      HttpResponseValidator {
        // Run before the default validator can include a private response in an exception.
        validateResponse { if (!it.status.isSuccess()) reject(it.failureCode()) }
      }
    }.use { it.operation() }
  }
}

// Ktor resources may supply a relative path. Keep the entire reverse proxy prefix.
internal fun HttpClientConfig<*>.homeserver(server: String) {
  install(createClientPlugin("Homeserver") {
    onRequest { request, _ ->
      val path = request.url.encodedPath.trimStart('/')
      request.url.takeFrom("$server/$path")
    }
  })
}

private suspend fun HttpResponse.failureCode(): String {
  val status = status.value
  if (status in 300..399) return "REDIRECT"
  val error = try {
    val body = Json.parseToJsonElement(bodyAsText()) as? JsonObject
    (body?.get("errcode") as? JsonPrimitive)?.content
  } catch (_: SerializationException) {
    null
  }
  val path = request.url.encodedPath
  return when {
    status == 429 || error == "M_LIMIT_EXCEEDED" -> "LIMIT"
    status == 408 || status >= 500 -> "NETWORK"
    path.endsWith("/login") && request.method == HttpMethod.Get -> "UNSUPPORTED"
    path.endsWith("/login") -> "PASSWORD"
    status == 401 || error == "M_UNKNOWN_TOKEN" || error == "M_MISSING_TOKEN" -> "AUTH"
    path.endsWith("/state") && (status == 404 || error == "M_NOT_FOUND") -> "UNKNOWN_ROOM"
    path.endsWith("/state") && (status == 403 || error == "M_FORBIDDEN") -> "DENIED"
    status == 403 -> "AUTH"
    else -> "REJECTED"
  }
}

internal class Rejected(val code: String) : RuntimeException()

internal fun reject(code: String): Nothing = throw Rejected(code)

internal fun feedback(failure: Exception): String {
  if (failure is InterruptedException) Thread.currentThread().interrupt()
  val causes = generateSequence<Throwable>(failure) { it.cause }
  return when {
    failure is Rejected -> failure.code
    causes.any { it is SSLException } -> "TLS"
    causes.any { it is IOException || it is InterruptedException } -> "NETWORK"
    else -> "REJECTED"
  }
}
