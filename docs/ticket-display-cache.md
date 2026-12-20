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

A successful ticket journal close publishes that ticket under the writer lock.
Release pointers and batch receipts have separate publication hooks. Each
background scan remembers its starting publication and skips entries superseded
by commits, including deletions. Explicit refresh and incoming fast-forward
invalidate outstanding scans. Neither reconciliation nor reading a view changes
remote publication consent.

## Measurements and scheduling

Run `.\mvnw.cmd -Pmanual-integration '-Dtest=TicketCacheScaleIT#measure' '-DargLine=-Xmx3g' test`
on Windows. The opt-in fixture uses 300 active and 10,000 completed tickets,
with 16 and 26 files respectively. It includes category links, comments, two
goals, prompt and reply text, timing, transitions and archived test responses.
The generated tickets average about 28 KiB of text each. Fixture creation and
cleanup are outside the measurements. The test delays starting the archive
until 200 active polls have finished. It then polls the same session every
second during loading, both scans and search, checking for a 204 within the
4.5-second browser timeout. A separate concurrency test holds an archive
reader inside legacy ticket parsing while editing and archiving active tickets.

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
positive whole seconds in `.canai/board-settings.yml` under `cacheSeconds`.
Clear a field and save to restore its default. Shortening an interval applies
to elapsed time since the last pass. Open requests retain their pinned data.

By default, active and archived tickets get a full reload every hour, even
if their file stamps are unchanged. A full pass replaces the incremental
scan for that index when due. Product knowledge, Lessons and review counts
refresh separately every hour. Local writes and explicit refreshes still
publish immediately. Investigation summaries expire on the next list read
after an hour. Overview refreshes default to five seconds, manual test hook
checks to five seconds and passive Codex MCP inspections to five minutes.

By default, active scans wait five seconds after completion, matching the browser cadence
while leaving headroom for writes. Archive scans wait five minutes to limit
background filesystem load. They validate individual ticket trees independently
and publish changes together. The scheduler checks due work every second.
Dependency verification runs separately every 15 seconds. These intervals
apply even without remote history sharing.

The default warning threshold is 30 seconds without successful active
reconciliation. The threshold cannot precede the next scheduled active check.
For the longer archive cycle, only an outstanding pass counts. Each successfully
checked ticket shows the scan is advancing. A stalled or failed pass warns after
the configured threshold and a successful publication clears the warning. HTTP successes,
including 204 responses, never advance storage freshness.
