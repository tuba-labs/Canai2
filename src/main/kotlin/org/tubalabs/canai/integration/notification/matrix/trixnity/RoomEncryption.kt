package org.tubalabs.canai.integration.notification.matrix.trixnity

import de.connect2x.trixnity.client.MatrixClient
import de.connect2x.trixnity.clientserverapi.model.key.ClaimKeys
import de.connect2x.trixnity.core.model.RoomId
import de.connect2x.trixnity.core.model.UserId
import de.connect2x.trixnity.core.model.events.MessageEventContent
import de.connect2x.trixnity.core.model.events.m.room.EncryptionEventContent
import de.connect2x.trixnity.core.model.events.m.room.HistoryVisibilityEventContent.HistoryVisibility
import de.connect2x.trixnity.core.model.events.m.room.Membership
import de.connect2x.trixnity.core.model.keys.KeyAlgorithm
import de.connect2x.trixnity.crypto.key.DeviceTrustLevel
import de.connect2x.trixnity.crypto.olm.MegolmEncryptionServiceImpl
import de.connect2x.trixnity.crypto.olm.MegolmEncryptionService.EncryptMegolmError
import de.connect2x.trixnity.crypto.olm.OlmEncryptionServiceImpl
import de.connect2x.trixnity.crypto.olm.OlmEncryptionServiceRequestHandler
import de.connect2x.trixnity.crypto.olm.OlmStore
import de.connect2x.trixnity.crypto.olm.StoredInboundMegolmSession

/** Scope SDK device lookup to this verified snapshot. Delegate sessions to the persistent bot. */
internal class RoomEncryption(private val client: MatrixClient, private val recipients: Recipients) {
  private val store = object : OlmStore by client.di.get<OlmStore>() {
    override suspend fun getDeviceKeys(userId: UserId) = recipients.keys[userId]

    override suspend fun getTrustLevel(userId: UserId, deviceId: String) =
      if ((userId to deviceId) in recipients.targets) DeviceTrustLevel.Valid(true)
      else DeviceTrustLevel.Blocked

    override suspend fun getMembers(roomId: RoomId, memberships: Set<Membership>) =
      recipients.keys.keys

    // The bot never decrypts its own history. Avoid archiving a new inbound key per notification.
    override suspend fun updateInboundMegolmSession(
      sessionId: String, roomId: RoomId,
      updater: (StoredInboundMegolmSession?) -> StoredInboundMegolmSession?
    ) = Unit

    override suspend fun getHistoryVisibility(roomId: RoomId) = HistoryVisibility.JOINED
  }

  private val claims = object : OlmEncryptionServiceRequestHandler {
    override suspend fun claimKeys(
      oneTimeKeys: Map<UserId, Map<String, KeyAlgorithm>>
    ): Result<ClaimKeys.Response> =
      client.api.key.claimKeys(oneTimeKeys).mapCatching { response ->
        if (!response.failures.isNullOrEmpty()) reject("KEYS")
        response
      }
  }

  suspend fun encrypt(room: RoomId, message: MessageEventContent, recheck: suspend () -> Unit) =
    with(client.di) {
      recipients.requireTrusted()
      val shares = RoomKeyShares(recipients)
      val olm = OlmEncryptionServiceImpl(get(), get(), store, claims, get(), get(), get())
      val megolm = MegolmEncryptionServiceImpl(get(), get(), store, shares, olm, get(), get())
      // Discard even an unused checkpoint. A failed previous attempt may already have shared it.
      store.updateOutboundMegolmSession(room) { null }
      val settings = EncryptionEventContent(rotationPeriodMsgs = 1)
      val encrypted = megolm.encryptMegolm(message, room, settings).getOrElse {
        if (it is EncryptMegolmError.NetworkError) throw it.error
        throw it
      }
      shares.release(get(), recheck)
      encrypted
    }
}
