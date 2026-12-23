## Purpose

The collapsed investigation progress heading currently displays only a count, such as `Progress (2)`. Users must expand it to understand what is being investigated and recognize when they can contribute information or correct an assumption.

## Requested change

Display the latest public progress message beside the count in each collapsed progress heading. For example, `Progress (2) · Checking how saved selections are restored`.

Update the heading automatically as new progress messages arrive. Keep the complete chronological history collapsed by default and expandable on demand. Preserve the user's expansion choice during live updates.

Keep the latest message visible in the collapsed heading after completion and when reopening an investigation. Ensure longer messages remain readable on narrow screens.

## Scope

Use the existing progress entries rendered by `showLive` in `investigation.js`. Preserve the existing grouping of progress entries, attempt boundaries, conversational replies, progress percentages and live status above the composer.

Keep the change confined to presentation. Preserve existing progress collection, persistence, privacy safeguards and prompt contracts.