Users frequently encounter “Reconnecting to Canai”, “Could not refresh the board” and “This investigation changed. Check the latest message.” during intermittent connectivity.

The investigation identified 46 Wi-Fi disconnections within approximately two hours on the host machine. Of 44 matched network recovery events, 38 exceeded Canai’s 4.5-second request timeout. Saved investigation records showed 35 completed attempts and no failed or stopped attempts during the examined period. This suggests that some apparent investigation failures are stale browser state or rejected submissions.

At testing revision ad8362a, a single failed availability check immediately marks Canai offline and suspends board polling. Investigation submissions use a conversation revision that can become outdated during an interruption. The server correctly rejects stale submissions with HTTP 409, but the browser does not explicitly retrieve the latest conversation in response.

Improve resilience to temporary network interruptions. Require consecutive failed background availability checks before declaring Canai offline. Continue safe board read retries during connectivity problems while respecting confirmed restart restrictions. Coordinate background availability checks across tabs where supported, with a reliable fallback.

On investigation reconnection or revision conflict, retrieve the latest authoritative conversation and reconcile the displayed messages, progress and available actions. Preserve unsent text, attachments and applicable review edits. Explain whether a request was rejected, remains unconfirmed or is already running. Allow the user to review the refreshed conversation before explicitly submitting again.

Preserve server-side revision validation, session renewal, restart admission, shared investigation streams, polling fallback and protection against duplicate submissions. Never automatically replay an uncertain write. Add credential-free diagnostics for failed requests and recovery timing.

Choose and document the consecutive-failure threshold and retry timing during design. Avoid speculative timeout increases. Wi-Fi hardware, driver and router changes, deployment infrastructure changes and unrelated cache optimization are outside scope.