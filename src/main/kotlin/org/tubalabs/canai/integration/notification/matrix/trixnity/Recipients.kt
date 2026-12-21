package org.tubalabs.canai.integration.notification.matrix.trixnity

import de.connect2x.trixnity.client.MatrixClient
import de.connect2x.trixnity.core.model.UserId
import de.connect2x.trixnity.core.model.keys.Key.Curve25519Key
import de.connect2x.trixnity.core.model.keys.Key.Ed25519Key
import de.connect2x.trixnity.core.model.keys.SignedDeviceKeys
import org.tubalabs.canai.integration.notification.matrix.session.MatrixDeviceProfile
import org.tubalabs.canai.integration.notification.matrix.session.MatrixInventoryDbo
import org.tubalabs.canai.integration.notification.matrix.session.MatrixInventoryDbo.Key

/** One live query. The saved inventory is only for review and never authorizes a share. */
internal class Recipients(
  private val client: MatrixClient, private val profile: MatrixDeviceProfile,
  private val trustAllDevices: Boolean
) {
  private val identity = client.signingKey.value.value
  private val rows = mutableListOf<Key>()
  val keys = mutableMapOf<UserId, MutableMap<String, SignedDeviceKeys>>()
  val targets = mutableMapOf<Pair<UserId, String>, String>()

  fun account(user: UserId, devices: Set<String>) {
    if (user == client.userId && client.deviceId !in devices) reject("ENCRYPTION")
    if (devices.isEmpty()) rows.add(Key(user.full, "", "", false, false))
    for (absent in profile.trusted()[user.full].orEmpty().keys - devices) {
      rows.add(Key(user.full, absent, "", true, false))
    }
  }

  fun device(user: UserId, id: String, signed: SignedDeviceKeys?) {
    val ed = signed?.signed?.keys?.filterIsInstance<Ed25519Key>()?.single()?.value?.value
    val curve = signed?.signed?.keys?.filterIsInstance<Curve25519Key>()?.single()?.value?.value
    if (signed != null) keys.getOrPut(user) { mutableMapOf() }[id] = signed
    if (user == client.userId && id == client.deviceId) {
      if (identity != ed || client.identityKey.value.value != curve) reject("ENCRYPTION")
      return
    }
    rows.add(Key(user.full, id, ed.orEmpty(), false, false))
    if (curve != null) targets[user to id] = curve
  }

  private val duplicateCurves by lazy {
    (targets.values + client.identityKey.value.value).groupingBy { it }.eachCount()
      .filterValues { it > 1 }.keys
  }

  fun publish(missing: Set<Pair<UserId, String>> = emptySet()) {
    val devices = rows.map {
      val target = UserId(it.account()) to it.device()
      if (targets[target] in duplicateCurves) {
        Key(it.account(), it.device(), "", false, false)
      } else if (target in missing) {
        Key(it.account(), it.device(), it.fingerprint(), it.absent(), true)
      } else it
    }
    profile.inventory(MatrixInventoryDbo(identity, System.currentTimeMillis(), devices))
  }

  // Recheck both public keys even when the signing fingerprint has no saved pin.
  fun sameDevices(other: Recipients) =
    targets == other.targets && rows.toSet() == other.rows.toSet()

  fun requireTrusted() {
    for (key in rows) {
      if (key.absent()) reject("TRUST")
      if (key.fingerprint().isEmpty()) reject("KEYS")
      val saved = profile.trusted()[key.account()].orEmpty()
      if (trustAllDevices && key.device() !in saved) continue
      if (saved[key.device()] != key.fingerprint()) reject("TRUST")
    }
    if (targets.isEmpty() || duplicateCurves.isNotEmpty()) reject("KEYS")
  }
}
