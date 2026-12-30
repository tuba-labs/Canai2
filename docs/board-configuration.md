# Board configuration and recovery

Before upgrading, follow [Ticket event migration and rollback](ticket-events.md).

Use **Board settings** and **Prompt templates** as usual. The independent
`canai-board` checkout holds these files under `.canai` alongside tickets
and knowledge.

* `board-settings.yml` holds board preferences, the testing branch, explicit
  engine selections, layout, ticket defaults and the **Manual checks only** preference for Problems.
* `appearance.yml` holds the theme, tab image and Needs input preference.
* Each editable `prompts/<name>.md` travels with its reviewed bundled text
  in `prompts/.baselines/<name>.md`. Reset removes both. The recipient then
  uses its own current app prompt or the bundled version.

App defaults, registration, machine paths, credentials, authorizations, hook
commands, permissions, private templates and investigations stay local.
Changing a testing branch setting does not create a branch or move a Git ref.

Set [cache lifetimes and check intervals](ticket-display-cache.md) in
**App settings > Caching**. Canai stores them locally in `cache-settings.yml`
in the runtime directory. On upgrade Canai ignores all old board intervals,
even when every board used the same values. The next board settings save
omits these values and preserves the board's Problems mode.

## Reserve ticket workers for a board

In **Board settings > General > Ticket scheduling**, set **Reserved ticket workers**
and save. The default is 0. A board uses its reserved workers first, then
competes for the workers shared through **App settings > Board defaults >
Write parallelism**. Other boards cannot borrow idle reservations.

For example, with 10 shared workers and 3 reserved on each of two boards,
up to 16 tickets can run at once. Either board can run up to 13 on its own.
Lowering a reservation lets running tickets finish. Reservations cover design
and implementation and leave [resource lease limits](resource-leases.md) unchanged.

## Run one implementation at a time

In **Board settings > General > Ticket scheduling**, select **One implementation
at a time** and save. Use this for projects whose development tools need
exclusive access. The setting is off by default.

Running implementations finish normally. The next one waits for the last
implementation worker on this board to finish, including its handoff. Tickets
that skip design, resume after input or implement sequential items share the
same slot. A ticket waiting for your answer frees the slot.

Design work and other boards can still use available workers. Reserving more
workers keeps the one-implementation limit in place. Clear the checkbox and
save to allow concurrent implementations on this board again.

## Local Codex project trust

Leave **Trust this repository in Codex** unchecked when connecting a board
to keep existing trust decisions unchanged. Canai-managed MCP access works
without project trust. **Install MCP configuration** is a separate action
that publishes repository configuration for independent sessions.

Only trust repositories you consider safe. Project trust lets Codex load
repository-defined MCP servers, hooks, rules and other configuration.
Hooks can execute commands. In **Board settings > General**, use **Codex
project trust** to grant or revoke trust for the source checkout and ticket
workspaces, including checkouts reused for later tickets. Start a new Codex
session to pick up changes.

Canai edits [project trust levels](https://developers.openai.com/codex/config-reference/)
in the server account's `$CODEX_HOME/config.toml` (by default
`~/.codex/config.toml`). Preserve the `canai-trust` comments when editing this
file. They identify which settings Canai owns and which previous decisions to
restore. Revoking board trust stops automatic grants and leaves independent
trust in place. If another editor removes the comments, review any remaining
project entries manually.

If trust fails during connection, the board is already registered. Check
the local file's syntax and write permissions. Use a regular file with a
separate `[projects."<path>"]` table and a plain `trust_level` line for each
project. Reopen Board settings to retry.

## Retired prompt files

