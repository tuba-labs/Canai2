# Development blog

Open **Board settings → Publishing & notifications**. Under **Development blog**,
select **Publish on GitHub Pages** for a registered GitHub project and choose
**Save publishing settings**. Both checkboxes default to off. The registration
stores these choices locally, bound to the repository URL. A cloned source
checkout cannot enable public publishing.

## Choose the publishing destination

**Source repository** is the default for new and existing boards. To use a
dedicated website, select **Separate repository** and enter the URL of an
existing GitHub repository, for example `https://github.com/team/website`.
Install the GitHub App there and grant **Contents** write access, even if the
application uses SSH. Canai checks access before saving. Each publishing
repository can serve only one board. Canai does not create repositories.

The selected repository receives the blog, screenshots, Dreaming posts,
website build requests and optional homepage setup. Application checkouts,
testing, ticket storage and board history synchronization stay where they are.

**Switching is permanent once the site is in use.** Canai leaves the old
site and its Git history untouched and stops retrying publication and builds
there. It checks an interrupted push before switching so a lost confirmation
cannot publish the same ticket twice. Restore access and retry if the last
push cannot be checked. Keep the local registration and its history intact.

The new site starts without a copy of the old site. Previously published
tickets never appear in its articles or indexes, even after corrections,
retesting, status changes or video updates. Eligible unpublished tickets can
still publish. Changing repositories keeps the current publishing mode.
Switch standalone sites to integrated publishing separately, if desired.

## Set up a new blog

Allow the publishing identity to create and update `canai-blog`. Keep testing
and deployment branches separate. The next publishing check creates an
independent branch with an empty development log, even before the first ticket.
Saving alone leaves your project files and workflows unchanged. Refresh the
settings page to see delivery status.

For a project site, leave **Public blog URL** blank to use the publishing
repository's address,
`https://OWNER.github.io/REPOSITORY/devblog/`. An owner site named
`OWNER.github.io` uses `https://OWNER.github.io/devblog/`. For a different
domain or path, enter the public HTTPS directory, such as
`https://example.org/news/`. Use a public DNS name without a port, credentials,
query or fragment. Serve article files directly there. This setting changes
links in new announcements, screenshots and video descriptions. It does
not move files, change DNS or rewrite already queued messages or recordings.

### Use the optional homepage

Choose **Homepage links** and save before generating or downloading setup
files. **Testing branch** opens the application's configured testing branch.
**Source repository** opens the application repository root. **None** removes
both repository links. **Other** uses your HTTP or HTTPS address instead.
All four choices keep the development log accessible. Changing a setting
leaves an installed homepage intact until you explicitly replace or edit it.

1. Enable integrated publishing and save. Wait for the first `canai-blog`
   publication. Grant the GitHub App **Contents** write access on the repository.
   Automatic creation and replacement also require **Workflows** write access.
   Approve changed permissions on the installation. Review uses read access.
2. In **Project homepage**, choose **Create default homepage** for a new site.
   Existing installations are skipped and conflicts stop setup. For an upgrade,
   a partial installation or customized files, choose **Replace default homepage…**.
   Check the repository, default branch, revision and each file in the dialog.
   **Cancel** leaves everything unchanged. **Overwrite and push** discards
   customizations to the listed files. Review again if the branch changes.
3. Setup makes one normal commit covering only `website/index.html`,
   `website/style.css`, `website/build.mjs`, `website/canai-site.txt` and
   `.github/workflows/canai-pages.yml`. Identical files need no commit.
   If branch protection blocks direct updates or the app lacks permission,
   use **Download setup files** and submit the same files in a pull request.
4. **Deployment can replace the entire live Pages site.** Preserve existing
   pages in the build before deploying. Under GitHub **Settings → Pages**,
   choose **GitHub Actions** as the source. Check **Actions → Project website**
   and run it manually if needed. To recover, revert the setup commit or
   restore individual files from Git history, then rebuild. For a previous
   branch deployment, restore the former Pages source as well.

Edit the introduction in `website/index.html` and styles in `website/style.css`.
Keep `<!-- navigation -->` for automatic navigation and `<!-- latest-updates -->`
where the homepage should show the three newest posts with up to 160 characters
each. The build replaces markers in the deployment output only. Add pages such
as `website/getting-started.html` with the navigation marker for a shared
menu. Only top-level HTML and CSS files with ASCII letters, digits, underscores
and hyphens in their names are included from `website/`. All such files are public.

