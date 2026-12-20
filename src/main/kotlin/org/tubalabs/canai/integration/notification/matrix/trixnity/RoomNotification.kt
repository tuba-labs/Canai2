package org.tubalabs.canai.integration.notification.matrix.trixnity

import de.connect2x.trixnity.api.client.MatrixApiClient
import de.connect2x.trixnity.clientserverapi.model.room.SendMessageEvent
import de.connect2x.trixnity.core.model.EventId
import de.connect2x.trixnity.core.model.RoomId
import de.connect2x.trixnity.core.model.events.MessageEventContent
import de.connect2x.trixnity.core.model.events.m.RelatesTo
import de.connect2x.trixnity.core.model.events.m.room.EncryptedMessageEventContent.MegolmEncryptedMessageEventContent
import de.connect2x.trixnity.core.model.events.m.room.RoomMessageEventContent.TextBased.Text
import io.ktor.client.plugins.resources.put
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import java.io.IOException
import java.util.UUID
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.tubalabs.canai.integration.notification.matrix.session.MatrixDeviceException
import org.tubalabs.canai.integration.notification.matrix.session.MatrixDeviceProfile

/** A single Canai submission. Send through the room endpoint without enqueuing an SDK message. */
internal class RoomNotification(
  private val profile: MatrixDeviceProfile, private val id: UUID, body: String,
  private val parent: String?, private val png: ByteArray?
) {
  private val transaction = profile.transaction(id, parent.orEmpty())
  private val reply = parent?.let { RelatesTo.Reply(RelatesTo.ReplyTo(EventId(it))) }
  private val caption = Text(body, relatesTo = reply)
  val hasImage = png != null

  suspend fun content(api: MatrixApiClient, encrypted: Boolean): MessageEventContent {
    if (png == null) return caption
    return try {
      RoomImage(profile, png).upload(api, caption, encrypted)
    } catch (failure: Refused) {
      // Media uploads may be disabled or limited. Keep the public image links in the text.
      caption
    }
  }

  fun receipt(): TrixnityRooms.Result? {
    val event = transaction.event().orElse(null) ?: return null
    val code = when (transaction.type().orElseThrow()) {
      "m.room.message" -> "PLAIN"
      "m.room.encrypted" -> "ENCRYPTED"
      else -> error("Invalid Matrix receipt")
    }
    check(valid(event))
    return TrixnityRooms.Result(code, event)
  }

  suspend fun checkParent(api: MatrixApiClient, room: RoomId, encrypted: Boolean) {
    val attempted = transaction.type().orElse(null)
    if (attempted != null) {
      if (attempted != eventType(encrypted)) reject("ROOM")
      return
    }
    if (parent != null) {
      if (!valid(parent)) reject("PARENT")
      api.checkParent(profile, room, parent)
    }
  }

  suspend fun post(api: MatrixApiClient, room: RoomId, payload: MessageEventContent): String {
    val encrypted = payload is MegolmEncryptedMessageEventContent
    if (!encrypted && !profile.plainAllowed()) reject("ROOM")
    val type = eventType(encrypted)
    val endpoint = SendMessageEvent(room, type, id.toString())
    val serializer = checkNotNull(
      endpoint.requestSerializerBuilder(api.contentMappings, api.json, payload)
    )
    val body = api.json.encodeToString(serializer, payload)
    persist { transaction.begin(type) }
    val response = try {
      api.baseClient.put(endpoint) {
        bearerAuth(profile.accessToken())
        contentType(ContentType.Application.Json)
        setBody(body)
      }
    } catch (failure: RequestDeclined) {
      persist { transaction.declined() }
      throw failure
    }
    // Check the raw receipt before a decoder can collapse duplicate event IDs.
    if (response.status != HttpStatusCode.OK) reject("NETWORK")
    val result = api.json.parseToJsonElement(response.checkedBody("NETWORK")) as? JsonObject
      ?: reject("NETWORK")
    val event = result["event_id"] as? JsonPrimitive ?: reject("NETWORK")
    if ("errcode" in result || !event.isString || !valid(event.content)) reject("NETWORK")
    persist { transaction.confirm(event.content) }
    return event.content
  }

  private fun persist(write: () -> Unit) {
    try {
      write()
    } catch (failure: MatrixDeviceException) {
      throw failure
    } catch (_: IOException) {
      reject("MATRIX_STORAGE")
    }
  }

  private fun valid(event: String) =
    event.matches(Regex("\\$\\S{1,1024}")) && !profile.containsSecret(event)

  private fun eventType(encrypted: Boolean) = if (encrypted) "m.room.encrypted" else "m.room.message"
}
