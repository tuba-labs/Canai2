# Board and history reads

A request pins one immutable publication with `TicketGitRepoStorage.display()`.
Each publication includes the active and archived tickets, active revision IDs,
unavailable IDs, release pointer, batch receipts and history loading state.
One volatile write makes all of these visible together. Readers already holding
a publication can finish with the old values.

The indexes use persistent hash tries from kotlinx.collections.immutable.
Each update copies only the branches leading to changed keys. A scan uses one
builder per index so changes to nearby keys can reuse those private branches.
The active revision map shares unchanged branches too. Reading it costs a
reference lookup, while rendering all cards still walks the active tickets.
This trades some retained memory for less allocation on each read and edit.

The repositories reuse their normal child identity checks,
sorting and pagination over parsed records and directory metadata. Attachments
and report images keep only metadata. Their download routes open the live files.
Register each new child format in `TicketDocuments.children()` as well as its
repository. Interview headers have a separate reader for legacy formats.

On open, directory names reserve IDs in both locations. Active records load first.
History queries requiring the complete archive report temporary unavailability
until the first background archive pass finishes. Commands, workers and ID
allocation always use the live store and its existing locks.

Ticket searches pin an existing display without opening a board or requesting
a refresh. MCP `search_tickets`, investigation context and the prerequisite
picker can find both active tickets and locally archived tickets while older
history loads. The pickers indicate when results may be incomplete.

MCP returns `UNAVAILABLE` if the board has no display cache. A successful
page can include `partial: true`, even with no matches. The existing
`unavailable` count covers unreadable records encountered on that page.
Continue with `nextCursor` as usual. To include newly loaded tickets that
sort before the cursor, repeat the search from the beginning. Detail tools
read the requested ticket from the live repository.

Board polls reuse a separate overview for settings, investigations, prompt
notices and navigation. Each request still computes the current session's
revision, progress and worker state. A dedicated Spring timer dispatches reads
so a slow worker queue scan cannot delay scheduled refreshes. Dependency
evidence is keyed by merge records and checked against the current links.
Checkout decisions also depend on refresh history because a failed attempt
leaves the ticket version unchanged. Workers obtain fresh Git evidence before
acting. The board reads the pending review count and per-ticket totals from
the same snapshot, independently of ticket scans.

Each live display registers for the board it reads. Navigation registers for
the same boards it counts. A publication marks one pending change per
interested subscription. The writer clears that mark just before pinning
its next view. Changes during rendering or transmission therefore cause
one more read of the latest data. Each writer keeps its own previous view
and releases its registration on exit. A one-second wait limit keeps
worker progress and other inputs current between ticket publications.

The [event log](ticket-events.md) is authoritative. A cold read replays it
in order. Every commit applies the new transaction to the in-memory projection,
including edits to children that leave the core version and status unchanged.
Record revisions let the display cache reuse decoded children whose metadata
and text are unchanged. A successful journal close publishes that ticket under
the writer lock.
Release pointers and batch receipts have separate publication hooks. Each
background scan remembers its starting publication and skips entries superseded
by commits, including deletions. Explicit refresh and incoming fast-forward
invalidate outstanding scans. Neither reconciliation nor reading a view changes
remote publication consent.

## Inactive boards

Each board pauses automatic updates at the first of two deadlines.

- Ten continuous minutes without a board-specific event stream. Global
  navigation and polling do not count as subscribers.
- Thirty minutes without a successful user change, even with viewers connected.
  Reads, failed submissions and background work do not extend this window.

While paused, Canai skips routine remote history synchronization, ticket and
archive scans, display checks and overview refreshes. Navigation can keep the
last known counts. Ticket workers, recovery, resource leases, local saves,
Git checkpoints, scheduled Problems checks and explicit operations continue.

Open or reload the board, return to its tab or interact with it to resume
silently. The last usable view stays on screen while the browser requests
fresh data. A cache lifetime sets when to check again. Expiry alone never
clears a usable display. Without a cached view, the board shows loading feedback.

Overlapping requests for the same board share one refresh. Canai checks
history sharing consent before contacting the board remote, refreshes both
ticket indexes and the overview, then restarts the timers and routine
maintenance. Returning to an already active tab does not extend its write
deadline. Commands still check the current records, even while the browser
shows an older view. See [connection recovery](connection-recovery.md)
for automatic retries, warnings and restart restrictions.

## Publication measurements

Run `.\mvnw.cmd -Pmanual-integration '-Dtest=TicketPublicationScaleIT#measure' '-DargLine=-Xmx3g' test`
on Windows. For the baseline, copy only the probe into a checkout of
`1efe56d581a30ecab1ffac1265f35b8a1e19f632` and run the same command there.

The probe uses seeded ticket IDs and prebuilt records. Each sample starts from
the same immutable board. Edits replace a title and version, child updates
replace design text with the same header, and moves change membership.
Refresh replaces every record in one publication. Each publication includes
generating its board revision. The last row measures fetching the complete
revision map from a pinned board separately. Disk access, event replay,
decoding, card iteration and fixture creation are outside these measurements.

