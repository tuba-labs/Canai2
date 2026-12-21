package org.tubalabs.canai.integration.notification.matrix.trixnity

import de.connect2x.trixnity.client.store.StoreReadTransaction
import de.connect2x.trixnity.client.store.StoreTransactionManager
import de.connect2x.trixnity.client.store.StoreWriteTransaction
import de.connect2x.trixnity.client.store.cache.CacheTransaction
import de.connect2x.trixnity.client.store.repository.NoOpStoreReadTransaction
import de.connect2x.trixnity.client.store.repository.NoOpStoreWriteTransaction
import de.connect2x.trixnity.crypto.driver.CryptoDriver
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject

/** Publish the complete SDK transaction before its cache commit or any first key upload. */
internal class BotTransactions(
  private val sender: String,
  private val device: String,
  private val driver: CryptoDriver,
  private val store: TrixnityStore
) : StoreTransactionManager() {
  val repositories = BotRepositories()
  private val mutex = Mutex()
  private class Writing : AbstractCoroutineContextElement(Key) {
    companion object Key : CoroutineContext.Key<Writing>
  }

  var fingerprint: String? = null
    private set
  var curve: String? = null
    private set

  init {
    store.load()?.let {
      repositories.restore(Json.parseToJsonElement(it.decodeToString()).jsonObject)
      validate()
    }
  }

  override suspend fun <T> repositoryReadTransaction(block: suspend StoreReadTransaction.() -> T): T =
    if (coroutineContext[Writing] != null) block(NoOpStoreReadTransaction)
    else mutex.withLock { block(NoOpStoreReadTransaction) }

  override suspend fun <T> repositoryWriteTransaction(
    cacheTransaction: CacheTransaction,
    block: suspend StoreWriteTransaction.() -> T
  ): T = mutex.withLock {
    withContext(Writing()) {
      val before = repositories.snapshot()
      try {
        val result = block(NoOpStoreWriteTransaction(cacheTransaction))
        // Reject a whoami mismatch before MatrixClient can generate its initial Olm account.
        repositories.account.content.value[1L]?.let {
          check(it.userId.full == sender && it.deviceId == device)
        }
        val next = repositories.snapshot()
        // On first login the SDK writes the account and the Olm pickle in separate transactions.
        if (next != before && (fingerprint != null || repositories.olm.content.value.isNotEmpty())) {
          validate()
          store.commit(next.toString().encodeToByteArray(), checkNotNull(fingerprint), checkNotNull(curve))
        }
        result
      } catch (failure: Throwable) {
        repositories.restore(before)
        throw failure
      }
    }
  }

  // MatrixClient.create generates a key for a missing pickle. Never call it on partial state.
  @Suppress("DEPRECATION")
  private fun validate() {
    val account = repositories.account.content.value.getValue(1L)
    check(account.userId.full == sender && account.deviceId == device)
    check(account.accessToken == null && account.refreshToken == null && account.baseUrl == null)
    val pickle = repositories.olm.content.value.getValue(1L)
    driver.olm.account.fromPickle(pickle, driver.key.pickleKey(account.olmPickleKey)).use { olm ->
      val ed = olm.ed25519Key.use { it.base64 }
      val dh = olm.curve25519Key.use { it.base64 }
      check(fingerprint == null || fingerprint == ed && curve == dh)
      store.verify(ed, dh)
      fingerprint = ed
      curve = dh
    }
  }
}
