package org.tubalabs.canai.integration.notification.matrix.trixnity

import de.connect2x.trixnity.api.client.MatrixApiClient
import de.connect2x.trixnity.clientserverapi.model.authentication.GetLoginTypes
import de.connect2x.trixnity.clientserverapi.model.authentication.IdentifierType
import de.connect2x.trixnity.clientserverapi.model.authentication.Login
import de.connect2x.trixnity.clientserverapi.model.authentication.LoginType
import de.connect2x.trixnity.clientserverapi.model.authentication.Logout
import de.connect2x.trixnity.clientserverapi.model.authentication.WhoAmI
import de.connect2x.trixnity.core.model.RoomId
import io.ktor.client.request.bearerAuth
import org.springframework.stereotype.Component
import org.tubalabs.canai.integration.notification.matrix.MatrixAddress
import org.tubalabs.canai.integration.notification.matrix.MatrixLogin
import org.tubalabs.canai.integration.notification.matrix.MatrixLogin.Credentials
import org.tubalabs.canai.integration.notification.matrix.MatrixLogin.Reply
import java.nio.file.Path
import javax.net.ssl.SSLContext

/** Short-lived client only. No sync, device store, room discovery or automatic token refresh. */
@Component
class TrixnityLogin(private val trust: SSLContext? = null) : MatrixLogin {
  override fun check(root: Path, credentials: Credentials): Reply {
    var issued: String? = null
    try {
      MatrixAddress.requireDevice(credentials.homeserver(), credentials.sender(), credentials.device())
      if (credentials.room().isNotEmpty() && !RoomId.isReasonable(credentials.room())) {
        reject("UNKNOWN_ROOM")
      }
      return withClient(credentials.homeserver(), trust) {
        if (credentials.password().isNotEmpty()) {
          val login = signIn(credentials)
          if (!validToken(login.accessToken) || login.accessToken.contains(credentials.password())) {
            reject("AUTH")
          }
          issued = login.accessToken
          credentials.requireOwner(login.userId.full, login.deviceId)
        }
        val token = issued ?: credentials.accessToken()
        if (!validToken(token)) reject("AUTH")
        val owner = request(WhoAmI) { bearerAuth(token) }.getOrThrow()
        credentials.requireOwner(owner.userId.full, owner.deviceId)
        val code = if (credentials.room().isEmpty()) "IDENTIFIED" else checkRoom(credentials, token)
        Reply(code, issued)
      }
    } catch (failure: Exception) {
      issued?.let { retire(credentials.homeserver(), it) }
      return Reply(feedback(failure), null)
    }
  }

  private fun Credentials.requireOwner(userId: String, deviceId: String?) {
    if (userId != sender() || deviceId != device()) reject("IDENTITY")
  }

  private suspend fun MatrixApiClient.signIn(credentials: Credentials): Login.Response {
    val methods = request(GetLoginTypes).getOrThrow()
    if (LoginType.Password !in methods.flows) reject("UNSUPPORTED")
    val password = Login.Request(
      type = LoginType.Password.name,
      identifier = IdentifierType.User(credentials.sender()),
      password = credentials.password(),
      deviceId = credentials.device(),
      initialDeviceDisplayName = "Canai notifications"
    )
    return request(Login, password).getOrThrow()
  }

  override fun retire(homeserver: String, accessToken: String) {
    try {
      MatrixAddress.requireHomeserver(homeserver)
      withClient(homeserver, trust) { request(Logout) { bearerAuth(accessToken) }.getOrThrow() }
    } catch (_: InterruptedException) {
      Thread.currentThread().interrupt()
    } catch (_: Exception) {
      // Preserve the original validation error. Never log the server response.
    }
  }

  private fun validToken(value: String) = value.isNotEmpty() && value.all { it in '!'..'~' }
}
