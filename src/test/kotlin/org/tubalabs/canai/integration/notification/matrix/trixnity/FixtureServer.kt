package org.tubalabs.canai.integration.notification.matrix.trixnity

import de.connect2x.trixnity.client.MatrixClient
import de.connect2x.trixnity.client.store.AccountStore
import de.connect2x.trixnity.client.store.OlmCryptoStore
import de.connect2x.trixnity.client.store.StoreTransactionManager
import de.connect2x.trixnity.core.model.RoomId
import de.connect2x.trixnity.crypto.driver.CryptoDriver
import de.connect2x.trixnity.crypto.olm.StoredOutboundMegolmSession
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.util.concurrent.atomic.AtomicInteger
import java.util.function.Function
import kotlin.time.Clock
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/** The server persists only the public device keys uploaded by the real MatrixClient. */
class FixtureServer(private val device: String) : AutoCloseable {
  var published = ""
  var token = "fixture-token"
  var identifiedDevice = device
  var limited = false
  val requests = AtomicInteger()
  val uploads = AtomicInteger()
  private val engine = MockEngine { request ->
    requests.incrementAndGet()
    val path = request.url.encodedPath
    val headers = headersOf(HttpHeaders.ContentType, "application/json")
    if (limited) return@MockEngine respond(
      """{"retry_after_ms":60000}""", HttpStatusCode.TooManyRequests, headers
    )
    if (path.endsWith("/keys/query") && request.headers[HttpHeaders.Authorization] != "Bearer $token") {
      return@MockEngine respond("{}", HttpStatusCode.Unauthorized, headers)
    }
    val answer = when {
      path.endsWith("/keys/query") -> {
        check(request.headers[HttpHeaders.Authorization] == "Bearer $token")
        val item = if (published.isEmpty()) "" else """"$device":$published"""
        """{"device_keys":{"@bot:test":{$item}}}"""
      }
      path.endsWith("/account/whoami") -> {
        check(request.headers[HttpHeaders.Authorization] == "Bearer $token")
        """{"user_id":"@bot:test","device_id":"$identifiedDevice"}"""
      }
      path.endsWith("/keys/upload") -> {
        val data = Json.parseToJsonElement(request.body.toByteArray().decodeToString()).jsonObject
        data["device_keys"]?.let {
          uploads.incrementAndGet()
          published = it.toString()
        }
        """{"one_time_key_counts":{}}"""
      }
      path.endsWith("/filter") -> """{"filter_id":"1"}"""
      path.contains("/profile/") -> "{}"
      path.endsWith("/versions") -> """{"versions":["v1.12"]}"""
      else -> "{}"
    }
    respond(answer, HttpStatusCode.OK, headers)
  }

  fun clients() = TrixnityClients(engine)

  fun operation(write: Boolean): Function<MatrixClient, String> = Function { client ->
    runBlocking {
      val account = client.di.get<AccountStore>()
      val crypto = client.di.get<OlmCryptoStore>()
      val tm = client.di.get<StoreTransactionManager>()
      val factory = client.di.get<CryptoDriver>().megolm.groupSession
      val room = RoomId("!news:test")
      if (write) {
        factory().use { group ->
          tm.writeTransaction {
            account.updateAccount { it!!.copy(syncBatchToken = "fixture-cursor") }
            crypto.updateOutboundMegolmSession(room) {
              StoredOutboundMegolmSession(room, Clock.System.now(), 0, emptyMap(), group.pickle())
            }
          }
        }
      }
      check(account.getAccount()?.syncBatchToken == "fixture-cursor")
      val session = checkNotNull(crypto.getOutboundMegolmSession(room))
      factory.fromPickle(session.pickled).use {
        it.encrypt("fixture").close()
        client.signingKey.value.value + "/" + it.sessionId
      }
    }
  }

  override fun close() = engine.close()
}
