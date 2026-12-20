Give the implementation agent the freedom to show off its work through short videos whenever it believes motion would make a change more interesting or easier to understand. Examples include gameplay, animations, physics simulations and interactive demonstrations. The agent decides whether a video is worthwhile and how to present it.

The development blog documents work in progress, including mistakes and corrections. Publish supplied videos automatically when the corresponding implementation enters manual testing. There is no human approval step or artistic quality gate.

## Agent behaviour

Extend the existing public implementation report and its prompt instructions to support optional video alongside text and screenshots. Support both initial implementations and corrections, preserving compatibility with historical replies.

Encourage agents to reuse verification activities and existing application capabilities. Allow creative freedom without requiring narration, a presentation template or a particular recording technique. Avoid additional model invocations, continuous frame inspection and repeated attempts to perfect recordings. Use existing resource leases for intensive operations.

## Configuration and publication

Extend the board's Development blog settings with explicit opt-in for automatic YouTube publication, channel authorization and visibility settings. Follow the existing settings design and repository-bound publication configuration. Keep authorization credentials outside Git, agent prompts and ticket history. Meet YouTube's applicable authorization, consent and upload configuration requirements.

Canai owns uploading through the YouTube Data API. Upload eligible recordings automatically and add a descriptive YouTube link to the corresponding iteration of the GitHub Pages article. Include a link back to the article in the video description. Preserve earlier recordings when corrections introduce new ones.

Keep video delivery independent from implementation, merging and ordinary blog publication. Persist delivery state, recover interrupted uploads, avoid duplicate videos and update previously published articles when their video becomes available. A video-only update must not produce duplicate blog announcements.

## Safeguards

Capture only intended public application content. Exclude unrelated desktop activity, microphone input, credentials and private information. Validate recording files and establish reasonable duration, size and resource limits. Keep video binaries outside Git and clean up temporary recordings when no longer needed.

Missing recording capabilities, invalid video files and delivery failures must never invalidate an otherwise successful implementation. Make operational failures visible and retry recoverable delivery failures independently.

Leave the exact supported video formats, recording tools, resource limits and metadata defaults to design. Document setup and recovery procedures. Use offline test doubles for YouTube and other external services.