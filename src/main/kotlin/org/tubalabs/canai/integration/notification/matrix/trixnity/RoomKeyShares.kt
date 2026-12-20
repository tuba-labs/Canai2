package org.tubalabs.canai.integration.notification.matrix.trixnity

import de.connect2x.trixnity.core.model.UserId
import de.connect2x.trixnity.core.model.events.ToDeviceEventContent
import de.connect2x.trixnity.core.model.events.m.room.EncryptedToDeviceEventContent.OlmEncryptedToDeviceEventContent
import de.connect2x.trixnity.crypto.olm.MegolmEncryptionServiceRequestHandler

/** Trixnity can omit unavailable devices, including the entire sendToDevice request. */
internal class RoomKeyShares(
  private val recipients: Recipients
) : MegolmEncryptionServiceRequestHandler {
  private var messages = emptyMap<UserId, Map<String, ToDeviceEventContent>>()
  private var transaction = ""

  override suspend fun sendToDevice(
    events: Map<UserId, Map<String, ToDeviceEventContent>>, transactionId: String
  ): Result<Unit> {
    check(messages.isEmpty())
    messages = events
    transaction = transactionId
    return Result.success(Unit)
  }

  suspend fun release(handler: MegolmEncryptionServiceRequestHandler, recheck: suspend () -> Unit) {
    val missing = recipients.targets.toMutableMap()
    for ((account, devices) in messages) {
      for ((device, event) in devices) {
        val target = account to device
        val curve = missing[target] ?: reject("TRUST")
        if (event is OlmEncryptedToDeviceEventContent && event.ciphertext.keys == setOf(curve)) {
          missing.remove(target)
        }
      }
    }
    if (missing.isNotEmpty()) {
      recipients.publish(missing.keys)
      reject("KEYS")
    }
    recheck()
    handler.sendToDevice(messages, transaction).getOrThrow()
  }
}
