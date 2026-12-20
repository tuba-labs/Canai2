package org.tubalabs.canai.integration.notification.matrix.trixnity

import de.connect2x.trixnity.api.client.MatrixApiClient
import de.connect2x.trixnity.core.model.events.m.room.EncryptedFile
import de.connect2x.trixnity.core.model.events.m.room.ImageInfo
import de.connect2x.trixnity.core.model.events.m.room.RoomMessageEventContent.FileBased.Image
import de.connect2x.trixnity.core.model.events.m.room.RoomMessageEventContent.TextBased.Text
import de.connect2x.trixnity.crypto.core.SecureRandom
import de.connect2x.trixnity.crypto.core.encryptAes256Ctr
import de.connect2x.trixnity.crypto.core.sha256
import de.connect2x.trixnity.utils.encodeUnpaddedBase64
import de.connect2x.trixnity.utils.toByteArray
import de.connect2x.trixnity.utils.toByteArrayFlow
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import org.tubalabs.canai.integration.notification.matrix.session.MatrixDeviceProfile

/** Upload only after room checks. In encrypted rooms the key travels inside the Megolm event. */
internal class RoomImage(private val profile: MatrixDeviceProfile, private val png: ByteArray) {
  suspend fun upload(api: MatrixApiClient, caption: Text, encrypted: Boolean): Image {
    val info = ImageInfo(mimeType = "image/png", size = png.size.toLong())
    val image = Image(caption.body, fileName = "screenshots.png", info = info,
      relatesTo = caption.relatesTo)
    if (!encrypted) {
      if (!profile.plainAllowed()) reject("ROOM")
      return image.copy(url = post(api, png, ContentType.Image.PNG))
    }
    val key = SecureRandom.nextBytes(32)
    val iv = SecureRandom.nextBytes(8) + ByteArray(8)
    val stream = png.toByteArrayFlow().encryptAes256Ctr(key = key, initialisationVector = iv).sha256()
    val bytes = stream.toByteArray()
    val url = post(api, bytes, ContentType.Application.OctetStream)
    val jwk = EncryptedFile.JWK(key.encodeUnpaddedBase64().replace('+', '-').replace('/', '_'))
    return image.copy(file = EncryptedFile(url, jwk, iv.encodeUnpaddedBase64(),
      mapOf("sha256" to checkNotNull(stream.hash.value))))
  }

  private suspend fun post(api: MatrixApiClient, bytes: ByteArray, type: ContentType): String {
    val response = api.baseClient.post("/_matrix/media/v3/upload") {
      bearerAuth(profile.accessToken())
      contentType(type)
      setBody(bytes)
    }
    val result = api.json.parseToJsonElement(response.checkedBody("REJECTED")) as? JsonObject
      ?: reject("REJECTED")
    val uri = result["content_uri"] as? JsonPrimitive ?: reject("REJECTED")
    if (!uri.isString || "errcode" in result || profile.containsSecret(uri.content)
      || !uri.content.matches(Regex("mxc://[A-Za-z0-9.:\\[\\]-]{1,255}/[A-Za-z0-9_-]{1,1024}"))
    ) reject("REJECTED")
    return uri.content
  }
}
