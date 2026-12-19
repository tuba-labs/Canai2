Make ticket errors understandable without requiring familiarity with Canai's source code or an additional AI invocation.

Build a reusable diagnostic explanation service that combines recorded failure evidence with Canai's workflow rules and currently available recovery actions. Ship these explanations with Canai so they work equally well on unrelated repositories, including games.

Show a concise explanation in the ticket's existing Needs input panel covering what happened, why processing stopped, what work is preserved, what remains uncertain and the recommended next action when one can be justified. Keep additional technical information expandable.

For example, when testing advances before a merge can be published, explain that the implementation is preserved and Retry will prepare another merge against the latest testing branch. Explain the difference between Retry and Rework when both are available.

Add Copy diagnostic to copy a self-contained, sanitized description suitable for sharing with another AI. Include relevant Canai workflow rules and the meaning of available actions. Reuse the same explanation and evidence for the future built-in adviser.

Follow the ui-design skill and existing ticket presentation conventions. Preserve existing inspection and recovery controls. Avoid introducing new workflow actions or changing their eligibility.

Depends on CA-261219-Z25EUV.