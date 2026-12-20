# Development blog

Open **Board settings → Publishing & notifications**. Under **Development blog**,
select **Publish on GitHub Pages** for a registered GitHub project and choose
**Save publishing settings**. Both checkboxes default to off. The registration
stores these choices locally, bound to the repository URL. A cloned source
checkout cannot enable public publishing.

## Set up a new blog

Allow the publishing identity to create and update `canai-blog`. Keep testing
and deployment branches separate. The next publishing check creates an
independent branch with an empty development log, even before the first ticket.
Saving alone leaves your project files and workflows unchanged. Refresh the
settings page to see delivery status.

For a project site, leave **Public blog URL** blank to use
`https://OWNER.github.io/REPOSITORY/devblog/`. An owner site named
`OWNER.github.io` uses `https://OWNER.github.io/devblog/`. For a different
domain or path, enter the public HTTPS directory, such as
`https://example.org/news/`. Use a public DNS name without a port, credentials,
query or fragment. Serve article files directly there. This setting changes
links in new announcements, screenshots and video descriptions. It does
not move files, change DNS or rewrite already queued messages or recordings.

### Use the optional homepage

1. Enable Actions. In GitHub **Settings → Pages**, choose **GitHub Actions**
   as the source. Review any environment approval rules for `github-pages`.
   The [Pages workflow](https://docs.github.com/en/pages/getting-started-with-github-pages/using-custom-workflows-with-github-pages)
   deploys the entire site. If another workflow already does this, use the
   existing-site instructions below.
2. In **Development blog**, choose **Create default homepage**. This one-time
   action requests **Contents** and **Workflows** write access through the
   GitHub App. Approve those permissions for the installation. The action
   adds `website/` and `.github/workflows/canai-pages.yml` together in one
   commit on the repository's default branch. Repeating it leaves edits
   alone. An existing conflicting path stops installation.
3. If the branch is protected, the App lacks access or the repository tree
   is too large to check, choose **Download setup files**. Inspect the ZIP
   in a fresh directory, including the hidden `.github` folder. Add the
   reviewed files on a topic branch and open a pull request into the default
   branch. Preserve existing files and deployment rules.
4. Edit the introduction in `website/index.html` and the design in
   `website/style.css`. Copy the homepage to `website/getting-started.html`
   to add a page. Keep the `<!-- navigation -->` comment. The build generates
   menu links from flat HTML filenames, including on article and details pages.
   Use ASCII letters, digits, underscores and hyphens. Only those HTML and CSS
   files and the generated blog are included. Push changes to the default
   branch to rebuild, or run **Project website** manually in GitHub Actions.
5. To preview, check out `canai-blog` separately beside the project as
   `../blog-checkout`. From the project root run
   `node website/build.mjs ../blog-checkout ../preview` with Node 20 or later.
   Choose a fresh output directory on every run. Serve it locally with
   `python -m http.server --bind 127.0.0.1 --directory ../preview 8000`
   and visit `http://127.0.0.1:8000/`.

### Integrate an existing site

Skip homepage creation. Keep your deployment workflow and add the
[repository_dispatch event](https://docs.github.com/en/actions/reference/workflows-and-actions/events-that-trigger-workflows#repository_dispatch)
to its triggers on the default branch. Preserve your existing triggers.

```yaml
on:
  repository_dispatch:
    types: [canai-blog]
```

After building the main site, check out `refs/heads/canai-blog` in a
separate directory. For example, if `public` is your build output, insert
these steps before uploading it. Reserve a fresh destination for the blog.

```yaml
- uses: actions/checkout@v6
  with:
    ref: refs/heads/canai-blog
    path: generated-blog
    persist-credentials: false
- name: Include the latest log
  run: |
    mkdir public/devblog
    cd generated-blog
    git archive HEAD | tar -x -C ../public/devblog
```

Link to that directory from your site. Keep all relative paths and the
`canai-revision` meta tag near the start of article files. For a different
output path, update **Public blog URL** too. A custom build can also consume
the branch from another host. Build the latest confirmed branch on each
trigger so retries are harmless. The event includes `client_payload.sha`
for diagnostics. A first dispatch can precede workflow installation.
Run the build once after setup.

### Existing standalone sites

Existing registrations stay on `gh-pages` with their original article URLs,
including across disable and re-enable. Keep branch deployment from its root
for standalone use. To opt in, first finish any pending standalone delivery.
Select **Switch to integrated publishing** and save. This one-way choice
seeds `canai-blog` with the last confirmed generated tree and retains the
local journal, dates and disclosure choices. The old branch remains intact.
Plan redirects or copies for old links before changing the Pages source.
Future changes go only to the integrated branch.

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
A confirmed article update emits a Spring `ReportPublished` event. For
integrated sites Canai requests a build after confirmed branch changes,
including initial setup and video updates. Publishing and
[dispatch](https://docs.github.com/en/rest/repos/repos#create-a-repository-dispatch-event)
use **Contents** write access only. Dispatch needs the GitHub App configured
and installed on this repository even if Git pushes use SSH.

**Build request accepted** means GitHub acknowledged the event. Check
**Actions → Project website** or your own workflow for the actual build
and deployment. If no run appears, check the default branch, event type,
Actions permissions and Pages source. A failed workflow can be rerun there.
If the request itself fails, Canai retries after one minute using the
confirmed commit without republishing the article. A lost acknowledgement
can cause another build. Pending notifications wait until the public HTTPS
URL serves the requested revision or a newer one. Redirects, private
addresses and stale deployments can keep notifications pending.

## Optional YouTube recordings

Agents can show motion when it helps explain a change. Nothing needs to
be recorded for a normal report. Canai can upload one clip for each initial
implementation or correction when its verified merge enters manual testing.
There is no review before upload. Later test results never request a new clip.
Each iteration keeps its own link. The description on YouTube links back to
the article, which may still be deploying.

### Connect a channel

1. Save **Publish on GitHub Pages**. Limit access to this Canai instance to
   trusted operators. In Google Cloud, enable YouTube Data API v3, configure
   the consent screen and create a web application OAuth client. Register
   the exact callback URL for the board. Use HTTPS or loopback HTTP, and
   open Canai on that same origin. Keep callback query strings out of logs.
   Follow Google's [web server OAuth guide](https://developers.google.com/identity/protocols/oauth2/web-server)
   and check [YouTube's quota and audit requirements](https://developers.google.com/youtube/data/guides/quota_and_compliance_audits).
2. In the board registration, beside `blog-settings.yml`, create
   `youtube-client.yml` with the following fields. Substitute your own
   values, including the registered board ID and port.

   ```yaml
   clientId: your-web-client-id
   clientSecret: your-web-client-secret
   redirectUri: http://localhost:8080/r/demo/settings/youtube/callback
   ```

3. Open **Board settings → Publishing & notifications → Manage video uploads**.
   Read the privacy policy and terms, then choose **Connect YouTube channel**.
   Choose the intended channel in Google and grant upload and read-only access.
   Canai uses the latter to check the channel identity and existing videos.
   Connecting alone leaves uploads off.
4. Check the displayed channel name and ID. Set the video title and description.
   Use `{caption}` for the agent's link text, `{ticket}` for the full ID and
   `{iteration}` for the testing round. Keep the expanded title within 100
   characters and description within 5,000 UTF-8 bytes including the appended
   URL. Avoid angle brackets. Choose the audience and realistic synthetic
   content disclosures appropriate for all recordings from this board.
   Choose **Private** (default), **Unlisted** or **Public**. The article always
   publishes the link. Anyone who reads it can watch an unlisted video.
   Private videos require separate access. Canai suppresses subscriber notices.
5. Confirm automatic uploads and choose **Save and enable uploads**. This
   authorizes publication for future recordings including corrections.
   Enable it only where every clip can safely be shared with these settings.
   See [YouTube's upload controls](https://developers.google.com/youtube/terms/required-minimum-functionality)
   and [developer policies](https://developers.google.com/youtube/terms/developer-policies).

### Record safely

For a public demonstration, reuse verification in an isolated application
window or a browser canvas with synthetic data. Never capture the desktop,
microphone, tokens, real accounts or private material. Skip the recording
when safe capture is unavailable. Use a resource lease for intensive work.
No extra model turn or review of every frame is needed.

Save a silent VP8 WebM as `demo.webm` directly in `CANAI_REPORT_DIR`. Supply
`report.video` as descriptive link text, for example `"Watch the ball bounce
off the moving platform"`. Omit this field when there is no recording.
Use one track, millisecond timestamps, at least two frames spaced at least
33 ms apart, up to 30 seconds, 900 frames, 1280 by 720 and 16 MiB.
Browser MediaRecorder with `video/webm;codecs=vp8` and a 15 fps canvas stream
is one option. Collect all chunks before saving. Canai checks container and
packet headers, rebuilds the envelope without tags or auxiliary tracks and
does not decode pixels or identify private information in them. A missing
or rejected clip produces a log warning and leaves the text report usable.

### Pause or recover delivery

**Disable uploads** pauses the queue. Disabling Pages pauses both publishers.
A recording needs local opt-in at collection and at handoff to manual testing.
Enabling later cannot collect historical replies. Resuming sends already
queued videos with their original metadata. An in-flight request may finish.
**Disconnect and clear data** revokes access and removes local credentials,
queued recordings and link receipts. The next Pages update removes the links.
YouTube videos and prior Git commits remain. Manage videos in YouTube Studio.
Disconnect before changing channels. Google revocation can affect other
clients of the same project. Canai checks the grant daily while running and
periodically refreshes video references. A revoked grant clears local data.

Check **Pending deliveries** and the application log. Restore connectivity,
quota or client configuration and leave the queue intact. For invalid title
or description templates, correct them and save again. YouTube runs on its
own schedule and retries failures after a minute. Pages can publish while
YouTube is unavailable. A late link refreshes the article without another
announcement.

Keep the registration and backups private. The unencrypted OAuth client file
and repository-specific `.blog-*/youtube/` directory must stay outside Git.
Protect the refresh token, resumable session URLs and media. Back up the
whole directory together. Never paste these files into agent prompts.
The original clip is removed after collection. Successful delivery removes
the staged copy. Unfinished jobs expire seven days after capture.

Canai persists the [resumable upload session](https://developers.google.com/youtube/data/guides/using_resumable_upload_protocol)
before sending video bytes. After a restart it asks YouTube for the result
or the next byte. An expired session with an unknown outcome stays on hold.
Check YouTube Studio for the matching title and article URL before recovery.
Stop Canai and back up the registration. Locate the matching ticket and
iteration in `youtube/jobs/{exchange}.yml`. If you confirm the upload is
absent, remove the `session` and `problem` fields and set `held: false`
to start a new session. If it succeeded, restore its receipt under
`youtube/links/{exchange}.yml` using the same `exchange`, `ticket` and
`iteration`, the 11-character video ID in `video` and the verification
time in UTC ISO format in `verified`. Restart Canai. Leave uncertain
outcomes on hold. Never reset a job with a changed recording.

## Notification destinations

Open **Board settings → Publishing & notifications**. Name a destination and choose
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

Publishing and destinations save separately. If a destination selects or inherits
public blog announcements while publishing is off, a warning appears. You can keep
those subscriptions and use private alerts and test messages. To start publishing,
select **Publish on GitHub Pages** above the destinations and choose
**Save publishing settings**. Each board needs its own opt-in.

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
2. In **Publishing & notifications**, name the destination and choose **Slack**. Copy the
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
