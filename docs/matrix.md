# Matrix notifications

Canai posts to rooms on your HTTPS homeserver. Use a dedicated sender account.
Matrix normally suppresses push notifications for messages from your own account.
Canai sends ordinary `m.text` messages and never interprets chat or accepts commands.

## Prepare a sender

1. Create the account and invite it to each destination. Accept each invitation
   as the sender. Give it permission to post `m.room.message` in plain rooms
   and `m.room.encrypted` in encrypted rooms. Copy the internal room ID
   beginning with `!` from the room's advanced settings.
2. Obtain a **fresh, dedicated device session** using your homeserver's supported
   [login flow](https://spec.matrix.org/latest/client-server-api/#post_matrixclientv3login).
   Keep the returned full user ID, device ID and access token private. Choose
   a session suitable for unattended use. Never reuse a device already running
   encryption in another client. For an expiring session, provision a renewed
   token for the same device before expiry. Canai does not store an account
   password or refresh the token.
3. Use a Canai runtime directory (default `~/.canai`, or `CANAI_RUNTIME_DIR`)
   outside any checkout. Canai creates `notifications/matrix` for board sessions.
   If preparing it yourself, restrict it to the service account before adding
   files. Use mode 0700 for directories and
   0600 for credential files on Unix. On Windows restrict the directory ACL
   and inherited file permissions to the service account and administrators.
   Use a protected volume and encrypted backups. Never put credentials or
   private device state in Git, prompts, command arguments or logs.
4. Install Node.js 24 or newer on the service PATH. In that private directory,
   run `npm install --save-exact @matrix-org/matrix-sdk-crypto-nodejs@0.8.0`
   for encrypted rooms. Allow the SDK's installation step to fetch its native
   binary. Plain rooms need only Node.js.

## Manage a board session

Open **Board settings → Publishing & notifications → Manage Matrix sessions**. Give the
session a public name and enter the HTTPS homeserver URL, full sender ID,
device ID and token. Use a fresh device per board, including when a manual
device already exists. Use **Save session**. Canai generates a random store
passphrase. It keeps the profile and encryption state together under
`notifications/matrix/managed/board-<board>/<session UUID>/`. Protect and
back up this whole directory. The local profile includes the token and
passphrase in readable form. Access Canai over a trusted connection.

For encrypted delivery, verify recipient devices as described below. In
**Trusted fingerprints** enter one line per device, separating the full
user ID, device ID and unpadded Ed25519 fingerprint with spaces. For
deliberately unencrypted rooms enter each room ID in **Plain rooms** on
its own line. Both lists start empty.

Return to **Publishing & notifications**, choose **Matrix**, select the saved session
and enter the room ID. Reuse the session for other rooms. The rooms share
device keys, trust, synchronization and rate limits. Each destination keeps
its own subscriptions and reply history.

Select a session by name to replace the token for the same device. Blank
private fields retain their values. Supplying a list replaces that entire
list. Use the checkboxes to clear a list. Test the linked destinations
again after changes. To change devices, create a new session, then select
it and re-enter the room on each destination. To remove a session, first
unlink all destinations, then confirm deletion of local credentials and
encryption state. Retire the old device separately on the homeserver.

## Manual devices and app defaults

Existing manual devices and inherited destinations need no migration.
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
Verify each joined user's devices with their owner over an independent
trusted channel. Compare the device ID and full Ed25519 fingerprint shown
in their client's device details. Record the fingerprint without spaces
under that account and device in `trusted`. Include other active devices
of the sender. Retire unused devices. Canai checks its own device identity
automatically. For recipients checking the sender, compare its local
`state-CANAI/identity` fingerprint with that device's key through a trusted
channel. This setup uses local fingerprint checks and does not run interactive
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

The Java 21 application bundles a one-shot Node helper. The
[Matrix Rust SDK binding](https://matrix-org.github.io/matrix-rust-sdk-crypto-nodejs/)
handles device keys, sessions and encryption in its encrypted SQLite store.
This keeps native platform packaging optional for other providers. Each
send synchronizes key changes without fetching room timelines, checks the
joined devices and shares a fresh session before posting. Supported hosts
need the binding's native binary. Preserve the whole private device directory
and the sibling `notifications/deliveries` receipts across restarts.
Run a device in only one Canai instance.

Check **Problems → Notifications** after a failure. Verify the saved route,
token and posting rights. For trust errors, check newly joined accounts and
devices before updating the fingerprints. For missing keys, reconnect the
recipient devices and let them replenish one-time keys. If the store is
unavailable, restore the original state and passphrase. If identity is lost,
retire the old session and provision a fresh device ID. Do not reset the
store under an existing ID. Save the corrected destination and send a test.
Changing the device or room cancels pending work for the old route.

Temporary failures retry with the same transaction ID. A server rate limit
delays further attempts for that device. The retry uses the same event type
and [transaction scope](https://spec.matrix.org/latest/client-server-api/#transaction-identifiers).
A failed trust, key or encryption check stops delivery.

## Verification

Offline, run `node --test src/test/js/matrix.test.cjs`. To include the real
two-device SDK test, install the pinned package under `target/matrix`,
set `NODE_PATH` to the absolute `target/matrix/node_modules` directory and
`CANAI_TEST_MATRIX_SDK=1`. All homeserver responses are fixtures in this suite.

For the manual integration use a separate, non-production HTTPS homeserver,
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
