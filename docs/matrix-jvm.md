# Matrix JVM encryption verification

Run the check with Java 21 under the service account, using the same JVM and
temporary directory as Canai. Substitute the installed JAR name as needed.

```shell
java -jar Canai-1.0-SNAPSHOT.jar --check-matrix-encryption
```

Exit 0 and “Vodozemac Megolm round trip passed” confirm local encryption and
decryption. The check exits before Spring starts. It requires no account, network
access, Node.js, package manager, agent or separately installed Matrix library.
It does not test a homeserver, change a device or switch the existing
[notification workflow](matrix.md) to a different client.

On exit 1, check the package and JVM architecture. The driver extracts its
library into the JVM temporary directory. If necessary, put
`-Djava.io.tmpdir=/private/writable/directory` before `-jar`. Use a directory
private to the service account that allows native code to load. Retry in a new
JVM. Windows can retain temporary DLLs after the JVM exits. Normal Canai
startup does not initialize the driver.

## Persistent senders

The JVM adapter's `TrixnityDevices.use` opens one bot for a managed or manual
destination, including an inherited manual destination. Use the client only
inside the callback. The device lock covers opening, the operation, pending
store transactions and client shutdown. Fresh senders use Trixnity for review
and notification delivery. Existing Rust stores stay on the Node helper.
Neither implementation opens the other's encryption store.

The profile remains the source of the token, passphrase, trust decisions
and plain room permissions. Under `notifications/matrix`, the JVM client
keeps a device binding beside the profile and two alternating encrypted
checkpoints in `state-<device>`. Each checkpoint includes the Trixnity
account, sync cursor, Olm keys and sessions, Megolm sessions, replay
indices and cached device keys. Authentication, media, timelines and
outgoing messages are excluded. The private `identities` directory binds
each sender to its owning profile, both public keys and the last committed
checkpoint. A failed integrity check stops the operation. Never substitute
the other checkpoint or recreate missing files by hand.

