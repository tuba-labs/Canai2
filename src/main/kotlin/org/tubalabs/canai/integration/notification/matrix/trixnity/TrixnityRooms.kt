package org.tubalabs.canai.integration.notification.matrix.trixnity

import de.connect2x.trixnity.api.client.MatrixApiClient
import de.connect2x.trixnity.clientserverapi.model.authentication.WhoAmI
import de.connect2x.trixnity.core.MatrixServerException
import de.connect2x.trixnity.core.model.EventId
import de.connect2x.trixnity.core.model.events.m.RelatesTo
import de.connect2x.trixnity.core.model.events.m.room.RoomMessageEventContent.TextBased.Text
import io.ktor.client.request.bearerAuth
import java.io.IOException
import java.util.UUID
import org.springframework.stereotype.Component
import org.tubalabs.canai.integration.notification.matrix.session.MatrixDeviceException
import org.tubalabs.canai.integration.notification.matrix.session.MatrixDeviceProfile

@Component
class TrixnityRooms(private val clients: TrixnityClients) {
  class Result(val code: String, val event: String? = null)

  fun refresh(profile: MatrixDeviceProfile) = exchange(profile, null)

  fun send(profile: MatrixDeviceProfile, transaction: UUID, body: String, parent: String?): Result {
    val reply = parent?.let { RelatesTo.Reply(RelatesTo.ReplyTo(EventId(it))) }
    return exchange(profile, Notification(transaction, Text(body, relatesTo = reply), parent))
  }

  private fun exchange(profile: MatrixDeviceProfile, message: Notification?): Result {
    val address = profile.address()
    val remote = DeviceCheck(clients.engine, profile::rateLimit)
    return try {
      clients.blocking {
        MatrixApiClient(httpClientEngine = clients.engine) {
          remote.configure(this)
          homeserver(address.homeserver())
        }.use { api ->
          val owner = api.request(WhoAmI) { bearerAuth(profile.accessToken()) }.getOrThrow()
          if (owner.userId.full != address.sender() || owner.deviceId != address.device()) reject("AUTH")
          val room = DestinationRoom(api, profile)
          val state = room.inspect()
          if (message != null) room.checkAttempt(message, state)
          if (!state.encrypted) {
            room.confirmPlain()
            return@use Result("PLAIN", message?.let { room.post(it, it.content) })
          }
          clients.open(profile.checkpoint(), address.homeserver(), address.sender(),
            address.device(), profile.accessToken()) { client ->
            val devices = RecipientQuery(client, api, profile)
            val current = devices.query(state.joined)
            if (message == null) return@open Result("ENCRYPTED")
            val encrypted = RoomEncryption(client, current).encrypt(room.id, message.content) {
              devices.recheck(room, current)
            }
            devices.recheck(room, current)
            Result("ENCRYPTED", room.post(message, encrypted))
          }
        }
      }
    } catch (failure: Rejected) {
      Result(failure.code)
    } catch (failure: MatrixServerException) {
      Result(if (failure.statusCode.value == 403) "PERMISSION" else "REJECTED")
    } catch (failure: MatrixDeviceException) {
      throw failure
    } catch (_: IOException) {
      Result("NETWORK")
    }
  }
}

internal class Notification(val transaction: UUID, val content: Text, val parent: String?)
