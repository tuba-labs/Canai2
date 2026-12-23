# Investigation downloads

In a non-private investigation using a managed board MCP connection, ask for
a binary test sequence or a text copy of the visible discussion. For example,
“Attach a 2 MiB file that repeats the bytes 0 through 255.” Open the download
below the completed answer. Small inline attachments still work with other
engines. Private conversations, interviews and ticket requests do not receive
the generation tool.

## Generation

The harness calls `generate_attachment` during the turn. A portable display
name is required. The producer has no filesystem, command or network inputs.

* `{"name":"sequence.bin","format":"SEQUENCE","byteCount":2097152}` writes
  the requested number of bytes. Optional `start` and `step` are integers
  from 0 through 255, defaulting to 0 and 1. Addition wraps modulo 256.
* `{"name":"discussion.txt","format":"DISCUSSION"}` writes UTF-8 text from the
  conversation at turn start, including the request itself. It uses the same
  redaction as discussion search and excludes prompts, progress, tool traffic
  and attachment contents. Review the text before sharing.

The tool returns `fileId`, `name` and byte `size`. The answer selects each
download by the returned `fileId` and exact `name` in `files`. Only the current
attempt can collect it. Canai streams the selection into the investigation
and assigns each saved attachment a fresh ID. The browser uses the usual
investigation download route.

## Capacity

Set positive integer byte counts in the application's Spring configuration.

| Property | Default | Scope |
| --- | ---: | --- |
| `canai.exports.file-bytes` | 16777216 | 16 MiB per file |
| `canai.exports.run-bytes` | 33554432 | 32 MiB per attempt |
| `canai.exports.temporary-bytes` | 67108864 | 64 MiB shared across active attempts in one process |

Each attempt can generate up to ten files. Unselected outputs count toward
the generation limits. A reply selecting generated files must fit the file
and total limits including any inline files. Inline-only replies keep their
existing limits.

Temporary output bytes are reserved in memory as they are produced. A rejected
export releases its allocation and returns no ID. Chat can continue without
the file. Completion, failure and cancellation release the attempt's buffers.
A process restart drops all buffers. If copying into an answer was interrupted,
the normal recovery of that investigation removes the incomplete attachments.
Only completed answers expose downloads.
