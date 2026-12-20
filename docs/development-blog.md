# Development blog

In **Board settings → Development blog**, enable **Publish on GitHub Pages** for
a registered GitHub project. Both checkboxes default to off. The registration
stores these choices locally, bound to the repository URL. A cloned source
checkout cannot enable public publishing.

Reserve `gh-pages` for this blog. The configured Git identity needs permission
to create and update that branch. Canai creates an independent history on first
publication. In the repository's Pages settings, select branch deployment from
the root of `gh-pages`. Canai leaves host configuration to the repository owner.
Events use the default GitHub Pages URL. Custom domains are outside this version.

## What becomes public

Verified changes enter the blog at manual testing. Each ticket keeps its URL
and original publication date. Posts include the ticket ID, title, public
implementation report, supplied screenshots and active test goals. Treat
those fields and the visible pixels of screenshots as public before enabling
publication. Canai excludes ticket descriptions, prompts, tester identities,
comments, feedback attachments and the implementation summary. It cannot
identify confidential information someone includes in a public field.

The optional details page shows priority, creation date, status and measured
agent times. Each article keeps its first publication choice through
corrections and retests.

The latest goal results are expanded. Open an earlier dated update to review
the previous results. Missing responses and responses for outdated goal text
count as **Not tested**. A failed goal shows **Rejected**. All active goals
must pass for **Approved**. Ready for history and archival are separate
updates. A confirmed revert shows **Withdrawn** and the replacement ticket ID
if supplied when requesting the revert. Canai never creates a replacement.

## Delivery and recovery

Canai records changes locally while publishing is enabled. Every five seconds
a background task checks for new work. It combines closely spaced changes in
one push and retains their separate dated entries. Publication uses saved
implementation replies and testing evidence without new model requests.
Legacy implementations without a report have no article.

Turning publishing off stops capture and delivery. Existing pages and public
Git history remain available. Turning it back on resumes queued deliveries.
There is no automatic backfill of work completed while disabled.

Keep the registration's `blog-settings.yml` and `.blog-*` directory with the
runtime backup. They contain publication choices, dated evidence, delivery
receipts and the isolated site repository. After a delivery failure, check the
application log, repository access and branch state. Delivery retries after
one minute. An unexpected remote head stops publication until the local
publishing history and remote are reconciled. Preserve both histories.
A confirmed branch update emits a Spring `ReportPublished` event. The hosting
service may still be building the site when that event arrives.

## Notifications

Open **Board settings → Notifications**. Name a destination and choose
**Discord** or **Slack** for a channel, or **Matrix** for a room (see
[Matrix setup](matrix.md)). Enter the connection details below the provider.
Switching providers clears unsaved access details. Choose subscriptions for
this destination and save. New board destinations apply only to this board.

Use **Send test** on the saved destination and refresh to check the result.
Tests work while delivery is disabled. **Simulation** acknowledges messages
locally for offline testing. When ready, select the destination name, check
**Enable notifications** and save.

To share a destination across boards, create it in **App settings → Notifications**.
Select an inherited app default on a board and choose **Save board override**
to give that board its own copy, including access settings. **Restore app default**
removes the copy and resumes inheritance.

First publication, approval, rejection, resubmission and confirmed withdrawal
are separate subscriptions. Each announcement uses the public article title,
status, a short excerpt, permanent link and first screenshot when available.
Canai waits until Pages serves the announced revision or a newer one. Updates
can reply to the original announcement. A confirmed missing original makes
the next message the new conversation parent.

### Private alerts

Use a private destination for operational updates. Under **Private alerts**,
choose any combination of interview questions, manual testing, execution
failures, ticket closures, investigation answers, new board problems and
stage hook failures. Leave the public blog options unchecked for a private
alerts channel. Canai sends standalone messages while the browser is closed.
Browser notification and sound preferences stay separate.

Enter an optional **Canai URL** that recipients can reach, such as
`https://canai.example.org`. Use a base address without credentials, query
parameters or a fragment. Messages include the board name, relevant reference,
event and optional link. Open Canai for questions, answers and diagnostics.

