Add a **Retry failed (N)** button at the top of the **Needs input** column so users can recover multiple failed tickets after a shared outage or resolved problem without opening each ticket individually.

## Eligibility

Include every visible ticket with an enabled standard **Retry** action that requires no additional individual decision. This includes execution failures, invalid AI replies, merge failures and publication failures. Preserve eligibility when alternative actions such as Rework are also available.

Exclude tickets waiting for answers, approvals, AI test decisions, dependency resolution or mandatory recovery confirmation. Exclude active work, already queued retries and specialized actions such as Retry cleanup. Preserve all existing workflow and authorization safeguards.

## User experience

- Display the number of eligible visible tickets on the button. Keep it accurate when board filters change or automatic refreshes update the column.
- Prevent submission when no eligible tickets are visible.
- Show one confirmation dialog listing the eligible tickets by ID and title before queueing anything. Explain that retries may consume agent tokens.
- Allow cancellation without changing any tickets.
- Show live progress and a completion summary identifying queued, skipped and failed items, with reasons for unsuccessful items.

## Processing and safety

Capture the confirmed tickets, their versions and their failed attempt identifiers. Revalidate each independently against current records under the ticket lock. Skip changed or newly ineligible tickets and continue processing the remaining confirmed tickets. Never add newly eligible tickets to an existing confirmation.

Reuse the existing `retryExecution` and `retryInvalidReply` operations and their recovery checks. Preserve publication-specific retry behavior, retry history and normal worker scheduling limits. Reuse the board's existing bulk action progress and feedback mechanisms where appropriate.

Keep individual ticket actions available and unchanged. Bulk retry must never implicitly approve a decision, request repairs, initiate rework or bypass recovery requirements.