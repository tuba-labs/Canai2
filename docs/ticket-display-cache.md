# Board and history reads

A request pins one immutable publication with `TicketGitRepoStorage.display()`.
Its active and archived maps share unchanged entries. A move replaces both maps
in one volatile write. The repositories reuse their normal child identity checks,
sorting and pagination over parsed records and directory metadata. Attachments
and report images keep only metadata. Their download routes open the live files.

On open, directory names reserve IDs in both locations. Active records load first.
History queries requiring the complete archive report temporary unavailability
until the first background archive pass finishes. Commands, workers and ID
allocation always use the live store and its existing locks.

Board polls reuse a separate overview for settings, investigations, prompt
notices and navigation. Each request still computes the current session's
revision, progress and worker state. A dedicated Spring timer dispatches reads
so a slow worker queue scan cannot delay scheduled refreshes. Dependency
evidence is keyed by merge records and checked against the current links.
Workers obtain fresh Git evidence before acting.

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
through first active cards took 2.309 seconds. The table shows one run of the
controller and session comparison with unrelated services stubbed. Latency
excludes network and browser time. All 533 unchanged polls returned 204.

| Operation | Duration | Concurrent polls | Slowest poll |
| --- | ---: | ---: | ---: |
| Load history | 92.091 s | 91 | 2.565 ms |
| Check active tickets | 0.753 s | 1 | 2.003 ms |
| Check archived tickets | 38.699 s | 39 | 1.998 ms |
| Search both indexes without a match | 1.908 s | 2 | 0.990 ms |

The 200 polls before loading history took 0.697 ms at the median and 1.347 ms
at p95. Another 200 after the search took 0.176 ms at the median and 0.217 ms
at p95. An earlier development run took 1.203 s for an unchanged active scan
and 56.862 s for an unchanged archive scan. Allow for filesystem variability.

Used JVM heap after requested GC was 14,443,472 bytes before opening the store,
32,592,680 with active cards and 538,342,504 with history. The increase was
499.6 MiB. The measurement covers retained heap. Peak allocation and process
RSS were outside the measurement.
The fixture's prompt bodies are below 64 Ki characters. Large archives with
much longer messages could otherwise add gigabytes. Archived request and
response bodies of at least 65,536 Java characters use lossless compression
in memory. Exchange listings use their headers without inflating the text.

Active scans wait five seconds after completion, matching the browser cadence
while leaving headroom for writes. Archive scans wait five minutes to limit
background filesystem load. They validate individual ticket trees independently
and publish changes together. The scheduler checks due work every second.
Dependency verification runs separately every 15 seconds. These intervals
apply even without remote history sharing.

A board warns after 30 seconds without successful active reconciliation.
For the longer archive cycle, only an outstanding pass counts. Each successfully
checked ticket shows the scan is advancing. A stalled or failed pass warns after
30 seconds and a successful publication clears the warning. HTTP successes,
including 204 responses, never advance storage freshness.