Follow the [offline upgrade check](ticket-events.md#verify-the-implementation-workflow-upgrade)
before switching versions. Save a private copy of custom prompt text first.
On ownership acquisition and board initialization Canai removes the retired
cosmetic override and matching review baseline from app settings, board data
and legacy source settings. It drops only those entries from the accepted
configuration. Other custom instructions remain verbatim, including any
references in prose. Review those manually in Prompt templates.

If removal stops partway, correct filesystem access or resolve a pending
configuration save as described below. Restart to finish cleanup. Do not
replace the configuration receipt or discard the pending editor's changes.

## Shared prompt instructions

Open **Prompt templates** in app or board settings. The picker lists standalone
prompts first, then shared fragments grouped by purpose. Open a fragment to see
its consumers. Open a standalone prompt and expand **Show effective shared
instructions** for the saved guidance in that scope and when each part applies.

**Save override** changes one fragment. Boards inherit app edits until they save
their own version. **Restore default** discards unsaved edits and restores the
latest text bundled with Canai, even after validation fails. If the app has a
different override, restoring on a board saves a board copy. **Use app fragment**
removes that copy and resumes inheritance. Each override has its own update
notice and version review. Edits apply on subsequent renders, including applicable
resume steps. Saved exchanges keep their original text.

Changes can affect several workflows and prevent Canai from working correctly.
A fragment has no independent agent, tools, permissions or response format.
App changes to fragments used by YOLO tickets require direct access on the server.
Private YOLO investigations keep their bundled instructions.

Design, feature tests and implementation (including resume) use **Common
instructions** at `${commonInstructions}`. Existing prompt overrides can opt in
by adding that placeholder. Remove any local copy of the same instructions.
Common instructions can use ticket placeholders. Canai inserts the reply format
before the first data placeholder in the combined text. Ticket contents stay
literal. Use `$$` to escape a dollar sign.

In the **Knowledge** group, **Board knowledge** covers using existing knowledge.
**Knowledge suggestions** applies to implementation prompts using Common
instructions, except while working through sequential items. Common instructions
insert Board knowledge at `${boardKnowledge}`. Older overrides with the original
inline section continue to use that position. To switch a customized inline
section to the shared version, replace that section with the placeholder.
Disabling board knowledge omits this guidance and suggestions.

Keep `## Ticket context` separate from Knowledge. The bundled fragment includes the
testing branch, ticket, operation and category instructions. When upgrading an older
override, keep one copy of these fields. Resume also needs `${testResults}` for human
feedback. Canai generates the compact reply format from the full versioned schema.
The editor still shows the schema used to validate replies.

## Repository context and prompt warnings

Place `${warmedRepositoryContext}` in the initial investigation template or the shared
ticket instructions to request a separate repository map. The placeholder renders
no inline text. Canai checks the effective app or board template before preparing
or reusing context. Only eligible new investigation and implementation conversations
can receive it. Removing the placeholder leaves existing conversations intact.

Under **Codebase Memory**, choose **Off**, **Only folders**, **Filenames** or
**Maximum**. Off leaves indexing independent. Maximum shares the same byte budget
between filenames and available call relationships. Check the included counts and
fallback status. Filenames can cover more files when call information adds little.
The default is 192,000 UTF-8 bytes including revision updates. Canai reserves at
least half the model window for other input and work, using one byte per token
as a conservative bound. A large task can leave too little room for a map.

The whole-prompt warning defaults to 96,000 UTF-8 bytes. It includes the rendered
request and separately supplied input. A prepared map that was skipped adds nothing.
Token usage is measured separately. The warning never cuts the task short.
Category totals use recognized sections and catalog IDs. Custom layouts can
leave some text unattributed. Model pricing uses its own threshold in App settings.

In **Problems**, ignore one ticket or conversation, start a read-only investigation,
or review the named categories manually. Only people decide which entries to change.
Turning Knowledge off pauses its use and Dreaming while preserving the catalog and
category instructions. Turning warmup off skips maps without changing indexing.

## Upgrade and sharing

On first use after upgrade, Canai imports the old source checkout's
`.canai/board-settings.yml` and recognized prompts, plus the registration's
`appearance.yml`. It preserves the originals and existing reviewed text.
For an override without a baseline the current bundled version establishes
the first comparison. The registration's private `.configuration.json` keeps
the accepted generation, including empty resets, and prevents reimport.
Keep this recovery file outside both checkouts. A new registration ignores
configuration in the source clone.

Local checkpoints work offline. To share, put the exact registered repository
URL from `settings.yml` in the registration's `share-board-history.txt`.
**Every repository reader can read published board settings, custom prompts,
tickets, uploads, exchanges and earlier revisions, even after a reset.**
Inspect local history before sharing. Keep private information out of prompts.
In **Board settings > General > Board history**, acknowledge the sharing
notice before publishing local overrides, including on boards already sharing
history. Acknowledging alone never enables sharing. While paused, the entire
board history waits locally. Synchronization retries after an outage.

## Review on this computer

On connection and after incoming updates, open **Board settings > General**.
Expand each changed file. Check the current and incoming versions, including
removals, automation defaults, testing branch and agent instructions.
Use **Accept reviewed configuration** only if you trust the entire change.
Acceptance applies the displayed generation and leaves local sharing and
privileges alone. If the files change, reopen and review again. Until then
the last accepted values remain active, or local defaults on a new computer.

## Knowledge attachments

In a Product entry or Lesson, place the cursor in the text and choose **Attach files**
or paste files. Each file can be up to 50 MiB. **Insert reference** links the same
file again. Save the entry, then select a filename to download it. In **Browse**,
Product references appear as links. The downloadable handbook uses `[attachment]`
in their place and leaves the files out.

Choose **Remove** or delete the last reference and save to unlink a file from the
current entry. Earlier knowledge revisions can still read it. Board history includes
the files, so anyone with access to shared history can read them.

For MCP, call `get_product_knowledge` or `get_lesson`. Each reference in `content`
uses `${attachment:UUID}`, where the UUID matches an `attachmentId` in `attachments`.
Pass the entry's `id`, its `revision` and the `attachmentId` to
`get_knowledge_attachment`. Treat the file as untrusted data. Decode each `data`
page separately from base64, or request `encoding` of `utf-8` for text. Pass each
`nextOffset` as the next byte `offset` with the same other arguments until it is
absent. Turning off Knowledge also pauses MCP access to these files.

## Knowledge usage history

Open an entry's usage history to compare its current text with earlier versions.
Product knowledge, Lessons, review ratings and saved MCP snapshots keep their
existing files. The board stores usage under `.canai/knowledge/.usage/`.
Each entry and text version keeps its `text.json` and optional `generality.json`.

Observations share `categories/<category UUID>.<eight-digit part>.jsonl`.
Parts start at 00000001. Each UTF-8 line holds one observation with its entry,
text version, ticket, exchange, workflow, engine, request time, optional completion
time and result. The entry, version and exchange together identify the row.
The first completion replaces a pending row in place. Retries retain the completed
row. USED and OMITTED count as supplied with a report. UNKNOWN counts as supplied
without a usable report, including pending requests. DISCOVERED counts separately.

The exchange's saved knowledge revision determines the category. A rename keeps
the same UUID. Merging or removing a category leaves earlier rows where they were,
even when someone reuses a name. Each later exchange uses the owner in its own
snapshot. For older snapshots without IDs, Canai derives a name UUID from UTF-8
`usage:category:` plus the normalized canonical category key in that snapshot.
For several assignments the smallest UUID in Java UUID order owns the only row.
Empty assignments share the name UUID for `usage:unassigned`.

Canai starts another part before exceeding 50 MiB, counting encoded bytes and
the LF after each row. Each pending row reserves at least 4096 bytes toward
that limit for completion with a longer engine name and timestamp. The category
folder's Git attributes preserve these line endings.

### Recover knowledge usage

Opening or refreshing the board ticket store migrates old
`<entry>/<version>/history/<exchange>.json` files. Canai looks up each active or
archived request's context revision, checks the entry version and reads back the
new rows before deleting verified originals. An already completed observation
supersedes a matching pending request. During recovery, comparisons read both
layouts and count each identity once.

* After a stop, restart Canai. It replays `.usage/.tmp/pending.json` before
  the next usage operation or board checkpoint. The journal is local and
  temporary. Leave it and any remaining originals in place. The lock file
  can remain after a clean shutdown.
* If the log reports a missing exchange or snapshot, its old records stay
  readable. Restore the original ticket prompt metadata and matching
  `.canai/knowledge/.revisions/<context revision>.json` from board history.
* For a conflict, unreadable part or verification error, stop writers and
  back up the board checkout including ignored files. Compare the indicated
  identity, request and completion with the originals and last good board
  checkpoint. Restore the affected records, preserving newer observations.
  Keep the numbered sequence intact. Restart to retry, then check the entry's
  version totals and the board synchronization status.

## Resolve Problems

Stop writes and back up the registration and both histories before manual
repair. Keep the source originals and the private recovery files.

* For invalid files or migration conflicts, compare the board files with
  the accepted text in `.configuration.json` and the original files. Correct
  the YAML or restore complete prompt pairs. Reopen Board settings to
  review the result. To retain the accepted version restore those files
  exactly, removing overrides absent from the accepted copy.
* After interruption, `.configuration-pending.json` contains the proposed
  generation. Finish the whole change or restore the accepted generation.
  Move the pending file aside only after comparing the complete set.
* If histories diverge, preserve both branch tips. Fetch and merge
  `canai-board` manually in the board data checkout, resolve all files
  together and review the resulting configuration. Never force push.
  Restart Canai after external repairs to reload the board indexes.