Only new workflow changes trigger alerts. Each interview round and manual
test iteration has its own alert. Editing an answer or retrying delivery
doesn't start a new round. Execution failures and invalid replies share one
subscription. Ticket closures distinguish completion, cancellation,
withdrawal and other outcomes. Investigations announce completed chat
answers only. Stopped or failed runs, compaction and ticket suggestions
stay silent.

Canai records existing board problems silently when you enable alerts and
checks again every minute. If it can't read tickets or knowledge links, it
keeps their previous state until a successful check. A problem can trigger
another alert after a check confirms resolution. Delivery problems stay on
the **Problems** page to avoid sending alerts about failed alerts.

Keep the runtime `notifications` directory private and outside Git. Its
`destinations` files include unencrypted addresses and credentials. Blank
fields keep the saved values. Changing provider clears both values. The
`deliveries` directory keeps independent receipts and retry state. The
`problems` directory tracks current occurrences per board and destination.
Preserve both across restarts. Removing a destination, changing its address or disabling
a subscription prevents pending messages from going to an unintended recipient.

Check **Problems → Notifications** for persistent failures. Correct the
credential and save to retry an unavailable destination. Temporary failures
retry with increasing delays up to 15 minutes. For an uncertain result Canai
checks with the provider before resending. If the provider cannot confirm the
outcome or guarantee idempotency, delivery stays pending to avoid duplicates.

### Slack setup

1. Create a Slack app for the destination workspace. Under **OAuth & Permissions**,
   grant the bot only [`chat:write`](https://docs.slack.dev/reference/methods/chat.postMessage/).
   Install or reinstall the app, then invite it to the public or private channel.
   Canai needs no history, channel listing or file upload scopes.
2. In **Notifications**, name the destination and choose **Slack**. Copy the
   channel ID from channel details (such as `C0123456789`). Paste the workspace’s
   **Bot User OAuth Token** in **Bot token**. Use a trusted local connection or
   HTTPS. Restrict access to the runtime directory and its backups.
   If you use [token rotation](https://docs.slack.dev/authentication/using-token-rotation/),
   replace the access token here when it expires. Canai does not refresh tokens.
3. Save with delivery disabled. Use **Send test**, then refresh and check the
   channel. Choose the subscriptions, enable delivery and save. Use separate
   destinations for public announcements and private stage hook failures.

Canai posts new messages through `chat.postMessage`. Each article receipt keeps
the Slack channel and exact parent timestamp. Replacing an expired token for
the same channel preserves the thread. A confirmed missing parent starts a
replacement thread. No earlier messages are edited. Tests and alerts always
stand alone.

For [rate limits](https://docs.slack.dev/apis/web-api/rate-limits/), a longer
`Retry-After` delay takes precedence over the usual backoff. Check **Problems**
for access errors. Update a revoked token, restore membership or grant the
missing permission. If Slack may have accepted a post but Canai lost the
receipt, check the channel manually. Canai pauses that thread to avoid a
duplicate. No history lookup is performed.

### Discord

Install a bot in the server and give it **View Channel**, **Send Messages**,
**Embed Links** and **Read Message History** in the target text channel.
Canai uses outbound bot requests only. It needs no gateway connection,
webhook or command setup.

Choose **Discord** for a named destination. In Discord, enable Developer Mode,
right-click the text channel and choose **Copy Channel ID**. Enter that ID
and the bot token without a `Bot` prefix. Save with delivery disabled, use
**Send test**, then refresh and check the channel. Enable the subscriptions
you want. Use separate destinations for public blog posts and private alerts.

Each blog update links to the article and replies to the first announcement
in that channel. If Discord confirms the parent is gone, the update starts
a new conversation. A missing channel requires a new channel ID. If a
test succeeds but a reply fails, check **Read Message History** in the
channel’s permission overrides. Restore access and save the destination
to retry the reply against the original announcement.

If Discord rejects a bot token, Canai stops using it across destinations
in the running instance. Replace the token in each affected destination
and board override. Leave the channel ID blank to keep the saved channel.

Canai respects Discord’s retry delay, including channel limits shared by
multiple bots. If a request loses its response,
check the channel and Problems. Discord’s duplicate protection is temporary,
so an uncertain post stays pending and blocks later replies to that article.
Other articles and destinations continue independently.
