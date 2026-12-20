Implement the Java-facing Matrix connection operations through Trixnity, preserving the existing MatrixLogin, MatrixConnections and destination settings contracts where practical.

Support password sign-in with a dedicated device, advanced device access tokens, saved sender reuse, token replacement and reconnect. Preserve custom HTTPS homeservers, ports and path prefixes, private certificate authority support and redirect rejection. Use the JVM trust configuration for private certificates and retain hostname verification.

Check the authenticated sender and device, the specified internal room ID, joined membership, event-specific posting rights and room encryption state. Connecting must work for an account that only has access to the selected room. Do not enumerate unrelated rooms, join rooms automatically or send a test message as part of connection validation.

Preserve explicit consent for unencrypted delivery and refuse an encryption downgrade. Keep failed connection attempts from replacing working destinations. Retire a newly created password-login device when its validation fails without invalidating imported or previously saved sessions.

Keep credentials private and translate server failures into meaningful, safe feedback. In particular, distinguish a denied room-state request, an unknown room and a sender that has not joined, since the existing generic invitation advice makes these failures difficult to diagnose.