Push changes to `website/` or the workflow on the default branch to rebuild.
For a local preview with Node 20+, check out `canai-blog` separately. Run
`node website/build.mjs ../blog-checkout ../preview` with a fresh output
directory and serve it with `python -m http.server --bind 127.0.0.1 --directory ../preview 8000`.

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

For a website maintained independently on a Pages branch, keep that branch
as the source of owner edits. Read its current head before each build. Merge
only generated paths and designated preview regions. Use a normal fast-forward
update and rebuild on a concurrent edit. Preserve the existing Pages source.
[Token pushes need an explicit Pages build](https://docs.github.com/en/pages/getting-started-with-github-pages/configuring-a-publishing-source-for-your-github-pages-site#publishing-from-a-branch).
Check the deployed pages after each run. See [Canai's custom site](canai-devlog.md)
for a branch-based example and its recovery procedure.

### Existing standalone sites

Existing registrations stay on `gh-pages` with their original article URLs,
including across disable and re-enable. Keep branch deployment from its root
for standalone use. To opt in, first finish any pending standalone delivery.
Select **Switch to integrated publishing** and save. This one-way choice
seeds `canai-blog` with the last confirmed generated tree and retains the
local journal, dates and disclosure choices. A different remote head stops
the migration. The previous branch stays intact. The default build also
serves legacy flat article links at the root. For a custom site, preserve
existing links in your own build.

The integrated publisher no longer writes directly to `gh-pages`. Use the
custom integration above to keep an existing website there. Switching Pages
to GitHub Actions is needed only if your chosen build deploys a Pages artifact.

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

Testing updates start collapsed on newly generated articles. Select any
dated row under **Testing** to show or hide its goals and results.
Missing responses and responses for outdated goal text
count as **Not tested**. A failed goal shows **Rejected**. All active goals
must pass for **Approved**. Accepting the release candidate archives the included
tickets without changing their test results. A confirmed revert shows **Withdrawn** and the
replacement ticket ID if supplied when requesting the revert. Canai never creates a replacement.

## Delivery and recovery

Canai records changes locally while publishing is enabled. Saving a new entry
triggers a publishing check. Canai can combine closely spaced changes in one
push and retains their separate dated entries. Publication uses saved
implementation replies and testing evidence without new model requests.
Legacy implementations without a report have no article.

New notifications also trigger delivery as soon as they enter the queue.
Canai checks both queues every five seconds for missed work and due retries.
Publishing and delivery continue during managed restart preparation.
At handover Canai finishes active operations and saves their results. The
next owner checks the queues on startup and respects saved retry times.

Turning publishing off stops capture and delivery. Existing pages and public
Git history remain available. Turning it back on resumes queued deliveries.
There is no automatic backfill of work completed while disabled.

Keep the registration's `blog-settings.yml` and all `.blog-*` directories with the
runtime backup. They contain publication choices, dated evidence, delivery
receipts and the isolated site repository. After a delivery failure, check the
application log, repository access and branch state. Delivery retries after
one minute. An unexpected remote head stops publication until the local
publishing history and remote are reconciled. Preserve both histories.
A confirmed article update emits a Spring `ReportPublished` event. For
integrated sites Canai sends a `canai-blog` dispatch after confirmed changes,
including video updates. Dispatch requires the App to be installed with
**Contents** write access even if Git pushes use SSH.

New integrated article paths use the ticket's UTC year and month, for example
`2026/12/CA-261220-ABCD23.html`. Details and screenshots share that folder.
Previously published articles retain their flat paths through corrections.
The generated `articles.json` lists only the public title, publication time,
path and latest preview. Automatic Dreaming records link to `index.html#dream-<uuid>`
in the log. Custom builds should preserve these anchors and select article
files for their latest article preview. The default build reads older HTML
indexes when the catalog is absent. Updates keep the original publication date.

Check the Pages deployment or your custom workflow in GitHub Actions.

## Share an accepted Dreaming finding

With publishing enabled, open Dreaming and edit **Public summary** on a pending
finding, including a Deep Dream suggestion. Review the wording for sensitive
details. Use one line of up to 240 characters. **Accept and publish** shares
that text, the decision date, action and knowledge type under **Dreaming ·
Accepted findings**. For removals, explicitly confirm removal and publication.
**Accept privately** keeps the finding off the blog. Earlier private decisions
stay private. Evidence, reasoning, citations and previous text stay in Canai.

For each destination, enable **Accepted dream findings** under **Public blog
announcements** in app settings or a board override. It starts off and ignores
ticket excitement levels. Each announcement waits for the permanent page to
go live and contains the approved summary and link. A delivery retry leaves
the knowledge decision intact.

Existing integrated sites should merge the finding file rule from
`src/main/resources/homepage/build.mjs` into their own `website/build.mjs`
before publishing findings. Keep custom navigation and homepage edits.
Custom builds must copy root-level `dream-<review-uuid>.html` files to the
public blog directory, preserving the `canai-revision` marker. Keep both
Dreaming sections in the index and select only ticket pages for homepage
previews. Standalone publishing needs no build change.

A successful push or dispatch can precede the public deployment. Failed
delivery retries use the confirmed blog revision without republishing the
article. Pending notifications wait until the public HTTPS URL serves the
requested revision or a newer one. Redirects, private addresses and stale
deployments can keep notifications pending.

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
2. Open **Board settings → Publishing & notifications → Manage video uploads**.
   Copy **Callback URL** into the client's authorized redirect URIs in Google.
   Behind a proxy, first adjust the server address to match the HTTPS address
   you use in the browser. Keep the board path. Enter the web client ID and
   secret and choose **Save Google client**. Existing registrations load
   automatically. Leave the secret blank to keep it for the same client.
   Canai checks a replacement secret against the connected channel before
   saving it. Disconnect before switching client IDs.
3. Read the privacy policy and terms, then choose **Connect YouTube channel**.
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

Canai asks agents to use the app's dark theme for screenshots and video during
implementation and testing, including media reused on the blog. Use an isolated
session so your saved theme stays unchanged. If the app has no dark theme,
capture its usual appearance.

For a public demonstration, reuse verification in an isolated application
window or a browser canvas with synthetic data. Never capture the desktop,
microphone, tokens, real accounts or private material. Skip the recording
when safe capture is unavailable. Use a resource lease for intensive work.
No extra model turn or review of every frame is needed.

Include sound when it helps someone understand the change, such as hearing a
new notification chime. Route only the relevant app sound to the recorder.
Never capture system audio or other apps. Keep the video silent when sound
adds nothing or you cannot isolate it safely.

Save a VP8 WebM as `demo.webm` directly in `CANAI_REPORT_DIR`. Supply
`report.video` as descriptive link text, for example `"Watch the ball bounce
off the moving platform"`. Omit this field when there is no recording.
Use one video track and optionally one mono or stereo Opus track at 48 kHz.
Use millisecond timestamps and at least two video frames spaced at least
33 ms apart. The limits are 30 seconds, 900 video frames, 1280 by 720 and
16 MiB including audio.

For example, start with a 15 fps canvas stream. For sound, connect the app's
audio nodes to a Web Audio `MediaStreamAudioDestinationNode`, add its audio
track to the canvas stream and use `video/webm;codecs=vp8,opus` with
MediaRecorder. Use `video/webm;codecs=vp8` for silent clips. Collect all
chunks before saving. Canai checks container and packet headers and rebuilds
the recording without source tags. It cannot tell whether the picture or
sound contains private information. A missing or rejected clip produces a
log warning and leaves the text report usable.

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
are separate subscriptions. Announcements include the article title and status,
plus the current iteration’s screenshots and YouTube link when available.
In Matrix, the first announcement for each article includes the public report
and permanent article link in the same message. For later Matrix updates
and for Slack and Discord announcements, open the reply for the report
and article link. Very long reports may be shortened to fit the destination.
Canai waits until Pages serves the announced revision or a newer one. Updates
can reply to the original announcement. A confirmed missing original makes
the next message the new conversation parent.

### Share a test environment

Set a **Test URL** in **Board settings → Stage hooks**. In **Publishing &
notifications**, edit a destination and select **Include Test URL** beside
each message that should carry the link. Save a board override for an inherited
destination. These choices start off and are independent of subscriptions.
For a public announcement, check that everyone in the audience may see the URL.
Clearing the board URL stops sharing it, including in messages waiting to send.

### Private alerts

Use a private destination for operational updates. Under **Private alerts**,
choose any combination of interview questions, manual testing, execution
failures, ticket closures, investigation answers, new board problems and
stage hook failures. Leave the public blog options unchecked for a private
alerts channel. Canai sends standalone messages while the browser is closed.
Browser notification and sound preferences stay separate.

Under **Command starts**, subscribe to individual stage hooks or the
deployment command, with or without a Test URL. A launch triggers an alert
even if the command later fails. Skipped commands and failed launches stay
silent. **Ready for RC** can arrive first. **Deployment command started**
means the script launched. External work may still be queued.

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

Canai records existing board problems silently using the latest saved check.
It checks for alerts every minute using those results. Set the Problems
interval in **App settings > Caching** or select **Manual checks only**
in **Board settings → Caching**.
Use **Check now** on the Problems page for an immediate scan.
If Canai can't read tickets or knowledge links, it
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

### Shared bots

Open **Board settings → Publishing & notifications → Manage Discord and Slack bots**.
Choose the provider, give the connection a name and paste the token from the
provider setup below. **Verify and save connection** checks bot identity using
[Discord's current user](https://docs.discord.com/developers/resources/user#get-current-user)
or [Slack's auth.test](https://docs.slack.dev/reference/methods/auth.test/).
No message is sent. Use a trusted local connection or HTTPS and restrict access
to the runtime directory and its backups.

Select the saved bot in each destination that needs it. Existing destinations
can keep their own tokens or switch to a saved bot. Leave the channel ID blank
to keep the current channel. App defaults keep their separate credentials.
Choosing a saved bot on an inherited destination creates a board override.

Open a connection by name to see linked destinations. Leave the token blank
to rename it or enter a replacement token for the same bot to update all
linked channels. For a different bot, create a separate connection. Reassign
or remove all linked destinations before removing a connection, including
destinations with delivery disabled.

### Slack setup

1. Create a Slack app for the destination workspace. Under **OAuth & Permissions**,
   grant the bot only [`chat:write`](https://docs.slack.dev/reference/methods/chat.postMessage/).
   Install or reinstall the app, then invite it to the public or private channel.
   Canai needs no history, channel listing or file upload scopes.
2. Save the **Bot User OAuth Token** from **OAuth & Permissions** in a Slack
   connection. In **Publishing & notifications**, name the destination, choose
   **Slack**, select the connection and copy the channel ID from channel
   details (such as `C0123456789`).
   If you use [token rotation](https://docs.slack.dev/authentication/using-token-rotation/),
   replace the connection's token when it expires. Canai does not refresh tokens.
3. Save with delivery disabled. Use **Send test**, then refresh and check the
   channel. Choose the subscriptions, enable delivery and save. Use separate
   destinations for public announcements and private stage hook failures.

Canai posts new messages through `chat.postMessage`. Each article receipt keeps
the Slack channel and exact parent timestamp. The report and all later
updates appear in that thread. Replacing an expired token for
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

Save the token from **Bot** in the Discord Developer Portal in a Discord
connection, omitting the `Bot` prefix. Choose **Discord** and the saved bot
for a named destination. In Discord, enable Developer Mode, right-click the
text channel and choose **Copy Channel ID**. Enter that ID, save with delivery disabled, use
**Send test**, then refresh and check the channel. Enable the subscriptions
you want. Use separate destinations for public blog posts and private alerts.

Each blog update links to the article and replies to the first announcement
in that channel. If Discord confirms the parent is gone, the update starts
a new conversation. A missing channel requires a new channel ID. If a
test succeeds but a reply fails, check **Read Message History** in the
channel’s permission overrides. Restore access and save the destination
to retry the reply against the original announcement.

If Discord rejects a bot token, Canai stops using it across destinations
in the running instance. Replace the token in the saved connection and any
destinations or overrides that store their own copies.

Canai respects Discord’s retry delay, including channel limits shared by
multiple bots. If a request loses its response,
check the channel and Problems. Discord’s duplicate protection is temporary,
so an uncertain post stays pending and blocks later replies to that article.
Other articles and destinations continue independently.
