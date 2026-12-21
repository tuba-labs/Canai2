package org.tubalabs.canai.integration.notification.matrix.trixnity

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.toByteArray
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

class RoomServer : AutoCloseable {
  val phone = RecipientDevice("@reader:test", "PHONE")
  val tablet = RecipientDevice("@reader:test", "TABLET")
  val replacement = RecipientDevice("@reader:test", "PHONE")
  val guest = RecipientDevice("@guest:test", "LAPTOP")
  var guestJoined = false
  var keys = """"PHONE":${phone.keys}"""
  var sender = ""
  var encryption = """,{"type":"m.room.encryption","state_key":"",
    "content":{"algorithm":"m.megolm.v1.aes-sha2"}}"""
  var member = true
  var independentState = false
  var unavailable = false
  var provideKeys = true
  var provideTablet = false
  var limitClaim = false
  var failures = false
  var afterClaim = Runnable {}
  var afterShare = Runnable {}
  val calls = CopyOnWriteArrayList<String>()
  val shares = mutableListOf<String>()
  val posts = mutableListOf<String>()
  val uploads = mutableListOf<ByteArray>()
  var refuseUpload = false
  val queries = mutableListOf<String>()
  val accepted = linkedMapOf<String, String>()
  var loseReply = false
  var receipt: String? = null
  private var intercept = ""
  private var status = 0
  private var response = ""

  fun intercept(endpoint: String, code: Int, value: String) {
    intercept = endpoint
    status = code
    response = value
  }

  private val engine = MockEngine { request ->
    val path = request.url.encodedPath
    val body = request.body.toByteArray().decodeToString()
    val headers = headersOf(HttpHeaders.ContentType, "application/json")
    val prefix = "/proxy/chat/_matrix/client/v3/"
    calls.add(request.method.value + " " + path)
    if (path == "/proxy/chat/_matrix/media/v3/upload") {
      check(request.headers[HttpHeaders.Authorization] == "Bearer fixture-token")
      uploads.add(request.body.toByteArray())
      if (refuseUpload) return@MockEngine respond("{}", HttpStatusCode.Forbidden, headers)
      return@MockEngine respond("""{"content_uri":"mxc://chat.test/preview"}""",
        HttpStatusCode.OK, headers)
    }
    check(path.startsWith(prefix)) { path }
    if (!path.contains("/profile/")) check(request.headers[HttpHeaders.Authorization] == "Bearer fixture-token")
    val endpoint = path.removePrefix(prefix)
    if (intercept.isNotEmpty() && intercept in endpoint) {
      return@MockEngine respond(response, HttpStatusCode.fromValue(status), headersOf(
        HttpHeaders.ContentType to listOf("application/json"), HttpHeaders.RetryAfter to listOf("120")
      ))
    }
    val answer = when {
      endpoint == "account/whoami" -> """{"user_id":"@bot:test","device_id":"BOT"}"""
      endpoint == "rooms/!news:test/state" -> {
        if (unavailable) return@MockEngine respond("{}", HttpStatusCode.ServiceUnavailable, headers)
        val reader = if (member) join("@reader:test") else ""
        val visitor = if (guestJoined) join(guest.user) else ""
        """[{"type":"m.room.create","state_key":"","content":{}}
          ${join("@bot:test")}$reader$visitor$encryption]"""
      }
      endpoint.startsWith("rooms/!news:test/state/m.room.encryption") -> {
        if (!independentState) return@MockEngine respond(
          """{"errcode":"M_NOT_FOUND","error":"absent"}""", HttpStatusCode.NotFound, headers
        )
        """{"algorithm":"m.megolm.v1.aes-sha2"}"""
      }
      endpoint.startsWith("profile/") -> "{}"
      endpoint.endsWith("/filter") -> """{"filter_id":"1"}"""
      endpoint == "keys/upload" -> {
        sender = Json.parseToJsonElement(body).jsonObject.getValue("device_keys").toString()
        """{"one_time_key_counts":{}}"""
      }
      endpoint == "keys/query" -> {
        val bot = if (sender.isEmpty()) "" else """"BOT":$sender"""
        val readers = if ("@reader:test" in body) ""","@reader:test":{$keys}""" else ""
        val visitor = if (guest.user in body) ""","@guest:test":{"LAPTOP":${guest.keys}}""" else ""
        queries.add(body)
        val failed = if (failures && readers.isNotEmpty()) ""","failures":{"test":{}}""" else ""
        """{"device_keys":{"@bot:test":{$bot}$readers$visitor}$failed}"""
      }
      endpoint == "keys/claim" -> {
        if (limitClaim) return@MockEngine respond(
          """{"retry_after_ms":60000}""", HttpStatusCode.TooManyRequests, headers
        )
        afterClaim.run()
        val entry = if (provideKeys) """"PHONE":{"signed_curve25519:1":${phone.claim()}}""" else ""
        val extra = if (provideTablet) ""","TABLET":{"signed_curve25519:2":${tablet.claim()}}""" else ""
        val visitor = if (guest.user in body)
          ""","@guest:test":{"LAPTOP":{"signed_curve25519:3":${guest.claim()}}}""" else ""
        """{"one_time_keys":{"@reader:test":{$entry$extra}$visitor}}"""
      }
      endpoint.startsWith("sendToDevice/m.room.encrypted/") -> {
        shares.add(body)
        afterShare.run()
        "{}"
      }
      endpoint.startsWith("rooms/!news:test/event/") -> {
        val event = endpoint.substringAfter("/event/")
        val target = accepted.entries.single { it.value == event }
        val type = target.key.substringAfter("/send/").substringBefore("/")
        val original = posts[accepted.keys.indexOf(target.key)]
        """{"event_id":"$event","room_id":"!news:test","sender":"@bot:test",
          "type":"$type","content":$original}"""
      }
      endpoint.startsWith("rooms/!news:test/send/") && request.method.value == "PUT" -> {
        val event = accepted.getOrPut(endpoint) {
          posts.add(body)
          "\$event" + posts.size
        }
        if (loseReply) {
          loseReply = false
          throw IOException("Lost acknowledgement")
        }
        receipt ?: """{"event_id":"$event"}"""
      }
      else -> error("Unexpected endpoint $endpoint")
    }
    respond(answer, HttpStatusCode.OK, headers)
  }

  private fun join(id: String) =
    """,{"type":"m.room.member","state_key":"$id","content":{"membership":"join"}}"""

  fun rooms() = TrixnityRooms(TrixnityClients(engine))

  override fun close() {
    engine.close()
    phone.close()
    tablet.close()
    replacement.close()
    guest.close()
  }
}
