package org.tubalabs.canai.integration.notification.matrix.trixnity

import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** Fresh disposable recipient. Read only wire events, independently of the sender's store. */
class LiveRecipient(private val server: String, private val token: String) : AutoCloseable {
  private val http = HttpClient.newHttpClient()
  private val owner = request("account/whoami")
  val device = RecipientDevice(owner.text("user_id"), owner.text("device_id"))

  fun upload() {
    val query = request("keys/query", """{"device_keys":{"${device.user}":["${device.id}"]}}""")
    check(query.obj("device_keys").obj(device.user).isEmpty()) { "Use a fresh reader device" }
    request("keys/upload", """{"device_keys":${device.keys},
      "one_time_keys":{"signed_curve25519:1":${device.claim()}}}""")
  }

  fun verify(room: String, sender: String, expected: List<String>) {
    val sync = request("sync")
    val keys = sync.obj("to_device").events().filter { it.text("sender") == sender }
      .map { device.roomKey(it.obj("content")) }.associateBy { it.text("session_id") }
    val joined = sync.obj("rooms").obj("join")
    val messages = joined.obj(room).obj("timeline").events()
      .filter { it.text("type") in setOf("m.room.encrypted", "m.room.message") }
    check(messages.size == 3 && expected.size == 3) { "Expected exactly three messages" }
    for ((index, event) in messages.withIndex()) {
      check(event.text("sender") == sender && event.text("type") == "m.room.encrypted")
      val wire = event.obj("content")
      check("body" !in wire && "msgtype" !in wire)
      check(expected.flatMap { it.lines() }.none { it in event.toString() })
      val key = keys.getValue(wire.text("session_id"))
      check(key.text("room_id") == room)
      val clear = Json.parseToJsonElement(device.decryptPost(key, wire)).jsonObject
      check(clear.text("room_id") == room && clear.text("type") == "m.room.message")
      val text = clear.obj("content")
      check(text.text("msgtype") == "m.text" && text.text("body") == expected[index])
      if (index == 2) {
        val reply = wire.obj("m.relates_to").obj("m.in_reply_to")
        check(reply.text("event_id") == messages[1].text("event_id"))
      } else check("m.relates_to" !in wire && "m.relates_to" !in text)
    }
  }

  private fun request(path: String, data: String? = null): JsonObject {
    val request = HttpRequest.newBuilder(URI.create("$server/_matrix/client/v3/$path"))
      .timeout(Duration.ofSeconds(30)).header("Authorization", "Bearer $token")
    if (data != null) request.header("Content-Type", "application/json")
      .POST(HttpRequest.BodyPublishers.ofString(data))
    val response = http.send(request.build(), HttpResponse.BodyHandlers.ofString())
    check(response.statusCode() == 200) { "Reader request failed for $path" }
    return Json.parseToJsonElement(response.body()).jsonObject
  }

  private fun JsonObject.events() = getValue("events").jsonArray.map { it.jsonObject }
  private fun JsonObject.obj(key: String) = getValue(key).jsonObject
  private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content

  override fun close() {
    device.close()
    http.close()
  }
}
