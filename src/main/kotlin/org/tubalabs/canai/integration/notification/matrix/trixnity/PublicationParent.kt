package org.tubalabs.canai.integration.notification.matrix.trixnity

import de.connect2x.trixnity.api.client.MatrixApiClient
import de.connect2x.trixnity.clientserverapi.model.room.GetEvent
import de.connect2x.trixnity.core.model.EventId
import de.connect2x.trixnity.core.model.RoomId
import io.ktor.client.plugins.resources.get
import io.ktor.client.request.bearerAuth
import io.ktor.http.HttpStatusCode
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.tubalabs.canai.integration.notification.matrix.session.MatrixDeviceProfile

internal suspend fun MatrixApiClient.checkParent(
  profile: MatrixDeviceProfile, room: RoomId, parent: String
) {
  val event = try {
    val response = baseClient.get(GetEvent(room, EventId(parent))) { bearerAuth(profile.accessToken()) }
    if (response.status != HttpStatusCode.OK) reject("PARENT")
    json.parseToJsonElement(response.checkedBody("PARENT")) as? JsonObject ?: reject("PARENT")
  } catch (failure: Refused) {
    reject(if (failure.missing) "MISSING_PARENT" else "PARENT")
  }
  val field = when (event["type"]) {
    JsonPrimitive("m.room.message") -> "body"
    JsonPrimitive("m.room.encrypted") -> "ciphertext"
    else -> reject("PARENT")
  }
  if (event["event_id"] != JsonPrimitive(parent) || event["room_id"] != JsonPrimitive(room.full)
    || event["sender"] != JsonPrimitive(profile.address().sender()) || "errcode" in event
  ) reject("PARENT")
  val unsigned = event["unsigned"]?.let { it as? JsonObject ?: reject("PARENT") }
  unsigned?.get("redacted_because")?.let {
    val reason = it as? JsonObject ?: reject("PARENT")
    // Older room versions use a top-level target. Newer ones place it in content.
    val targets = listOfNotNull(reason["redacts"], (reason["content"] as? JsonObject)?.get("redacts"))
    if (reason["type"] != JsonPrimitive("m.room.redaction") || targets.isEmpty()
      || targets.any { target -> target != JsonPrimitive(parent) }
      || "room_id" in reason && reason["room_id"] != JsonPrimitive(room.full)
    ) reject("PARENT")
    reject("MISSING_PARENT")
  }
  val content = event["content"] as? JsonObject ?: reject("PARENT")
  val value = content[field] as? JsonPrimitive ?: reject("PARENT")
  if (!value.isString || value.content.isEmpty()) reject("PARENT")
}
