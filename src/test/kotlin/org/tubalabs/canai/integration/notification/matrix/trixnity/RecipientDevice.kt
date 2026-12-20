package org.tubalabs.canai.integration.notification.matrix.trixnity

import de.connect2x.trixnity.client.CryptoDriverModule
import de.connect2x.trixnity.client.cryptodriver.vodozemac.vodozemac
import de.connect2x.trixnity.core.serialization.canonicalJsonString
import de.connect2x.trixnity.crypto.driver.CryptoDriver
import de.connect2x.trixnity.crypto.driver.olm.Session
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.koin.dsl.koinApplication

/** A separate Vodozemac account. Its only inputs from Canai are the two wire events. */
class RecipientDevice(val user: String, val id: String) : AutoCloseable {
  private val module = runBlocking { CryptoDriverModule.vodozemac().create() }
  private val application = koinApplication { modules(module) }
  private val driver = application.koin.get<CryptoDriver>()
  private val account = driver.olm.account()
  private var session: Session? = null
  val fingerprint = account.ed25519Key.use { it.base64 }
  val curve = account.curve25519Key.use { it.base64 }
  val keys = signed("""
    {"user_id":"$user","device_id":"$id",
    "algorithms":["m.olm.v1.curve25519-aes-sha2","m.megolm.v1.aes-sha2"],
    "keys":{"ed25519:$id":"$fingerprint","curve25519:$id":"$curve"}}
  """.trimIndent())

  fun claim(): String {
    val result = account.generateOneTimeKeys(1)
    result.created.forEach { it.close() }
    result.removed.forEach { it.close() }
    val key = account.oneTimeKeys.values.single().use { it.base64 }
    account.markKeysAsPublished()
    return signed("""{"key":"$key"}""")
  }

  private fun signed(raw: String): String {
    val json = canonicalJsonString(Json.parseToJsonElement(raw))
    val signature = account.sign(json).use { it.base64 }
    return json.dropLast(1) + ""","signatures":{"$user":{"ed25519:$id":"$signature"}}}"""
  }

  fun decrypt(share: String, post: String): String {
    val message = Json.parseToJsonElement(share).jsonObject.getValue("messages").jsonObject
      .getValue(user).jsonObject.getValue(id).jsonObject
    return decryptPost(roomKey(message), Json.parseToJsonElement(post).jsonObject)
  }

  internal fun roomKey(message: JsonObject): JsonObject {
    val cipher = message.getValue("ciphertext").jsonObject.getValue(curve).jsonObject
    val payload = driver.olm.message.preKey(cipher.text("body")).use { key ->
      session?.decrypt(key) ?: driver.key.curve25519PublicKey(message.text("sender_key")).use {
        val result = account.createInboundSession(key, it)
        session = result.session
        result.plaintext
      }
    }
    val event = Json.parseToJsonElement(payload).jsonObject
    check(event.text("type") == "m.room_key" && event.text("recipient") == user)
    return event.getValue("content").jsonObject
  }

  internal fun decryptPost(content: JsonObject, encrypted: JsonObject): String {
    check(encrypted.text("algorithm") == "m.megolm.v1.aes-sha2")
    return driver.megolm.sessionKey(content.text("session_key")).use { key ->
      driver.megolm.inboundGroupSession(key).use { inbound ->
        check(inbound.sessionId == encrypted.text("session_id"))
        check(inbound.sessionId == content.text("session_id"))
        driver.megolm.message(encrypted.text("ciphertext")).use { inbound.decrypt(it).plaintext }
      }
    }
  }

  private fun JsonObject.text(key: String) = getValue(key).jsonPrimitive.content

  override fun close() {
    session?.close()
    account.close()
    application.close()
  }
}
