# Matrix notifications

Canai posts to rooms on your HTTPS homeserver. Use a dedicated sender account.
Matrix normally suppresses push notifications for messages from your own account.
Canai sends ordinary `m.text` messages and never interprets chat or accepts commands.

To check the [bundled JVM encryption driver](matrix-jvm.md) offline, run
`java -jar Canai-1.0-SNAPSHOT.jar --check-matrix-encryption` with your Canai JAR.
This checks local encryption only. Fresh senders use the bundled Trixnity
client and Vodozemac for device review and delivery. You can skip installation.
Senders with an existing Rust encryption store keep using the Node helper.
To switch, [reconnect with a fresh device](#operation-and-recovery).

## Install local dependencies for an existing Rust sender

Open **Board settings → Publishing & notifications**, choose **Matrix** as
the destination provider and select **Install with Codex** under **Local
dependencies**. You can do this before creating a sender or entering any
credentials. Leave the form open to follow progress, or choose Matrix on
another board to see the same installation. No account or homeserver is
needed. Installation never connects, sends messages or saves the form.

Canai checks for Node.js 24 or newer and a working npm. It reuses a
compatible pair or has Codex download a portable Node.js distribution with
npm. It leaves system installations and the service PATH unchanged.
Codex prepares `@matrix-org/matrix-sdk-crypto-nodejs@0.8.0` and the matching
native binary. Canai checks release hashes, extracts any verified Node.js
archive itself and runs the native loader before switching installations.
The private runtime keeps the selected executable across restarts. All boards
can use it immediately for device review and delivery.

## Prepare a sender

1. Create the account and invite it to each destination. Accept each invitation
   as the sender. Give it permission to post `m.room.message` in plain rooms
   and `m.room.encrypted` in encrypted rooms. Copy the internal room ID
   beginning with `!` from the room's advanced settings.
2. Use a Canai runtime directory (default `~/.canai`, or `CANAI_RUNTIME_DIR`)
   outside any checkout. Canai creates `notifications/matrix` for board sessions.
   If preparing it yourself, restrict it to the service account before adding
   files. Use mode 0700 for directories and
   0600 for credential files on Unix. On Windows restrict the directory ACL
   and inherited file permissions to the service account and administrators.
   Use a protected volume and encrypted backups. Never put credentials or
   private device state in Git, prompts, command arguments or logs.
3. For a private certificate authority, include its CA certificate in the
   trust store used by the Canai JVM (for example, set `-Djavax.net.ssl.trustStore`
   to a store containing all required trust anchors). For legacy Rust devices,
   also point the service's `NODE_EXTRA_CA_CERTS` at the trusted PEM bundle.
   Restart Canai. Use the certificate's hostname. Certificate checks stay on.

## Connect a board

Open **Board settings → Publishing & notifications**, name the destination
and choose **Matrix**. Select **New sender · password**. Enter the final HTTPS client API
base URL (for example `https://matrix.internal:8448/chat`), full sender ID,
password and internal room ID. Each path segment may contain letters, digits,
hyphens and underscores. Omit the `/_matrix/client/v3` suffix. Canai refuses
redirects. Use a trusted connection to Canai.

Select **Connect** to check sign-in, membership, posting rights and encryption
and save the destination with its subscriptions. Canai checks the server's
[login methods](https://spec.matrix.org/latest/client-server-api/#get_matrixclientv3login)
before sending a password. It requests a new dedicated device through
[Matrix login](https://spec.matrix.org/latest/client-server-api/#post_matrixclientv3login)
and keeps only the device session. If password login is unavailable, select
**Advanced access token** and enter the device ID and access token of a fresh,
dedicated session. Never reuse a device running encryption in another client.
Canai checks the sender and device against the server in both cases.

Canai reads state only for the specified room. It never joins rooms or posts
a message during setup. If the server denies state access, check the account's
room access and the server's read policy. For a missing room, check the
homeserver and internal ID. If the sender has not joined, accept the invitation
as that account. A failed check leaves existing destinations unchanged.
Canai attempts to sign out a newly created device if setup fails.

Leave delivery disabled until you've tested the room. For a plain room,
explicitly select **Allow unencrypted delivery to this room**. In an encrypted
room, [choose how to accept devices](#encrypted-delivery) and open
**Review devices** beside the saved destination.
Select **Send test** and refresh to check the delivery result.
Enable delivery and save when ready.

For another room, add a destination and select the same saved sender, initially
named after the first destination. Rooms share device keys, manually verified
fingerprints, synchronization and rate limits. Each destination keeps its own
device policy, subscriptions and reply history.

## Encrypted delivery

**Trust all devices in this room** is off by default for new and existing
destinations. In strict mode a single unverified recipient device blocks
the whole message. [Verify fingerprints](#verify-an-encrypted-room) first.

For routine notifications, select **Trust all devices in this room** under
**Encrypted delivery**. To change a saved destination, leave its sender
selected and the room and access fields blank. Toggle the checkbox and
choose **Save destination**. No reconnect is needed. The choice applies
only to that destination, including tests, subscriptions and replies, on
both the JVM client and the legacy Node helper. For an inherited app
destination, save a board override to change the policy on just one board.

When enabled, Canai includes all current and future joined members and
their valid devices automatically, including new devices on existing accounts.
**An unauthorized device added to a member’s account could receive these
notifications. Leave this off for sensitive alerts.** Messages stay
end-to-end encrypted. This option never grants permission to send plaintext.

Canai still checks sender identity, device signatures and saved fingerprints.
Missing or invalid keys, unavailable sessions and changed or missing verified
devices still block delivery. Automatic acceptance never changes the sender’s
saved fingerprints. Turn it off and save to require manual verification again
on the next send. Other destinations using that sender keep their own policies.

## Legacy installation requirements and recovery

Use a signed-in Codex CLI available to the Canai service with
[permission profiles and the network proxy](https://developers.openai.com/codex/permissions).
On Windows use a CLI and system supporting the
[MXC sandbox](https://developers.openai.com/codex/windows/).
Allow HTTPS downloads from nodejs.org, the npm registry, GitHub, its API
and release asset hosts. Keep the service temporary directory outside Git
and the Canai runtime. Portable installs use the system tar tool. The pinned
Node.js 24.24.0 archives cover Windows and macOS x64 and ARM64, Linux x64,
ARM64 and s390x, and Linux x64 with musl.

Codex uses an isolated workspace and the configured run timeout. It can
inspect tools and retry downloads there. It has no board connection or
access to Matrix credentials, device state or keys. Canai publishes
verified files and its Node.js selection together in
`notifications/matrix/sdk`. Managed Node.js distributions live in sibling
`node-<UUID>` directories. Preserve them when backing up the runtime.

If verification fails, Canai can ask Codex to try a correction once during
the same installation. A failed check leaves the previous installation
in place. Follow the operation-specific advice, then select **Install with
Codex** again. For manual setup with Node.js 24+ and npm
without Codex, run `npm install --save-exact @matrix-org/matrix-sdk-crypto-nodejs@0.8.0`
in the private `notifications/matrix` directory. Allow the postinstall step
to download its native binary. Existing manual installations in `node_modules`
remain usable when there is no Canai-managed `sdk` directory.

## Verify an encrypted room

Open **Review devices** and select **Refresh devices**. Canai checks the room
and queries device keys for joined accounts. On first use the SDK initializes
the encrypted store and publishes the sender's public keys. Refresh sends no
room message, shares no room key and grants no trust.
The page shows the last check, including the sender
account, device ID and Ed25519 fingerprint. Share these with recipients over
a separate trusted channel so they can check the sender.

For each joined account, compare the device ID and **entire fingerprint**
with the owner’s device details in their Matrix client. Meet in person or use
a known phone number. Never rely on a message in the room being verified.
Ignore spaces added by the client for readability.

- **Unverified** blocks strict delivery. After a match, check **I compared the full
  fingerprint** and choose **Verify fingerprint**. Canai checks the key again.
- **Automatically accepted** applies only to this destination. You can still
  compare and verify a fingerprint to save it for the sender.
- **Trusted · Manually verified** applies to that account, device ID and key
  across this sender’s rooms. **Remove trust** revokes the saved fingerprint.
  A valid device still present then blocks strict delivery and remains eligible
  for automatic acceptance.
- **Changed** shows the previous and current fingerprints. Confirm why it
  changed before verifying again. Prefer a fresh device ID for replacements.
- **Missing** means a trusted device disappeared or a joined account or
  device lacks usable keys. Confirm retirement before removing old trust.
  Ask active users to reconnect their clients, then refresh. For missing
  session keys, let the client replenish one-time keys and retry.

Check every recipient, including the sender’s other devices. Canai checks
the live list again on every encrypted send. Confirm recipients can read
the test before enabling subscriptions. No trust list or device file is
required for this workflow.

## Manage a board session

Use **Reconnect** on a saved destination to sign in again with a fresh device.
Re-enter the server, sender and room. This changes only that destination.
Other rooms keep their previous session. A failed sign-in or room check leaves
the saved destination intact. Canai does not refresh expiring tokens.

Open **Board settings → Publishing & notifications → Manage Matrix sessions**
to maintain credentials and trust or import a dedicated device before choosing
a room. To import, give the session a public name and enter the HTTPS homeserver
URL, full sender ID, device ID and token. Use a fresh device per board, including
when a manual device already exists. Select **Save session**.

Canai generates a random store passphrase. It keeps the profile and encryption
state under `notifications/matrix/managed/board-<board>/<session UUID>/`.
Protect and back up the whole directory. The local profile includes the
token and passphrase in readable form.

For optional bulk replacement, expand **Advanced fingerprint import**.
In **Trusted fingerprints** enter one line per verified device, separating
the full user ID, device ID and unpadded Ed25519 fingerprint with spaces.
In **Plain rooms** list each room allowed to receive unencrypted messages
on its own line. Both lists start empty when importing a device.
Return to **Publishing & notifications**, choose **Matrix**, select the saved
session and enter the room ID.

Select a session by name to replace the token for the same device. Blank
private fields retain their values. Supplying a list replaces that entire
list. Use the checkboxes to clear a list. Test the linked destinations
again after changes. To change devices, create a new session, then select
it and re-enter the room on each destination. To remove a session, first
unlink all destinations, then confirm deletion of local credentials and
encryption state. Retire the old device separately on the homeserver.

## Manual devices and app defaults

Existing manual devices and inherited destinations keep their settings.
To set up a manual device, create UTF-8 `device-CANAI.json` in
`notifications/matrix`, substituting the actual device ID
for `CANAI` in both the filename and content. Use letters, digits, underscores
or hyphens for that ID. Use a unique ID per account and homeserver in this
runtime. The server URL may include a port and path prefix. Omit a trailing
slash and any query, credentials or fragment.

```json
{
  "homeserver": "https://matrix.example.org",
  "sender": "@canai:example.org",
  "device": "CANAI",
  "accessToken": "<dedicated device access token>",
  "passphrase": "<long random secret from a password manager>",
  "trusted": {
    "@reader:example.org": {
      "READER": "<verified unpadded Ed25519 device fingerprint>"
    }
  },
  "plainRooms": ["!plain:example.org"]
}
```

For encrypted rooms, use a random store passphrase of at least 24 characters.
In strict mode, verify each joined user's devices with their owner over an independent
trusted channel. Compare the device ID and full Ed25519 fingerprint shown
in their client's device details. Record the fingerprint without spaces
under that account and device in `trusted`. Include other active devices
of the sender. Retire unused devices. Canai checks its own device identity
automatically. For recipients checking a manual sender, compare the
`identity` fingerprint in the private `state-CANAI/devices-<room hash>`
snapshot with that device's key over a trusted channel. Legacy senders
keep the fingerprint in `state-CANAI/identity`. Share only the fingerprint.
This setup uses local fingerprint checks and does not run interactive
emoji verification or cross-signing.

Only list rooms deliberately allowed to receive plaintext in `plainRooms`.
Omit this field for encrypted-only delivery. For plain rooms alone, omit
`passphrase` and `trusted`. Canai checks room state on each send. Once it
observes encryption for a room it refuses plaintext even if that room is
listed or encryption state later disappears.

## Configure delivery

Open **Board settings → Publishing & notifications** for one board or **App settings →
Notifications** for a shared default. Name the destination and choose **Matrix**.
Select a board session or use **Manual device file**. For manual access, enter
the matching homeserver, sender and device. Enter the room ID in either case.
Choose subscriptions. Use **Private alerts** only for private rooms because
they include the board name and workflow identifiers.
Save with delivery disabled, select **Send test**, refresh and check the result
and the recipient's client. Enable notifications and save. Leave manual access
fields blank to retain access. To change manual rooms, provide the full route again.
Each destination has its own subscriptions and article history.

Announcements include the published title, status, excerpt, permanent link
and a public screenshot link when available. Significant updates reply to
the original event. A confirmed missing or redacted original starts a new
conversation. Access errors keep delivery pending. Operational alerts and
tests always stand alone. In an encrypted room the homeserver sees the
encrypted event and [reply relation](https://spec.matrix.org/latest/client-server-api/#forming-relationships-between-events),
including the parent event ID. Message text and links stay encrypted.

## Operation and recovery

Back up the complete private `notifications/matrix` directory together with
`notifications/deliveries`. Stop Canai before copying or restoring files.
Keep the sibling identity receipts, room protection markers and device files
together. For a token change on the same device, update **Manage Matrix
sessions** or replace only `accessToken` in the manual file. Keep the
passphrase and device ID. This preserves subscriptions and reply history.

The [JVM client store](matrix-jvm.md#persistent-senders) cannot import an
encrypted Rust SDK device. Existing working senders continue with the
current helper. If a device needs replacing, keep the original profile,
trust records and store. Choose **Reconnect** on the existing destination
with a password or a fresh dedicated device ID and token. For manual access,
create a separate device file and edit the existing destination where it
was defined, including App settings for an inherited default. Check the
room and device policy, verify fingerprints in strict mode and send a test
before enabling delivery.
Repeat for each destination that needs the new sender. A device change
starts a new delivery route. Previous receipts remain on disk. Pending
transactions and reply parents stay bound to their original route.

For existing Rust stores, Canai retains a one-shot Node helper. The
[Matrix Rust SDK binding](https://matrix-org.github.io/matrix-rust-sdk-crypto-nodejs/)
handles device keys, sessions and encryption in its encrypted SQLite store.
This keeps native platform packaging optional for other providers. Each
send synchronizes key changes without fetching room timelines, checks the
joined devices and shares a fresh session before posting. Supported hosts
need the binding's native binary. Preserve the whole private device directory
and the sibling `notifications/deliveries` receipts across restarts.
Run a device in only one Canai instance.

Check **Problems → Notifications** after a failure. Follow the affected
destination's **Review devices** link and refresh. Verify the saved route,
token and posting rights. If the homeserver reports inconsistent encryption,
restore its room state before retrying. Plaintext permission cannot reverse
an encryption observation. For missing keys, reconnect the
recipient devices and let them replenish one-time keys. If the store is
unavailable, restore the original state and passphrase. If identity is lost,
retire the old session and provision a fresh device ID. Do not reset the
store under an existing ID. Save the corrected destination and send a test.
Changing the device or room cancels pending work for the old route.

Temporary failures retry with the same transaction ID. A server rate limit
delays further attempts for that device. The retry uses the same event type
and [transaction scope](https://spec.matrix.org/latest/client-server-api/#transaction-identifiers).
Keep the JVM client's private `notifications/matrix/transactions` directory in
your backup. Each receipt binds the attempt to the sender, device, room and
reply parent. It records the event type before the send and the event ID
after confirmation. Canai can then recover a reply even if the parent
disappears during a restart. A change in room encryption during an
unconfirmed send blocks a retry on a different endpoint. Check the original
room before sending a separate test. A failed trust, key or encryption check
stops delivery.

## Verification

Run `./mvnw '-Dtest=TrixnityLoginTest,MatrixConnectionsTest' test` for the
local HTTPS homeserver fixture and session checks. Run
`./mvnw -Pautomated-integration '-Dtest=MatrixRoomTest,MatrixDispatchTest,MatrixDeliveryTest,MatrixDeviceStorageTest' test`
for Trixnity device protection, delivery through inherited and managed routes,
reply recovery and independent decryption across restarts. See the
[packaged JVM scenario](matrix-jvm.md#live-delivery-and-restart) for an
automatically checked live recipient.
Run `node --test src/test/js/matrix*.test.cjs` for legacy device review and delivery.
To include the real
two-device SDK test, install the pinned package under `target/matrix`,
set `NODE_PATH` to the absolute `target/matrix/node_modules` directory and
`CANAI_TEST_MATRIX_SDK=1`. All homeserver responses are fixtures in this suite.
With the same package in place, run
`./mvnw -Pmanual-integration '-Dtest=MatrixSdkIT#promotesAndLoadsPinnedRuntimeWithoutChangingSessions' test`
to exercise release verification, replacement and session preservation in
a temporary runtime without connecting to a homeserver or invoking Codex.
To also test managed installation, put the unmodified archive for this
platform from [Node.js 24.24.0](https://nodejs.org/dist/v24.24.0/) in
`target/matrix` with its original name (ZIP on Windows, tar.gz elsewhere).
Run `./mvnw -Pmanual-integration '-Dtest=MatrixSdkIT' test`. This also
checks runtime selection after reopening and a rejected replacement.

For a live connection check, use a dedicated non-production HTTPS homeserver.
Sign in from Board settings, check that the server lists a new Canai device,
restart Canai and send a test to a plain room with explicit permission. Confirm
receipt in a second account. Add an encrypted room using the saved sender,
verify the recipient device and run the following integration check.

For manual inspection with your own client, leave `CANAI_MATRIX_TEST_READER_TOKEN`
unset. Use a separate, non-production HTTPS homeserver,
two test accounts, a private encrypted room and a fresh runtime prepared as
above. Keep the recipient signed in. Set `CANAI_MATRIX_TEST_RUNTIME`,
`CANAI_MATRIX_TEST_SERVER`, `CANAI_MATRIX_TEST_SENDER`, `CANAI_MATRIX_TEST_DEVICE`
and `CANAI_MATRIX_TEST_ROOM` to the runtime root and the four route fields.
For a managed session, set the runtime and room, then set `CANAI_MATRIX_TEST_BOARD`
and `CANAI_MATRIX_TEST_SESSION` to the board ID and session UUID in place of
the other three route fields.
Run `./mvnw -Pmanual-integration '-Dtest=MatrixIT#encryptedTestPublicationAndReply' test`
(use `.\mvnw.cmd` on Windows). The scenario sends real sample messages.
Check for exactly three readable events in the recipient account, with
the approval replying to the sample article. Inspect the raw events for
`m.room.encrypted` and absence of plaintext. Discard the test sessions
and private runtime when done.

Verified on 2026-12-20 with a disposable Synapse 1.167.1 homeserver behind
a local HTTPS endpoint. A separate recipient device decrypted the test,
article and approval. The approval referenced the original article. Reopening
the sender and retrying the article transaction returned the same event ID.
The room contained exactly three encrypted messages. A separate plain
room received ordinary text from a device without encryption settings.
The sender detected a redacted original and reported missing membership
when attempting to access the other room.
