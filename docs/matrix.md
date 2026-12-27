# Matrix notifications

Canai posts to rooms on your HTTPS homeserver. Use a dedicated sender account.
Matrix normally suppresses push notifications for messages from your own account.
Canai sends ordinary `m.text` messages and never interprets chat or accepts commands.

Canai includes Trixnity and its Vodozemac encryption driver. To check
encryption locally without connecting to a server,
run `java -jar Canai-1.0-SNAPSHOT.jar --check-matrix-encryption` with your
Canai JAR. See [driver verification](matrix-jvm.md) for platform support.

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
   to a store containing all required trust anchors).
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

## Share a sender with one room on another board

A server administrator can let a second board send to one room through an
existing managed session. The owner keeps the token, device keys and device
trust controls. Both boards use the same device lock and encryption store.
The receiving board controls its subscriptions, delivery switch and room
policy. Choose a room the sender has already joined and can post to.

Start with a disabled, board-specific Matrix destination with empty
`access.address` and `access.credential`. In the private runtime, open
`notifications/destinations/boards/<recipient>/<destination-id>.yml`.
Use its board, destination ID and route UUID in a separate file named
`matrix-shares/<destination-id>.yml` under that same board directory.
Use the owner's managed session UUID and the intended room's internal ID.
Keep this file private and outside Git.

```yaml
board: "recipient"
destination: "9b58f09a-cefa-4f04-8b71-77dad69a5c46"
route: "9e02190e-fef5-415c-941a-d3927ee54911"
sender:
  board: "owner"
  session: "86a80b06-4ab4-4a52-9ca2-dfe8e81382d8"
  room: "!news:example.org"
```

Reopen **Publishing & notifications** and check **Shared from owner**.
The sender and room are fixed in the editor. Removing the share file revokes
access for subsequent deliveries. Changing the room or session cancels
pending deliveries for the old route. Recreating a destination requires a
new grant because its route changes. Disable delivery before revoking the
share. A send already in progress can finish.

## Encrypted delivery

**Trust all devices in this room** is off by default for new and existing
destinations. In strict mode a single unverified recipient device blocks
the whole message. [Verify fingerprints](#verify-an-encrypted-room) first.

For routine notifications, select **Trust all devices in this room** under
**Encrypted delivery**. To change a saved destination, leave its sender
selected and the room and access fields blank. Toggle the checkbox and
choose **Save destination**. No reconnect is needed. The choice applies
only to that destination, including tests, subscriptions and replies.
For an inherited app destination, save a board override to change the
policy on just one board.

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

## Verify an encrypted room

Open **Review devices** and select **Refresh devices**. Canai checks the room
and queries device keys for joined accounts. On first use Trixnity initializes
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
snapshot with that device's key over a trusted channel. Share only the fingerprint.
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

The first announcement for an article in a destination is one message with
the title, status, public report, article link and any available YouTube link.
Very long reports are shortened to 6,000 characters. Screenshots appear
together in one image with the announcement as its caption. If the preview
is unavailable or the room refuses media, the message includes links to
the originals. In encrypted rooms Canai encrypts the image before upload.

Significant updates reply to the original event. Open the reply to an update
for its report and article link. A confirmed missing or redacted original
starts a new conversation with a complete announcement. Access errors keep
delivery pending. Operational alerts and tests always stand alone.
In an encrypted room the homeserver sees the
encrypted event and [reply relation](https://spec.matrix.org/latest/client-server-api/#forming-relationships-between-events),
including the parent event ID. Message text and links stay encrypted.

## Operation and recovery

Run each device in only one Canai instance.
Back up the complete private `notifications/matrix` directory together with
`notifications/deliveries`. Stop Canai before copying or restoring files.
Keep the sibling identity receipts, room protection markers and device files
together. For a token change on the same device, update **Manage Matrix
sessions** or replace only `accessToken` in the manual file. Keep the
passphrase and device ID. This preserves subscriptions and reply history.

Canai opens only its [Trixnity device store](matrix-jvm.md#persistent-senders).
If it finds an incompatible or incomplete device identity, it stops before
sending or creating new keys. Keep the original profile, trust records and
store intact. Restore a matching backup if available. For an incompatible
store or a device you cannot recover, choose **Reconnect** on the existing
destination. Use a password or a fresh device ID and token. For manual access,
create a separate device file and edit the existing destination where it
was defined, including App settings for an inherited default. Check the
room and device policy, verify fingerprints in strict mode and send a test
before enabling delivery.
Repeat for each destination that needs the new sender. A device change
starts a new delivery route. Previous receipts remain on disk. Pending
transactions and reply parents stay bound to their original route.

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