On Windows with Temurin 21.0.13, each cell shows **allocated bytes / elapsed
nanoseconds per operation**. Columns give active and archived counts. The
probe uses the current thread's JVM allocation counter and `System.nanoTime()`.
It discards two warmup batches and reports the median of five batch averages,
each with 120 operations or three for bulk refresh. These are observations
from one run per version. JIT compilation, garbage collection and concurrent
load can affect timings, particularly on the first board.

| Operation | 30 + 100 | 300 + 1,000 | 3,000 + 10,000 |
| --- | ---: | ---: | ---: |
| Core edit before | 3400 / 12518 | 27840 / 16420 | 268896 / 244481 |
| Core edit after | 1216 / 14555 | 1327 / 4095 | 1538 / 987 |
| Child only before | 3400 / 12698 | 27840 / 21775 | 268864 / 112223 |
| Child only after | 1216 / 8537 | 1327 / 4066 | 1538 / 1982 |
| Archive before | 13112 / 20496 | 120288 / 136245 | 1174640 / 835922 |
| Archive after | 1502 / 9047 | 1758 / 5514 | 2057 / 5483 |
| Reopen before | 13048 / 8732 | 120192 / 89290 | 1174640 / 1396460 |
| Reopen after | 1559 / 5447 | 1771 / 4781 | 2081 / 1733 |
| Bulk refresh before | 13040 / 40833 | 120184 / 447500 | 1174632 / 4618000 |
| Bulk refresh after | 4320 / 38933 | 36552 / 380400 | 352880 / 3394133 |
| Revisions before | 3488 / 6059 | 29800 / 19834 | 285320 / 152039 |
| Revisions after | 0 / 115 | 0 / 39 | 0 / 43 |

As the board grew 100-fold, allocation for one edit went from 1,216 to
1,538 bytes. A move updates both ticket indexes and the active revision map.
It stayed below 2.1 KB across the measured sizes. Reading the revision map
allocated zero bytes at every size. Bulk refresh still visits every ticket.
At 13,000 tickets it allocated 352,880 bytes, down from 1,174,632 bytes.
The smallest board's core edit took longer in this run, so the allocation
improvement alone does not predict latency for an individual save.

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

## Disk measurements and scheduling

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

With the shared indexes and JSONL on Windows with Temurin 21.0.13, one run
opened the active board in 1.768 seconds and loaded history in 39.877 seconds.
All 453 unchanged polls returned 204. The slowest of the 40 polls during
history loading took 13.121 ms. Active and archive reconciliation took 0.322
and 9.005 seconds respectively. Used heap after requested GC increased by
582,593,064 bytes from baseline through history loading. This includes the
parsed ticket contents, projections and display caches.

The following historical measurements used separate record files before JSONL.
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

**App settings > Caching** controls six cache lifetimes and two check intervals
for all boards on this instance. Values are positive whole seconds in the
runtime directory's `cache-settings.yml`. See [Board configuration](board-configuration.md).
Clear a field and save to restore its default. Shortening an interval applies
to elapsed time since the last pass. Open requests retain their pinned data.

The Problems interval defaults to 300 seconds. Other lifetimes default to
3600 seconds. Entire ticket cache controls full
reloads of both active and archived tickets, including content whose timestamps
are unchanged. Product knowledge, Lessons and Knowledge reviews expire
independently. Skills reload on the next visit after expiry or immediately on
Refresh. Investigations reload on the next list read after expiry.

The **Problems** interval starts when automatic checking is first scheduled,
when you select **Empty now**, or when a check finishes. The board registration
keeps the timestamp and completed results in a private `.problems.jsonl` file
outside Git. A restart reuses the remaining interval. An overdue scan can
start when the service is running again, including during a display pause.

In **Board settings > Caching**, use **Empty now** to clear one cache on
that board. Select **Manual checks only** (`cacheSeconds.manualProblems`)
to suspend automatic Problems checks for that board. Other boards keep
using the application interval.
Use **Problems → Tickets and knowledge → Check now** to start a background
check in either mode. Repeated requests share the current check. Opening
Problems, reading the board through MCP and checking alert subscriptions use
saved results. An empty cache shows that no results are available.

The `backgroundStatus` field (Background status checks) also defaults to 3600
seconds. It controls compatibility checks, passive Codex MCP inspections
and manual test hook coverage. Check status inspects the
saved branches immediately. Recording a hook success schedules a coverage update.

Without a working event stream the board polls every five seconds. While active,
the overview refreshes every five seconds
and dependency evidence every 15 seconds. A failed ticket scan retries within
five seconds of completion. A failed or stalled scan raises a warning after
30 seconds. Successful publication clears it.

Recovery timeout is shared by all boards. Set it under App settings, alongside
scheduling. Clearing it restores the 300-second default. Older board recovery
overrides and individual refresh intervals are ignored.
