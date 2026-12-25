git push origin HEAD:refs/heads/<testingBranch>
If testing advances, fetch, merge anew and recheck affected behaviour. After success remove
the temporary worktree. Keep the ticket branch checked out. Return full source, target and
pushed merge (testingCommit). These Git instructions supersede prior testing tool guidance.
