## Purpose

Provide a complete sign-in and destination configuration experience for our private Matrix server. Users should be able to configure their sender account and room entirely through the board UI without creating a device configuration file or manually obtaining credentials when password login is supported.

## Connection settings

Under Board settings → Notifications → Matrix, provide an HTTPS homeserver URL, full Matrix sender ID, masked password, room ID and Connect action. Support private hostnames, custom ports, supported path prefixes and trusted private certificate authorities. Preserve TLS certificate validation and never silently redirect credentials to a different server.

Discover the homeserver's supported authentication methods. Use the [Matrix login API](https://spec.matrix.org/latest/client-server-api/#post_matrixclientv3login) to establish a dedicated device session when password authentication is available. Use the password only for authentication and discard it immediately. Persist the resulting session privately outside Git.

Offer an advanced access-token and device-ID option for servers where password authentication is unavailable. Validate that the session belongs to the expected sender and device. Explain unsupported authentication methods and expired sessions with a clear reconnect action.

Allow users to select an existing managed sender on the same board, configure multiple rooms and replace credentials. Generate the encryption store passphrase automatically. Detect room membership, posting permission and encryption state. Require explicit permission for delivery to an unencrypted room.

Show connection status, room status, Send test and actionable errors. Maintain the existing dedicated-sender recommendation and explain how to invite the sender. A failed connection attempt must preserve the previous working configuration.

Keep app-level and manually configured destinations working. Hosting a Matrix server, incoming commands and general-purpose chat are excluded. The existing Node.js and encryption SDK runtime requirements remain, with clear setup diagnostics.