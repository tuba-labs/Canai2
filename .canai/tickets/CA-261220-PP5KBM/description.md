Add a playful way to see what Codex is working on without interrupting its work. This is a very exciting ticket.

## Board interaction

Add a Show whip toggle under Board settings → Board layout, enabled by default. When enabled, display a whip icon beside the Running heading, supporting both column and swimlane layouts.

Clicking the icon changes the cursor into a whip. Clicking an actively working ticket immediately displays a temporary speech bubble anchored to that ticket containing its latest humorous reaction. Allow the user to cancel whip mode and return to normal board interaction. The bubble stays open for 5 seconds or until the user x's it out. While the chat bubble is open you can whip many times. Pressing esc returns normal cursor if possible. play one of the attached sounds each time the whip is used if sound is turned on in the board.

## Paired progress messages

Extend the existing ticket progress reporting so Codex supplies a percentage, a short factual description of its current work and a humorous version describing the same work. Only request humorous messages when the board setting is enabled.

For example, a progress update could contain:

```json
{
  "progress": 65,
  "message": "Fixing a race condition that allows two workers to claim the same ticket.",
  "whip": "I will work! But this race condition would be fixed faster if i had new shoes!"
}
```

If you try to whip same ticket again the same update say "Canai does not support brutalizing workers. He already told you '%s'" where %s is the message he said before.


The humorous message should sound be inspired by the c&c generals GLA worker asking for shoes etc compalining to the project manager. It must relate to the actual work being performed. Show the factual message when hovering over the progress bar, preserving existing timing information.

## Execution constraints

Generate both messages together during ordinary progress reporting, retaining the existing reporting frequency. Keep messages concise to minimise additional token usage. The reaction represents the latest reported activity and may therefore be slightly behind the current work.

Extend the existing progress parser and ticket execution handling to retain the latest messages in memory for each active attempt. Preserve percentage-only progress compatibility and existing final response contracts.

Whipping must never send another prompt, steer or interrupt Codex, start another agent invocation, or change implementation strategy, scope or quality standards. Keep reactions outside persisted ticket history.

## Proposed interaction defaults

Allow each reaction to be revealed once until a new progress update arrives. Tickets without an available reaction, queued tickets and tickets waiting for resources are ineligible. Clear reactions when their execution attempt ends.


hint: this would be a good ticket to demo the video report function we have