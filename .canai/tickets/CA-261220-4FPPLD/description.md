Implement persistent Trixnity client and encryption storage using Canai’s existing private runtime and board-scoped Matrix session model. Preserve the separation between credentials, device state, destination settings and notification delivery receipts.

Keep one persistent identity per sender device. Rooms using the same sender must share the appropriate encryption state, synchronization state, trust decisions and rate limits. Maintain exclusive device access during refresh, delivery and session mutations. Preserve existing storage ownership and filesystem protection checks.

Support managed board sessions, manually configured devices and inherited application destinations. Retain destination identifiers, subscriptions, reply history, plaintext permissions and permanent encryption observations.

Determine whether existing encrypted device state can be imported into Trixnity using supported mechanisms. Compatibility with the current Rust SDK database has not been established. If safe import is unavailable, preserve the original state and provide an actionable reconnect flow using a fresh device. Never silently regenerate keys under an existing device identity or discard working credentials, trust records or delivery history.

Keep persistent secrets and encryption state outside repositories and ticket history. Use existing persistence conventions for Canai-owned metadata.