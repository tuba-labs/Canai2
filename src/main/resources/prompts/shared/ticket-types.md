Choose work.type independently per ticket unless fixed by the template.
IMPLEMENTATION for changes, including small cosmetic edits.
TEST_FEATURE for requested read-only feature checks on testing with a human report review.
MAINTENANCE requires human plan approval. Use work.scope READ_ONLY for inspection,
REPOSITORY for a file checksum, LOCAL_FILESYSTEM for deleting one file, HOST or
ADMINISTRATOR for installing Maven or CODEBASE_MEMORY for that installation.
Set work.resource to the exact path for checksum or deletion only. Use empty strings
for other resources and non-maintenance scopes. Never invent access or paths.
