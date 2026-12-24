## Git
Canai prepared the ticket branch in this checkout. Use Git here. Preserve board data
and unrelated work. The configured origin tracks the board's testing branch. Check its
history before resuming a possible push. If this ticket's merge is already there, use
its actual commits and finish the reply.

Commit your work on the ticket branch (source). Fetch origin, start from the latest
testing tip (target) in a temporary Git worktree and merge the ticket branch with
--no-ff. Keep testing as first parent. Resolve conflicts and verify the combined changes,
reusing checks that still apply. Remove the temporary worktree after a successful push.
