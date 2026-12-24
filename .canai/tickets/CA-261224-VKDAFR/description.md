When a user reconnects a repository on another computer, restore the board’s published settings and custom prompt templates from its independent `canai-board` branch alongside tickets and knowledge. Keep source, testing and release branches untouched.

Use the existing Board settings and Prompt templates editors. Store explicit board overrides, including general preferences, testing branch, board defaults, layout, appearance and cache lifetimes. Never copy resolved app defaults into board overrides. Store board prompt overrides as Markdown, with their corresponding reviewed defaults in `prompts/.baselines`. Preserve validation, review decisions and the ability to reset to current app or bundled defaults.

Have `BoardSettingsStore`, `BoardAppearanceService` and `BoardPromptManager` read and write board-scoped data in the board data checkout. Use `BoardTree` and `BoardSynchronization` to checkpoint only known files and complete edits, including paired prompt and baseline changes. Concurrent edits, interrupted multi-file saves and divergent histories must not silently overwrite either copy or publish a partial configuration.

On upgrade, automatically import existing local board settings, appearance, prompt overrides and review state once. Preserve the originals for recovery. Reopening the board must not undo later edits or resets. Resets must also survive an application restart.

Keep local commits usable offline and retain pending changes for retry. Publish only through existing per-board Git sharing: the local `share-board-history.txt` must contain the exact repository URL registered in `settings.yml`. Make clear that anyone with repository read access can read published settings, custom prompts and earlier revisions. Disclose this before publishing existing local overrides for the first time, even on boards that already share history.

Keep credentials, machine paths, app-wide configuration, board registration, sharing consent, executable hooks, permissions, private ticket templates, investigations and external service authorizations local.

Validate incoming configuration on initial connection and later updates. A checkout must never authorize sharing, grant local privileges or trigger unreviewed commands. Protect agent instructions and automation from untrusted changes. Preserve the last usable configuration on conflicts or invalid data. Keep both conflicting copies and explain how to resolve them in Problems. Refresh affected settings and prompt consumers after accepted changes.

Verify with isolated fixtures and a fresh registration against a disposable Git remote. Update storage and migration guidance.