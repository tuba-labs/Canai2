package org.tubalabs.canai.integration.notification.matrix.trixnity

import de.connect2x.trixnity.client.RepositoriesModule
import de.connect2x.trixnity.client.store.KeyVerificationState
import de.connect2x.trixnity.client.store.StoreTransactionManager
import de.connect2x.trixnity.client.store.repository.AccountRepository
import de.connect2x.trixnity.client.store.repository.CrossSigningKeysRepository
import de.connect2x.trixnity.client.store.repository.DeviceKeysRepository
import de.connect2x.trixnity.client.store.repository.InMemoryAccountRepository
import de.connect2x.trixnity.client.store.repository.InMemoryCrossSigningKeysRepository
import de.connect2x.trixnity.client.store.repository.InMemoryDeviceKeysRepository
import de.connect2x.trixnity.client.store.repository.InMemoryInboundMegolmMessageIndexRepository
import de.connect2x.trixnity.client.store.repository.InMemoryInboundMegolmSessionRepository
import de.connect2x.trixnity.client.store.repository.InMemoryKeyVerificationStateRepository
import de.connect2x.trixnity.client.store.repository.InMemoryMigrationRepository
import de.connect2x.trixnity.client.store.repository.InMemoryOlmAccountRepository
import de.connect2x.trixnity.client.store.repository.InMemoryOlmForgetFallbackKeyAfterRepository
import de.connect2x.trixnity.client.store.repository.InMemoryOlmSessionRepository
import de.connect2x.trixnity.client.store.repository.InMemoryOutboundMegolmSessionRepository
import de.connect2x.trixnity.client.store.repository.InMemoryOutdatedKeysRepository
import de.connect2x.trixnity.client.store.repository.InboundMegolmMessageIndexRepository
import de.connect2x.trixnity.client.store.repository.InboundMegolmMessageIndexRepositoryKey
import de.connect2x.trixnity.client.store.repository.InboundMegolmSessionRepository
import de.connect2x.trixnity.client.store.repository.KeyVerificationStateKey
import de.connect2x.trixnity.client.store.repository.KeyVerificationStateRepository
import de.connect2x.trixnity.client.store.repository.MigrationRepository
import de.connect2x.trixnity.client.store.repository.OlmAccountRepository
import de.connect2x.trixnity.client.store.repository.OlmForgetFallbackKeyAfterRepository
import de.connect2x.trixnity.client.store.repository.OlmSessionRepository
import de.connect2x.trixnity.client.store.repository.OutboundMegolmSessionRepository
import de.connect2x.trixnity.client.store.repository.OutdatedKeysRepository
import de.connect2x.trixnity.client.store.repository.inMemory
import de.connect2x.trixnity.core.model.keys.KeyAlgorithm
import de.connect2x.trixnity.core.serialization.createMatrixEventJson
import de.connect2x.trixnity.crypto.olm.StoredInboundMegolmMessageIndex
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.encodeToJsonElement
import org.koin.core.module.Module

/** One bot, one atomic checkpoint. No credentials, timelines, media or outgoing message queue. */
internal class BotRepositories {
  private val json = createMatrixEventJson()
  val account = InMemoryAccountRepository()
  val olm = InMemoryOlmAccountRepository()
  private val fallback = InMemoryOlmForgetFallbackKeyAfterRepository()
  private val sessions = InMemoryOlmSessionRepository()
  private val inbound = InMemoryInboundMegolmSessionRepository()
  private val outbound = InMemoryOutboundMegolmSessionRepository()
  private val indices = InMemoryInboundMegolmMessageIndexRepository()
  private val outdated = InMemoryOutdatedKeysRepository()
  private val devices = InMemoryDeviceKeysRepository()
  private val signing = InMemoryCrossSigningKeysRepository()
  private val verification = InMemoryKeyVerificationStateRepository()
  private val migrations = InMemoryMigrationRepository()

  suspend fun module(transactions: StoreTransactionManager): Module =
    RepositoriesModule.inMemory().create().apply {
      single<StoreTransactionManager> { transactions }
      single<AccountRepository> { account }
      single<OlmAccountRepository> { olm }
      single<OlmForgetFallbackKeyAfterRepository> { fallback }
      single<OlmSessionRepository> { sessions }
      single<InboundMegolmSessionRepository> { inbound }
      single<OutboundMegolmSessionRepository> { outbound }
      single<InboundMegolmMessageIndexRepository> { indices }
      single<OutdatedKeysRepository> { outdated }
      single<DeviceKeysRepository> { devices }
      single<CrossSigningKeysRepository> { signing }
      single<KeyVerificationStateRepository> { verification }
      single<MigrationRepository> { migrations }
    }

  // Use the SDK's serializers, including its custom encodings for signed device keys.
  fun snapshot(): JsonObject = JsonObject(buildMap {
    put("account", json.encodeToJsonElement(account.content.value))
    put("olm", json.encodeToJsonElement(olm.content.value))
    put("fallback", json.encodeToJsonElement(fallback.content.value))
    put("sessions", json.encodeToJsonElement(sessions.content.value))
    put("inbound", json.encodeToJsonElement(inbound.content.value))
    put("outbound", json.encodeToJsonElement(outbound.content.value))
    put("indices", json.encodeToJsonElement(indices.content.value.values.toList()))
    put("outdated", json.encodeToJsonElement(outdated.content.value))
    put("devices", json.encodeToJsonElement(devices.content.value))
    put("signing", json.encodeToJsonElement(signing.content.value))
    put("verification", json.encodeToJsonElement(verification.content.value.map { (k, v) ->
      Triple(k.keyId, k.keyAlgorithm.name, v)
    }))
    put("migrations", json.encodeToJsonElement(migrations.content.value))
  })

  fun restore(data: JsonObject) {
    account.content.restore(data.getValue("account"))
    olm.content.restore(data.getValue("olm"))
    fallback.content.restore(data.getValue("fallback"))
    sessions.content.restore(data.getValue("sessions"))
    inbound.content.restore(data.getValue("inbound"))
    outbound.content.restore(data.getValue("outbound"))
    indices.content.value = json.decodeFromJsonElement<List<StoredInboundMegolmMessageIndex>>(
      data.getValue("indices")
    ).associateBy { InboundMegolmMessageIndexRepositoryKey(it.sessionId, it.roomId, it.messageIndex) }
    outdated.content.restore(data.getValue("outdated"))
    devices.content.restore(data.getValue("devices"))
    signing.content.restore(data.getValue("signing"))
    val keys = json.decodeFromJsonElement<List<Triple<String, String, KeyVerificationState>>>(
      data.getValue("verification")
    )
    verification.content.value = keys.associate { (id, algorithm, value) ->
      KeyVerificationStateKey(id, KeyAlgorithm.of(algorithm)) to value
    }
    migrations.content.restore(data.getValue("migrations"))
  }

  private inline fun <reified T> MutableStateFlow<T>.restore(data: JsonElement) {
    value = json.decodeFromJsonElement<T>(data)
  }
}
