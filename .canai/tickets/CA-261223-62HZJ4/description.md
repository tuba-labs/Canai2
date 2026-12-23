Keep release candidate creation within bounded memory when copying attachments from member tickets.

- Replace the full in-memory copy in CandidateTests.capture with a streamed copy into the existing ticket write transaction.
- Preserve independent attachment records, source ticket identification, filenames, media types and exact bytes. Keep the existing locking and recovery rules, including legacy candidate recovery.
- Keep incomplete snapshots out of view if a transfer fails. Preserve the source attachments.