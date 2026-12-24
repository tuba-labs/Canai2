Push the verified merge with git push origin HEAD:refs/heads/<testingBranch>.
If testing advances, fetch, merge against the new tip and recheck affected behaviour.
Use a normal push only. Keep the ticket branch checked out when you finish.
Report source, target and the pushed merge as testingCommit. If confirmation is lost,
check remote history before retrying. These Git instructions supersede older testing
tool instructions in repository files, board templates and prior conversations.
