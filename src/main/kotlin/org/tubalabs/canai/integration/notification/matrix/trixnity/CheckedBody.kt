package org.tubalabs.canai.integration.notification.matrix.trixnity

import com.fasterxml.jackson.core.JsonFactory
import com.fasterxml.jackson.core.JsonParser
import com.fasterxml.jackson.core.JsonProcessingException
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText

private val strict = JsonFactory().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)

/** Reject ambiguous state and device maps before Kotlin's JSON object decoder collapses keys. */
internal suspend fun HttpResponse.checkedBody(failure: String): String {
  val raw = bodyAsText()
  try {
    strict.createParser(raw).use { parser ->
      parser.nextToken() ?: reject(failure)
      parser.skipChildren()
      if (parser.nextToken() != null) reject(failure)
    }
  } catch (_: JsonProcessingException) {
    reject(failure)
  }
  return raw
}
