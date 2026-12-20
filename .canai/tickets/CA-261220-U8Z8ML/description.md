## Problem

A ticket can remain in In progress indefinitely even when the scheduler refuses to process it and a person must intervene. BoardController currently collects dependency decisions separately from the attention information used to populate Needs input. This can result in a misleading waiting-for-worker label alongside a blocking checkout warning.

## Required behavior

Use the existing derived Needs input column for running tickets that cannot continue without human intervention. Include unresolved checkout and dependency problems, unsafe recovery conditions, failed refreshes and exhausted automatic recovery attempts.

Keep the underlying RUNNING status and workflow step intact. Distinguish actionable blockers from ordinary dependency waiting, active processing, available automatic recovery and normal worker or resource queues.

Show a concise explanation on the board card and ticket details, identifying the affected prerequisite where applicable. Clearly communicate what happened, whether automatic recovery was attempted and what the user can do next. Offer Refresh from testing directly when it is applicable and safe. Preserve existing interview, error, advice and cancellation controls where available.

Keep board placement, displayed progress, worker counts and available actions consistent as blockers appear or disappear. Revalidate actions against current ticket and workspace state. Account for dependency changes that occur without a ticket metadata update.

Use the existing board presentation and attention conventions. Keep controls accessible and usable on narrow screens. No new persisted lifecycle status is required.