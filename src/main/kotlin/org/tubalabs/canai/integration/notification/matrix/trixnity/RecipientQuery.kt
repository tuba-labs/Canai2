package org.tubalabs.canai.integration.notification.matrix.trixnity

import de.connect2x.trixnity.api.client.MatrixApiClient
import de.connect2x.trixnity.client.MatrixClient
import de.connect2x.trixnity.clientserverapi.model.key.GetKeys
import de.connect2x.trixnity.core.MSC3814
import de.connect2x.trixnity.core.model.UserId
import de.connect2x.trixnity.core.model.keys.EncryptionAlgorithm
import de.connect2x.trixnity.core.model.keys.Key.Curve25519Key
import de.connect2x.trixnity.core.model.keys.Key.Ed25519Key
import de.connect2x.trixnity.core.model.keys.SignedDeviceKeys
import de.connect2x.trixnity.crypto.driver.CryptoDriver
import de.connect2x.trixnity.crypto.driver.CryptoDriverException
import de.connect2x.trixnity.crypto.sign.SignService
import de.connect2x.trixnity.crypto.sign.VerifyResult
import de.connect2x.trixnity.crypto.sign.verify
import io.ktor.client.plugins.resources.post
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import org.tubalabs.canai.integration.notification.matrix.session.MatrixDeviceProfile

/** Use the raw account/device maps. GetKeys.Response silently skips malformed devices. */
internal class RecipientQuery(
  private val client: MatrixClient, private val api: MatrixApiClient,
  private val profile: MatrixDeviceProfile, private val trustAllDevices: Boolean
) {
  private val signing = client.di.get<SignService>()
  private val driver = client.di.get<CryptoDriver>()
  private val unsafe = Regex("[\\p{Cc}\\p{Cf}]")
  private val publicKey = Regex("[A-Za-z0-9+/]{43}")

  suspend fun query(joined: Set<UserId>): Recipients {
    joined.forEach { requireSafe(it.full) }
    val response = api.baseClient.post(GetKeys) {
      bearerAuth(profile.accessToken())
      contentType(ContentType.Application.Json)
      setBody(GetKeys.Request(joined.associateWith { emptySet() }, null))
    }
    val data = api.json.decodeFromString<JsonObject>(response.checkedBody("KEYS"))
    if (!data["failures"]?.jsonObject.isNullOrEmpty()) reject("KEYS")
    val accounts = data["device_keys"] as? JsonObject ?: reject("KEYS")
    val recipients = Recipients(client, profile, trustAllDevices)
    for (user in joined) {
      val devices = accounts[user.full]?.jsonObject.orEmpty()
      profile.trusted()[user.full].orEmpty().keys.forEach(::requireSafe)
      recipients.account(user, devices.keys)
      for ((id, entry) in devices) {
        requireSafe(id)
        recipients.device(user, id, verified(user, id, entry))
      }
    }
    recipients.publish()
    return recipients
  }

  suspend fun recheck(room: DestinationRoom, previous: Recipients) {
    val state = room.inspect()
    if (!state.encrypted) reject("ROOM")
    val current = query(state.joined)
    current.requireTrusted()
    if (!previous.sameDevices(current)) reject("TRUST")
  }

  private fun requireSafe(value: String) {
    if (value.length !in 1..255 || unsafe.containsMatchIn(value) || profile.containsSecret(value)) {
      reject("KEYS")
    }
  }

  @OptIn(MSC3814::class)
  private suspend fun verified(user: UserId, id: String, entry: JsonElement): SignedDeviceKeys? {
    val signed = try {
      api.json.decodeFromJsonElement<SignedDeviceKeys>(entry)
    } catch (_: SerializationException) {
      return null
    }
    val device = signed.signed
    if (device.userId != user || device.deviceId != id || id == "*" || device.dehydrated == true
      || EncryptionAlgorithm.Olm !in device.algorithms || EncryptionAlgorithm.Megolm !in device.algorithms
    ) return null
    val ed = device.keys.filterIsInstance<Ed25519Key>().singleOrNull() ?: return null
    val curve = device.keys.filterIsInstance<Curve25519Key>().singleOrNull() ?: return null
    if (ed.id != id || curve.id != id || !publicKey.matches(ed.value.value)
      || !publicKey.matches(curve.value.value) || profile.containsSecret(ed.value.value)
    ) return null
    if (signing.verify(signed, mapOf(user to setOf(ed))) !is VerifyResult.Valid) return null
    try {
      driver.key.curve25519PublicKey(curve.value.value).use {
        if (it.base64 != curve.value.value) return null
      }
    } catch (_: CryptoDriverException) {
      return null
    }
    return signed
  }
}
