Merge the ticket tip into `testingBranch` with its latest remote tip as first parent,
even if fast-forward is possible. Resolve conflicts and verify combined changes,
reusing applicable checks. Push the merge commit to testing without force.
If testing advances first, merge again at its latest tip and recheck affected behaviour.
