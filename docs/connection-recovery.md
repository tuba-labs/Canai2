# Browser connection recovery

Keep the page open during an interruption. The board retains its last confirmed
contents. Investigations retain unsent text, selected files and review choices
that still apply to the same suggestions. These drafts live in the open tab.

## Availability and board reads

- Check status every three seconds in normal operation and every second during
  restart preparation. The existing request timeout stays at 4.5 seconds.
- Require **two consecutive failures** before showing Reconnecting to Canai.
  This absorbs one dropped or slow request. Retry one second after the first
  failure to confirm a sustained outage promptly. Wait two, four, eight and then
  ten seconds between further attempts, capped at ten. These waits start after
  the request finishes. A successful check resets the count. Coming online or
  returning to a tab can prompt an earlier check.
- With Web Locks and BroadcastChannel, one tab at a time checks status and
  shares the result. Each recipient resets its timer. A tab that misses the
  result tries locally after five seconds. Without coordination, tabs check
  independently. Each write still requires its own successful session check.
  Failed token renewal must recover through the session endpoint.
- Fallback board GETs continue every five seconds even while offline. Only one read is
  active at a time. After 30 seconds without a successful read, a failed poll
  shows the age of the last success. A fresh view or unchanged response clears
  it. A paused response carries `X-Canai-Board-Paused`. Like a paused stream,
  it leaves the current page in place without a notice. Polling, transport
  retries and work on other boards cannot wake an [inactive board](ticket-display-cache.md#inactive-boards).
- Return to the tab, interact with the board, open it or reload it. Canai
  reads the board in the background. With no cached view, the page shows
  **Loading board…**. Failed recovery reads retry after one, two, four,
  eight, then sixteen seconds and every thirty seconds thereafter. After
  three failures the page warns that the board may be out of date or,
  without a view, temporarily unavailable. Keep the tab open. The warning
  clears when the read succeeds.
- Recovery updates the board in place, preserving filters, still-valid
  selections, keyboard focus, open dialogs and drafts. It never resubmits
  a change. After an uncertain submission, check the current record before
  deciding whether to submit again.
- Confirmed restart restrictions apply immediately. During RESTARTING the
  browser suspends board and investigation reads and blocks changes. Status
  checks continue every second. A changed instance requires a renewed session
  before resuming. Investigations and other interactive AI requests remain
  available while tickets finish. Once ticket work ends, Canai pauses new AI
  requests while accepted requests and earlier writes finish. Other edits
  remain available until the final handover.

## Live displays

Tabs in one session share a connection. Each board, navigation, progress,
repair and release review subscription starts with a complete view and has
its own sequence of changes. Reloading a tab, reconnecting or closing a tab
can rebuild the shared connection. The remaining views start again from
complete snapshots. A gap in the sequence also triggers a fresh connection.

The server gives the browser a separate, public name for the session's
SharedWorker. It checks that name when the worker opens a stream. On session
renewal the page uses the new name and ignores late replies from retired
ports. The name grants no access. Board selection happens on the server.

## Connecting a board

Select **Connect board** once and keep the page open. The timer covers the whole
attempt. The progress bar shows the current step, so it can start over when Git
moves from receiving objects to resolving deltas or opening board history.
Canai shows the transferred size when Git reports it. Large transfers can run
as long as Git continues to produce output. Three minutes of silence stops the
transfer.

If Canai reports an error, the form keeps both fields. Follow the message and
submit again when ready. If the response was interrupted, check **View boards**
first. The server may still finish the connection. The browser never retries it
automatically.

## Investigations

The shared event stream reconnects after two seconds and starts with a full
conversation. On availability recovery, an online event, HTTP 409 or uncertain
delivery, the tab retires its previous subscription or poll and reads a fresh
snapshot. It rejoins the stream without replaying cached history. An acknowledged
write normally updates through the stream. If no conversation arrives within
two seconds, the tab checks the snapshot. Polling uses the existing 15-second
timeout, one second between active reads and five seconds when idle or retrying.

During a restart pause, keep the tab open and continue editing. When **Send**
becomes available again, submit the draft explicitly. A message rejected during
the pause stays unsent.

After a rejection, review the updated conversation. If another request is
running, wait for it to finish. After an unconfirmed submission, look for the
message or registered ticket before selecting **I’ve checked**. Submit explicitly
only if still needed. Recovery never replays a POST.

Browser console diagnostics use operation names, failure categories, HTTP
status when available and elapsed milliseconds. They omit URLs, headers, raw
errors, message contents and attachment details.
