# Investigation downloads

In an investigation with a managed MCP-capable engine, ask for
a binary test sequence or a text copy of the visible discussion. For example,
“Attach a 2 MiB file that repeats the bytes 0 through 255.” Open the download
below the completed answer. The same links work after reopening or archiving
the investigation. Older text and Base64 downloads keep their original links.
If the engine cannot generate the requested file, it should explain the
limitation and continue answering. New answers cannot attach inline content.

Regular and category chats can generate downloads. A read-only conversation
about a private ticket gets only the generator and media lookup, with no board tools or
publication access. Its files stay with the local conversation. YOLO execution,
interviews and ticket requests do not receive these tools.

## One-time shell commands

Ordinary Codex investigations start read-only. Permitted inspections run
directly. If verification needs more access, the agent can ask in chat to
run one command on the Canai server. For example, it can request a manual
launch of Roblox Studio without a Studio MCP connection or YOLO mode.

Review the purpose, the full command with its arguments and the working
directory. A leading `~` stands for the server account's home directory.
Keep private details out of requests. Canai declines incomplete requests
and those it detects as sensitive. It never asks you to approve a partially
hidden command.

Anyone with board access, including remote users, can choose **Allow once**
or **Decline**. The first valid response wins. An allowed command can change
files, send data or start processes as the server account. Those effects
can persist after the investigation ends. Repeating the command needs a new
approval. A declined command doesn't run or retry automatically.

Chat continues after either decision. Check the answer for what ran and
what remains unverified. Stopping or finishing clears unanswered requests.

## Connected tools and temporary downloads

In ordinary Codex investigation chat, ask for one action, such as generating
one crowd chant. If the tool requests confirmation, check the tool, action
and any quoted cost. **Allow once** can spend credits or use a connected
account. **Decline** refuses the request. Anyone with board access can
respond. The first response wins and the conversation continues. Stop
discards pending requests. There is no need to enable YOLO.

Open a temporary download in the answer promptly. The browser goes to the
provider. Canai keeps signed destinations in memory for up to 24 hours and
retains the latest 100 per conversation. The provider can expire a link
sooner, and restarting Canai clears the links. Saved discussion and exports
contain only references. The download does not create a Canai attachment.

## Images and video

Ask the chat to generate and attach an image or a short video. Availability
depends on the engine and its tools under read-only permissions. Generation
and image analysis still incur usage. The reply contains short references
regardless of media size. Open the image preview or use the player controls
below the reply. Each file has its own download link.

Canai reads the saved PNG from a completed Codex image generation event
in the current thread and turn. A completed MCP tool can also supply an
image block or an embedded binary resource. Canai never follows tool URLs
or paths from tool text. Supported images are PNG, JPEG and GIF up to 12 MP
and 8192 pixels per side. Video uses VP8 WebM up to 30 seconds, 1280 by
720, 30 fps and 16 MiB with optional Opus audio.

After generation, the engine calls `list_media` without arguments to get the
verified names, IDs and sizes in generation order. Only selected references
are saved. An unavailable or invalid file is omitted from the completed
answer. The engine's own file retention policy still applies to originals.

## Generation

The final reply describes each requested download in `files`. Canai checks
the reply before generating the files. Each entry needs a portable filename.
The producer accepts no filesystem, command or network inputs.

* `{"name":"sequence.bin","format":"SEQUENCE","byteCount":2097152}` writes
  the requested number of bytes. Optional `start` and `step` are integers
  from 0 through 255, defaulting to 0 and 1. Addition wraps modulo 256.
* `{"name":"discussion.txt","format":"DISCUSSION"}` writes UTF-8 text from the
  conversation at turn start, including the request itself. It uses the same
  redaction as discussion search and excludes prompts, progress, tool traffic
  and attachment contents. Review the text before sharing.

For images and videos, use the exact `name` and `fileId` from the read-only
`list_media` lookup. Only the current attempt can collect them.
Canai streams the selection into the investigation
and assigns each saved attachment a fresh ID. The browser uses the usual
investigation download route. Use the saved attachment in a follow-up or
select it when creating a ticket from a regular investigation. The ticket gets
an independent copy and new references, so deleting the chat leaves the ticket
intact. Git-backed tickets accept files up to 50 MiB each. If a file is larger,
remove it from the selection or use a smaller file. The original stays in chat.

## Capacity

Set positive integer byte counts in the application's Spring configuration.

| Property | Default | Scope |
| --- | ---: | --- |
| `canai.exports.file-bytes` | 16777216 | 16 MiB per file |
| `canai.exports.run-bytes` | 33554432 | 32 MiB per attempt |
| `canai.exports.temporary-bytes` | 67108864 | 64 MiB shared across active attempts in one process |

Each attempt can generate up to ten files. Unselected outputs count toward
the generation limits. Canai checks the file and total limits again before
collecting the selection.

Temporary output bytes are reserved in memory as they are produced. A rejected
export releases its allocation and returns no ID. Chat can continue without
the file. Completion, failure and cancellation release the attempt's buffers.
A process restart drops all buffers. If copying into an answer was interrupted,
the normal recovery of that investigation removes the incomplete attachments.
Only completed answers expose downloads.
