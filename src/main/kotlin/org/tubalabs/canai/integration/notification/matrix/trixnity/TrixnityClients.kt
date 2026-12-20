package org.tubalabs.canai.integration.notification.matrix.trixnity

import de.connect2x.trixnity.client.CryptoDriverModule
import de.connect2x.trixnity.client.MatrixClient
import de.connect2x.trixnity.client.MediaStoreModule
import de.connect2x.trixnity.client.RepositoriesModule
import de.connect2x.trixnity.client.create
import de.connect2x.trixnity.client.createTrixnityBotModuleFactories
import de.connect2x.trixnity.client.cryptodriver.vodozemac.vodozemac
import de.connect2x.trixnity.client.media.inMemory
import de.connect2x.trixnity.client.server.createServerModule
import de.connect2x.trixnity.client.store.Authentication
import de.connect2x.trixnity.client.store.repository.AuthenticationRepository
import de.connect2x.trixnity.client.store.repository.InMemoryAuthenticationRepository
import de.connect2x.trixnity.clientserverapi.client.ClassicMatrixClientAuthProviderData
import de.connect2x.trixnity.clientserverapi.model.user.Filters
import de.connect2x.trixnity.crypto.driver.CryptoDriver
import io.ktor.client.engine.HttpClientEngine
import io.ktor.http.Url
import java.util.function.Function
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import org.koin.dsl.koinApplication
import org.springframework.stereotype.Component

/** Keep the SDK and its background jobs within the device lock. No automatic sync. */
@Component
class TrixnityClients @JvmOverloads constructor(internal val engine: HttpClientEngine? = null) {
  fun <T> use(
    store: TrixnityStore, server: String, sender: String, device: String, token: String,
    operation: Function<MatrixClient, T>
  ): T = blocking {
    open(store, server, sender, device, token) { operation.apply(it) }
  }

  internal fun <T> blocking(operation: suspend () -> T): T {
    // runBlocking can return on interruption while child jobs are still unwinding.
    val lifetime = Job()
    try {
      return runBlocking(Dispatchers.IO + lifetime) { operation() }
    } finally {
      lifetime.cancel()
      var interrupted = false
      while (!lifetime.isCompleted) {
        try {
          runBlocking { lifetime.join() }
        } catch (_: InterruptedException) {
          interrupted = true
        }
      }
      if (interrupted) Thread.currentThread().interrupt()
    }
  }

  internal suspend fun <T> open(
    store: TrixnityStore, server: String, sender: String, device: String, token: String,
    operation: suspend (MatrixClient) -> T
  ): T {
    val module = CryptoDriverModule.vodozemac().create()
    val driver = koinApplication { modules(module) }
    try {
      val transactions = BotTransactions(sender, device, driver.koin.get<CryptoDriver>(), store)
      val remote = DeviceCheck(engine, store::rateLimit)
      val auth = ClassicMatrixClientAuthProviderData(Url("$server/"), token, null, null)
      remote.verify(server, sender, device, token, transactions.fingerprint, transactions.curve)
      val repositories = RepositoriesModule {
        transactions.repositories.module(transactions).apply {
          // Authentication always comes from the current profile, never the SDK checkpoint.
          single<AuthenticationRepository> {
            InMemoryAuthenticationRepository().apply {
              content.value = mapOf(1L to Authentication("classic", Json.encodeToString(auth), null))
            }
          }
        }
      }
      val client = MatrixClient.create(
        repositories, MediaStoreModule.inMemory(), CryptoDriverModule.vodozemac(),
        authProviderData = auth, coroutineContext = kotlin.coroutines.coroutineContext
      ) {
        httpClientEngine = engine
        httpClientConfig = remote.configure
        // The media/capability poller is unrelated to device management or outbound text.
        modulesFactories = createTrixnityBotModuleFactories() - ::createServerModule
        defaultKeyBackupEnabled = false
        autoJoinUpgradedRooms = false
        syncFilter = Filters(room = Filters.RoomFilter(rooms = emptySet()))
        syncOnceFilter = syncFilter
      }.getOrThrow()
      try {
        check(client.userId.full == sender && client.deviceId == device)
        check(client.signingKey.value.value == transactions.fingerprint)
        check(client.identityKey.value.value == transactions.curve)
        return operation(client)
      } finally {
        withContext(NonCancellable) { client.closeSuspending() }
      }
    } finally {
      driver.close()
    }
  }
}
