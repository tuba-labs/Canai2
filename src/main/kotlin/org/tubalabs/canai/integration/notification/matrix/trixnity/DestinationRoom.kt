package org.tubalabs.canai.integration.notification.matrix.trixnity

import de.connect2x.trixnity.api.client.MatrixApiClient
import de.connect2x.trixnity.clientserverapi.model.room.GetEvent
import de.connect2x.trixnity.clientserverapi.model.room.GetState
import de.connect2x.trixnity.clientserverapi.model.room.GetStateEvent
import de.connect2x.trixnity.clientserverapi.model.room.SendMessageEvent
import de.connect2x.trixnity.core.ErrorResponse
import de.connect2x.trixnity.core.MatrixServerException
import de.connect2x.trixnity.core.model.EventId
import de.connect2x.trixnity.core.model.RoomId
import de.connect2x.trixnity.core.model.events.MessageEventContent
import de.connect2x.trixnity.core.model.events.m.room.EncryptedMessageEventContent.MegolmEncryptedMessageEventContent
import io.ktor.client.plugins.resources.get
import io.ktor.client.request.bearerAuth
import io.ktor.client.statement.bodyAsText
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.tubalabs.canai.integration.notification.matrix.session.MatrixDeviceProfile

internal class DestinationRoom(private val api: MatrixApiClient, private val profile: MatrixDeviceProfile) {
  private val address = profile.address()
  val id = RoomId(address.room())
  private val token = profile.accessToken()

  suspend fun inspect(): RoomProtection {
    if (!id.isReasonable) reject("ROOM")
    val response = try {
      api.baseClient.get(GetState(id)) { bearerAuth(token) }
    } catch (_: MatrixServerException) {
      reject("MEMBERSHIP")
    }
    val events = api.json.decodeFromString<JsonArray>(response.checkedBody("ROOM"))
    // Pin even malformed, duplicated or unsupported encryption before any further validation.
    if (events.any { (it as? JsonObject)?.get("type") == JsonPrimitive("m.room.encryption") }) {
      profile.rememberEncryption()
    }
    return api.json.inspectRoom(events, id.full, address.sender())
  }

  suspend fun confirmPlain() {
    if (!profile.plainAllowed()) reject("ROOM")
    try {
      api.baseClient.get(GetStateEvent(id, "m.room.encryption")) { bearerAuth(token) }
      profile.rememberEncryption()
      reject("ROOM")
    } catch (failure: MatrixServerException) {
      if (!failure.missing() || !profile.plainAllowed()) reject("ROOM")
    }
  }

  suspend fun checkAttempt(message: Notification, state: RoomProtection) {
    val attempt = profile.attempt(message.transaction).orElse(null)
    if (attempt != null) {
      if (attempt != eventType(state.encrypted)) reject("ROOM")
      return
    }
    val parent = message.parent ?: return
    val event = try {
      val response = api.baseClient.get(GetEvent(id, EventId(parent))) { bearerAuth(token) }
      api.json.decodeFromString<JsonObject>(response.bodyAsText())
    } catch (failure: MatrixServerException) {
      reject(if (failure.missing()) "MISSING_PARENT" else "PARENT")
    }
    if (event["event_id"] != JsonPrimitive(parent) || event["room_id"] != JsonPrimitive(id.full)
      || event["sender"] != JsonPrimitive(address.sender())
      || event["type"] !in listOf(JsonPrimitive("m.room.message"), JsonPrimitive("m.room.encrypted"))
    ) reject("PARENT")
    if ((event["unsigned"] as? JsonObject)?.get("redacted_because") is JsonObject) {
      reject("MISSING_PARENT")
    }
    val content = event["content"] as? JsonObject ?: reject("PARENT")
    if ("body" !in content && "ciphertext" !in content) reject("PARENT")
  }

  suspend fun post(message: Notification, content: MessageEventContent): String {
    val encrypted = content is MegolmEncryptedMessageEventContent
    if (!encrypted && !profile.plainAllowed()) reject("ROOM")
    val type = eventType(encrypted)
    val transaction = message.transaction
    profile.attempting(transaction, type)
    val endpoint = SendMessageEvent(id, type, transaction.toString())
    val event = try {
      api.request(endpoint, content) { bearerAuth(token) }.getOrThrow().eventId.full
    } catch (_: SerializationException) {
      reject("NETWORK")
    }
    if (!event.matches(Regex("\\$\\S{1,1024}")) || profile.containsSecret(event)) reject("NETWORK")
    profile.finished(transaction)
    return event
  }

  private fun eventType(encrypted: Boolean) = if (encrypted) "m.room.encrypted" else "m.room.message"

  private fun MatrixServerException.missing() =
    statusCode == HttpStatusCode.NotFound && errorResponse is ErrorResponse.NotFound
}
