package org.tubalabs.canai.integration.notification.matrix.trixnity

import de.connect2x.trixnity.api.client.MatrixApiClient
import de.connect2x.trixnity.clientserverapi.model.room.GetState
import de.connect2x.trixnity.core.model.RoomId
import de.connect2x.trixnity.core.model.UserId
import de.connect2x.trixnity.core.model.events.m.room.CreateEventContent
import de.connect2x.trixnity.core.model.events.m.room.PowerLevelsEventContent
import de.connect2x.trixnity.core.model.events.m.room.get
import de.connect2x.trixnity.core.model.keys.EncryptionAlgorithm
import io.ktor.client.plugins.resources.get
import io.ktor.client.request.bearerAuth
import io.ktor.client.statement.bodyAsText
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.decodeFromJsonElement
import org.tubalabs.canai.integration.notification.matrix.MatrixLogin.Credentials

internal suspend fun MatrixApiClient.checkRoom(credentials: Credentials, token: String): String {
  val room = credentials.room()
  val sender = credentials.sender()
  val endpoint = GetState(RoomId(room))
  val response = baseClient.get(endpoint) { bearerAuth(token) }
  // Inspect the wire algorithm before deserializing. EncryptionEventContent defaults to Megolm
  // even when the server omitted the algorithm. Ignore unrelated state content.
  val state = json.decodeFromString<JsonArray>(response.bodyAsText())
  val selected = mutableMapOf<String, JsonObject>()
  for (element in state) {
    val event = element as? JsonObject ?: reject("ROOM")
    if ("room_id" in event && event["room_id"] != JsonPrimitive(room)) reject("ROOM")
    val type = (event["type"] as? JsonPrimitive)?.content ?: reject("ROOM")
    when (type) {
      "m.room.member" -> if (event["state_key"] != JsonPrimitive(sender)) continue
      "m.room.create", "m.room.power_levels", "m.room.encryption" ->
        if (event["state_key"] != JsonPrimitive("")) reject("ROOM")
      else -> continue
    }
    if (selected.put(type, event) != null) reject("ROOM")
  }
  val create = selected["m.room.create"] ?: reject("ROOM")
  val member = selected["m.room.member"]?.get("content") as? JsonObject
  if (member?.get("membership") != JsonPrimitive("join")) reject("MEMBERSHIP")
  val encryption = selected["m.room.encryption"]
  if (encryption != null) {
    val content = encryption["content"] as? JsonObject ?: reject("ENCRYPTION")
    if (content["algorithm"] != JsonPrimitive(EncryptionAlgorithm.Megolm.name)) reject("ENCRYPTION")
  }
  val type = if (encryption == null) "m.room.message" else "m.room.encrypted"
  selected["m.room.power_levels"]?.let { checkPower(create, it, sender, type) }
  if (encryption != null) return "ENCRYPTED"
  if (!credentials.allowPlain()) reject("CONSENT")
  return "PLAIN"
}

private fun MatrixApiClient.checkPower(
  create: JsonObject, event: JsonObject, sender: String, type: String
) {
  val user = UserId(sender)
  val room = json.decodeFromJsonElement<CreateEventContent>(create.getValue("content"))
  if (room.roomVersion == "12" && (create["sender"] == JsonPrimitive(sender)
      || user in room.additionalCreators.orEmpty())) return
  val power = json.decodeFromJsonElement<PowerLevelsEventContent>(event.getValue("content"))
  val own = power.users[user] ?: power.usersDefault
  val required = power.events[type] ?: power.eventsDefault
  if (own < required) reject("PERMISSION")
}
