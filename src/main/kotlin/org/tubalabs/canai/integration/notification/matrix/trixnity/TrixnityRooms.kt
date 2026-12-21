package org.tubalabs.canai.integration.notification.matrix.trixnity

import de.connect2x.trixnity.api.client.MatrixApiClient
import de.connect2x.trixnity.clientserverapi.model.authentication.WhoAmI
import de.connect2x.trixnity.core.MatrixServerException
import io.ktor.client.request.bearerAuth
import java.io.IOException
import java.util.UUID
import org.springframework.stereotype.Component
import org.tubalabs.canai.integration.notification.matrix.session.MatrixDeviceException
import org.tubalabs.canai.integration.notification.matrix.session.MatrixDeviceProfile

@Component
class TrixnityRooms(private val clients: TrixnityClients) {
  class Result(val code: String, val event: String? = null)

  fun refresh(profile: MatrixDeviceProfile) = exchange(profile, null, false)

  fun send(
    profile: MatrixDeviceProfile, transaction: UUID, body: String, parent: String?,
    trustAllDevices: Boolean, png: ByteArray?, fallback: String
  ): Result {
    val message = try {
      RoomNotification(profile, transaction, body, parent, png, fallback)
    } catch (failure: MatrixDeviceException) {
      throw failure
    } catch (_: IOException) {
      return Result("MATRIX_STORAGE")
    }
    // A crash after the PUT but before Canai saved DELIVERED must not start a new conversation.
    return message.receipt() ?: exchange(profile, message, trustAllDevices)
  }

  private fun exchange(
    profile: MatrixDeviceProfile, message: RoomNotification?, trustAllDevices: Boolean
  ): Result {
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
          message?.checkParent(api, room.id, state.encrypted)
          if (!state.encrypted) {
            room.confirmPlain()
            val content = message?.content(api, false) ?: return@use Result("PLAIN")
            if (message.hasImage) room.confirmPlain()
            return@use Result("PLAIN", message.post(api, room.id, content))
          }
          clients.open(profile.checkpoint(), address.homeserver(), address.sender(),
            address.device(), profile.accessToken()) { client ->
            val devices = RecipientQuery(client, api, profile, trustAllDevices)
            val current = devices.query(state.joined)
            if (message == null) return@open Result("ENCRYPTED")
            current.requireTrusted()
            val content = message.content(api, true)
            val encrypted = RoomEncryption(client, current).encrypt(room.id, content) {
              devices.recheck(room, current)
            }
            devices.recheck(room, current)
            Result("ENCRYPTED", message.post(api, room.id, encrypted))
          }
        }
      }
    } catch (failure: Rejected) {
      Result(failure.code)
    } catch (failure: Refused) {
      Result(if (failure.status == 403) "PERMISSION" else "REJECTED")
    } catch (failure: MatrixServerException) {
      // The bot's authentication plugin may handle a 401 before the response validator.
      when (failure.statusCode.value) {
        401 -> Result("AUTH")
        403 -> Result("PERMISSION")
        408, in 500..599 -> Result("NETWORK")
        else -> Result("REJECTED")
      }
    } catch (failure: MatrixDeviceException) {
      throw failure
    } catch (_: IOException) {
      Result("NETWORK")
    }
  }
}
