package org.tubalabs.canai.integration.notification.matrix.trixnity

/** Private, exclusively held by one Matrix operation, including asynchronous client shutdown. */
interface TrixnityStore {
  fun load(): ByteArray?
  fun verify(signing: String, identity: String)
  fun commit(data: ByteArray, signing: String, identity: String)
  fun rateLimit(until: Long)
}
