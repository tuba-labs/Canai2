package org.tubalabs.canai.integration.notification.matrix.trixnity

import de.connect2x.trixnity.api.client.MatrixApiClient
import de.connect2x.trixnity.clientserverapi.model.room.GetState
import de.connect2x.trixnity.clientserverapi.model.room.GetStateEvent
import de.connect2x.trixnity.core.model.RoomId
import io.ktor.client.plugins.resources.get
import io.ktor.client.request.bearerAuth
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
    } catch (_: Refused) {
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
    } catch (failure: Refused) {
      if (!failure.missing || !profile.plainAllowed()) reject("ROOM")
    }
  }
}
