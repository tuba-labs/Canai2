package org.tubalabs.canai.integration.notification.matrix.trixnity

/** Only a definitive refusal can release a first attempt's transaction binding. */
sealed class RequestDeclined : RuntimeException()

class DeviceTokenRejected : RequestDeclined()

class RateLimited(val until: Long) : RequestDeclined()

internal class Refused(val status: Int, val missing: Boolean) : RequestDeclined()
