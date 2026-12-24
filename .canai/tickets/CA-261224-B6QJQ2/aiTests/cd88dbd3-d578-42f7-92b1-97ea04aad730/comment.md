RepositoryContextsTest used the largest integer ceiling and a 96000-byte prompt in a 128000 window.
Observed: The request skipped inheritance to reserve working space.