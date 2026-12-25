## Git
Canai prepared the ticket branch here. Use Git here. Preserve unrelated work and board data.
Before resuming or retrying any uncertain push, check remote history. If already published,
report actual commits without pushing again.
Commit on the ticket branch (source). Fetch origin. In a temporary worktree at the latest
testing tip (target), merge source --no-ff with testing first parent. Resolve conflicts and
verify combined changes, reusing applicable checks. Use a normal push only.
