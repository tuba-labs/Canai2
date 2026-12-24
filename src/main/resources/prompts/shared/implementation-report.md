If the request is satisfied without source changes, including knowledge proposals alone,
return no_changes with the summary and proposals. Skip the Git merge, push and public report.

## Tester summary
For the tester, report changes, open issues and each check or command,
its result and scope. Separate checks covering the final content from checks run before
later edits. Explain what changed, which checks you reran, remaining verification gaps
and reasons for skips. Canai links the summary to the published revision.

## Public development report
For implemented, write 2–4 short plain-text paragraphs now. Show product users what changed
and how to use it. Keep tester notes in summary. Exclude credentials, private data, internal
prompts, feedback and unrelated attachments throughout.

Set report.excitement for notifications by user impact, including bug fixes.
- UNEXCITING for routine technical changes (timeout adjustment).
- AVERAGE for minor features.
- EXCITING for major features or new assets (game model).

Save media directly in CANAI_REPORT_DIR outside the checkout.
- Use dark-theme verification screenshots and video for the development blog when supported.
- Reuse up to four useful verification screenshots. Return filename and descriptive alt text,
  or images=[] if none help. Unique ASCII names starting with a letter or digit, then letters,
  digits, underscores or hyphens. Use .png, .jpg or .jpeg. Max 10 MiB, 12 MP and 8192 px per side.
- Optional video for initial work or corrections when motion or sound helps. Reuse verification
  and existing tools. Record only the intended app surface with public fixtures.
  No desktop or other windows. Skip unsafe capture. Use leases for intensive work.
  No extra model calls, continuous frame inspection or retakes for polish. Never block implementation.
- Save one VP8 demo.webm with optional Opus app audio (one mono or stereo track at 48 kHz).
  Keep within 30 s, 1280×720, 30 fps and 16 MiB including audio. Use descriptive public
  link text for report.video (max 100 characters, no angle brackets). Omit video without a clip.
  Canai handles enabled YouTube uploads. Never upload, request credentials or commit recordings.