The [Rust Node binding](https://matrix-org.github.io/matrix-rust-sdk-crypto-nodejs/classes/OlmMachine.html)
exports room keys and cross-signing secrets. Neither provides the original
Olm device account with its active sessions and sync position. No supported
import of the Rust SQLite database was found in the
[Trixnity 5.13.0 client](https://repo.maven.apache.org/maven2/de/connect2x/trixnity/trixnity-client-jvm/5.13.0/).
Keep the original files and follow the [reconnect steps](matrix.md#operation-and-recovery)
when changing clients.

For an offline restart check run
`./mvnw -Pautomated-integration '-Dtest=MatrixDeviceStorageTest' test`.
It uses a fixture homeserver with the bundled client and native driver.

## Recipient checks and rotation

Refresh reads the destination's state and queries the joined accounts' device
maps. Trixnity verifies each signed device against its own Ed25519 key.
Only an explicit matching account, device ID and fingerprint permits delivery.
The sender's other devices go through the same checks. No timeline sync runs.

For each notification, Canai supplies the live device map to Trixnity's
Olm and Megolm services. It retains Olm sessions across restarts and
[rotates the outbound Megolm session](https://spec.matrix.org/latest/client-server-api/#sending-encrypted-events)
for every send, including retries. This prevents a previously included device
from reading later notifications after removal. The outbound bot has no use
for inbound copies of its own notification keys.

Trixnity can omit devices without usable sessions. Canai holds the SDK's key
messages until every target has one addressed to its current Curve25519 key.
It queries membership and device keys again before sharing and before posting.
A mismatch aborts the send. Review devices shows missing sessions after a
failed claim. Refresh and retry after the recipient replenishes keys.

Encryption observations also leave a private receipt scoped to the homeserver
and room. This protects other senders with earlier plaintext permission.
Plain delivery requires explicit permission, no encryption receipt and a
separate state-key request returning Matrix `M_NOT_FOUND`.

## Distribution and scope

The Java adapter loads Trixnity's bot modules and Vodozemac driver in a local
Koin instance. It resolves the driver without logging in or starting sync,
creates a Megolm group session and a matching inbound session, and checks a
fixed message. It closes the message, sessions, session key and Koin instance.
Only a predefined diagnostic crosses the adapter on failure.

The [client](https://repo.maven.apache.org/maven2/de/connect2x/trixnity/trixnity-client-jvm/5.13.0/)
and [Vodozemac module](https://repo.maven.apache.org/maven2/de/connect2x/trixnity/trixnity-client-cryptodriver-vodozemac-jvm/5.13.0/)
use Trixnity 5.13.0. Spring Boot stays at 3.5.16. Its Kotlin, coroutines and
serialization BOM properties select 2.3.21, 1.11.0 and 1.11.0 respectively
to match the published JVM dependencies. Ktor's Java engine matches Ktor 3.5.2.

## Native inventory and results

Inspected the [published JVM binaries](https://repo.maven.apache.org/maven2/de/connect2x/trixnity/trixnity-vodozemac-binaries-jvm/5.13.0/)
inside the repackaged application on 2026-12-20. Paths below are relative to
`BOOT-INF/lib/trixnity-vodozemac-binaries-jvm-5.13.0.jar`. Architectures come
from the native file headers. Only rows marked passed have runtime evidence.

| JVM platform | Native resource | Bytes | Result |
| --- | --- | ---: | --- |
| Windows x64 | `natives/win32-x86-64/vodozemac.dll` | 1517483 | Passed, Windows build 26300, Temurin 21.0.13 |
| Linux x64 | `natives/linux-x86-64/libvodozemac.so` | 1592176 | Passed, Azure Linux 3.0 on WSL2, glibc 2.38, Temurin 21.0.13.1 |
| Linux ARM64 | `natives/linux-aarch64/libvodozemac.so` | 1457584 | ELF inspected, untested |
| macOS x64 | `natives/darwin-x86-64/libvodozemac.dylib` | 1515536 | Mach-O inspected, untested |
| macOS ARM64 | `natives/darwin-aarch64/libvodozemac.dylib` | 1330448 | Mach-O inspected, untested |

No native payload for Windows ARM64, 32-bit JVMs or other architectures.
Both Linux binaries reference `libc.so.6`, `libgcc_s.so.1` and GLIBC symbols
through 2.34. Older glibc and musl-only hosts lack the required ABI.
Other Linux distributions and macOS library loading remain unverified.

Both x64 checks used the same application JAR with a fresh home, a fresh
temporary directory, an empty library search directory and only Java on PATH.
JVM library logs confirmed loads from the temporary directory on both hosts.
The SHA-256 of the nested binaries JAR matched the Maven artifact
(`df3034cc5867ce01409acc81f831331f176f64a8716a86021b4e9460b551c766`).

On Windows, removing the binaries JAR from a disposable copy produced exit 1
and only the recovery advice. Starting that copy normally with an isolated
runtime and the ticket engine disabled returned HTTP 200 at `/` on loopback.

## Reproduce

Build with `./mvnw verify` (Windows `.\mvnw.cmd verify`). Check
`./mvnw dependency:tree -Dscope=runtime` for the versions above. Inspect the
nested archive from the build directory with the JDK's `jar` command.

```shell
jar xf Canai-1.0-SNAPSHOT.jar BOOT-INF/lib/trixnity-vodozemac-binaries-jvm-5.13.0.jar
jar tvf BOOT-INF/lib/trixnity-vodozemac-binaries-jvm-5.13.0.jar
```

Copy just the application JAR to a fresh directory with an empty home and
temporary directory and only Java on PATH. Run the check with
`-Xlog:library=info` before `-jar` to confirm a loaded Vodozemac DLL or shared
object from the temporary directory. Keep JVM trace output private because
it includes filesystem paths.
