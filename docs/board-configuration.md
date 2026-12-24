# Board configuration and recovery

Use **Board settings** and **Prompt templates** as usual. The independent
`canai-board` checkout holds these files under `.canai` alongside tickets
and knowledge.

* `board-settings.yml` holds board preferences, the testing branch, explicit
  engine selections, layout, ticket defaults and cache lifetimes.
* `appearance.yml` holds the theme, tab image and Needs input preference.
* Each editable `prompts/<name>.md` travels with its reviewed bundled text
  in `prompts/.baselines/<name>.md`. Reset removes both. The recipient then
  uses its own current app prompt or the bundled version.

App defaults, registration, machine paths, credentials, authorizations, hook
commands, permissions, private templates and investigations stay local.
Changing a testing branch setting does not create a branch or move a Git ref.

## Shared prompt instructions

In **Prompt templates**, open `common-instructions.md` to edit the guidance shared by
design, feature tests, implementation, resume and Micro. A board can override the app
version independently of its other prompts. Use **Edit common instructions** from any
of these templates to open the fragment in the same settings scope.

Canai inserts the fragment at `${commonInstructions}`. Existing overrides opt in by
adding that placeholder where the shared guidance belongs. Remove any local copy of
the same guidance. Changes apply to the next rendered prompt.

The fragment can use ticket placeholders. Canai places the reply schema before the
first data placeholder in the combined text. Ticket contents stay literal. To show the
placeholder itself, write `$${commonInstructions}`. The fragment has no separate agent,
permissions or reply. On boards with knowledge disabled, Canai omits the fragment’s
`## Board knowledge` section up to the next level-two heading.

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
