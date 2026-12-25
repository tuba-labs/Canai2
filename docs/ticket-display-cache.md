# Board and history reads

A request pins one immutable publication with `TicketGitRepoStorage.display()`.
Its active and archived maps share unchanged entries. A move replaces both maps
in one volatile write. The repositories reuse their normal child identity checks,
sorting and pagination over parsed records and directory metadata. Attachments
and report images keep only metadata. Their download routes open the live files.
Register each new child format in `TicketDocuments.children()` as well as its
repository. Interview headers have a separate reader for legacy formats.

On open, directory names reserve IDs in both locations. Active records load first.
History queries requiring the complete archive report temporary unavailability
until the first background archive pass finishes. Commands, workers and ID
allocation always use the live store and its existing locks.

Board polls reuse a separate overview for settings, investigations, prompt
notices and navigation. Each request still computes the current session's
revision, progress and worker state. A dedicated Spring timer dispatches reads
so a slow worker queue scan cannot delay scheduled refreshes. Dependency
evidence is keyed by merge records and checked against the current links.
Checkout decisions also depend on refresh history because a failed attempt
leaves the ticket version unchanged. Workers obtain fresh Git evidence before
acting. The board reads the pending review count and per-ticket totals from
the same snapshot, independently of ticket scans.

The [event log](ticket-events.md) is authoritative. A cold read replays it
in order. A commit applies just the new transaction to the in-memory projection.
Record revisions let the display cache reuse decoded children whose metadata
and text are unchanged. A successful journal close publishes that ticket under
the writer lock.
Release pointers and batch receipts have separate publication hooks. Each
background scan remembers its starting publication and skips entries superseded
by commits, including deletions. Explicit refresh and incoming fast-forward
invalidate outstanding scans. Neither reconciliation nor reading a view changes
remote publication consent.

## Release membership

Each publication also maps an included ticket ID to its release memberships,
ordered by candidate ID. Each entry keeps the captured iteration and commit.
Candidate edits replace affected lists, and a move publishes the new location
with the same memberships. The index rebuilds from the existing event logs.
It needs no separate file or migration.

History reads the requested ticket, releases its lock, checks each matching
candidate and then rechecks the ticket and membership list. A pinned view
keeps its original publication throughout. If a live reader arrives before
archive initialization, it runs the initial archive reconciliation. A partial
display can show known attempts with incomplete history. Unreadable tickets
may hide a competing acceptance, so incomplete history keeps delivery unknown
even when one visible candidate appears to confirm it.

Run `.\mvnw.cmd -Pmanual-integration '-Dtest=TicketCacheScaleIT#measureHistory' test`
to reproduce the counts below. Both the live and pinned readers gave these
results on synthetic boards. The probe counts ticket snapshots per request
after publication and checks that the reader never enumerates board IDs.
It excludes fixture setup and cache reconciliation.

| Unrelated tickets | Matching candidates | Ticket snapshots per request |
| ---: | ---: | ---: |
| 1,000 | 0 | 2 |
| 1,000 | 1 | 3 |
| 1,000 | 3 | 5 |
| 10,000 | 3 | 5 |

## Measurements and scheduling

Run `.\mvnw.cmd -Pmanual-integration '-Dtest=TicketCacheScaleIT#measure' '-DargLine=-Xmx3g' test`
on Windows. The opt-in fixture uses 300 active and 10,000 completed tickets,
with one event log and Git attributes per ticket. It includes category links, comments, two
goals, prompt and reply text, timing, transitions and archived test responses.
The generated tickets average about 28 KiB of text each. Fixture creation and
cleanup are outside the measurements. The test delays starting the archive
until 200 active polls have finished. It then polls the same session every
second during loading, both scans and search, checking for a 204 within the
4.5-second browser timeout. A separate concurrency test holds an archive
reader inside legacy ticket parsing while editing and archiving active tickets.

These historical measurements used separate record files before JSONL.
On Windows with Temurin 21.0.13, local disk and four scan readers, cold open
through first active cards took 3.396 seconds. The table shows one run of the
controller and session comparison with unrelated services stubbed, including
an empty review queue. Latency excludes network and browser time. All 569
unchanged polls returned 204.

| Operation | Duration | Concurrent polls | Slowest poll |
| --- | ---: | ---: | ---: |
| Load history | 129.021 s | 128 | 6.536 ms |
| Check active tickets | 0.543 s | 1 | 1.467 ms |
| Check archived tickets | 37.819 s | 38 | 2.095 ms |
| Search both indexes without a match | 1.820 s | 2 | 0.914 ms |

The 200 polls before loading history took 1.418 ms at the median and 3.285 ms
at p95. Another 200 after the search took 0.172 ms at the median and 0.239 ms
at p95. Earlier runs took 0.753 to 1.203 s for an unchanged active scan and
38.699 to 56.862 s for an unchanged archive scan. Allow for filesystem variability.

Used JVM heap after requested GC was 13,578,776 bytes before opening the store,
32,084,872 with active cards and 537,197,584 with history. The increase was
499.4 MiB. The measurement covers retained heap. Peak allocation and process
RSS were outside the measurement.
The fixture's prompt bodies are below 64 Ki characters. Large archives with
much longer messages could otherwise add gigabytes. Archived request and
response bodies of at least 65,536 Java characters use lossless compression
in memory. Exchange listings use their headers without inflating the text.

Board settings > Caching controls the intervals for one board. Values are
positive whole seconds under `cacheSeconds` in the board data checkout's
`.canai/board-settings.yml`. See [Board configuration](board-configuration.md).
Clear a field and save to restore its default. Shortening an interval applies
to elapsed time since the last pass. Open requests retain their pinned data.

The Problems interval defaults to 300 seconds. Other lifetimes default to
3600 seconds. Entire ticket cache controls full
reloads of both active and archived tickets, including content whose timestamps
are unchanged. Product knowledge, Lessons and Knowledge reviews expire
independently. Investigations reload on the next list read after expiry.

The **Problems** interval starts when automatic checking is first scheduled,
when you select **Empty now**, or when a check finishes. The board registration
keeps the timestamp and completed results in a private `.problems.jsonl` file
outside Git. A restart reuses the remaining interval. An overdue scan can
start when the board is active again.

Select **Manual checks only** (`cacheSeconds.manualProblems`) to suspend
automatic scans while keeping the saved interval (`cacheSeconds.problems`).
Use **Problems → Tickets and knowledge → Check now** to start a background
check in either mode. Repeated requests share the current check. Opening
Problems, reading the board through MCP and checking alert subscriptions use
saved results. An empty cache shows that no results are available.

The `backgroundStatus` field (Background status checks) also defaults to 3600
seconds. It controls passive
Codex MCP inspections and manual test hook coverage. Check status inspects the
saved branches immediately. Recording a hook success schedules a coverage update.

The browser polls every five seconds. The overview refreshes every five seconds
and dependency evidence every 15 seconds. A failed ticket scan retries within
five seconds of completion. A failed or stalled scan raises a warning after
30 seconds. Successful publication clears it.

Recovery timeout is shared by all boards. Set it under App settings, alongside
scheduling. Clearing it restores the 300-second default. Older board recovery
overrides and individual refresh intervals are ignored.
