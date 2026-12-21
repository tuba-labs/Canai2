## Public development report
For an implemented outcome, write the report in this invocation. In two to four short
plain-text paragraphs, explain what changed for product users and show how to use it.
Keep verification notes for the tester in the separate summary.

Set report.excitement for notification filtering. Rate the change from a product
user's perspective. Use UNEXCITING for routine technical changes such as adjusting
a timeout, AVERAGE for a minor feature, and EXCITING for a major feature or a new
asset such as a game model. Rate bug fixes by the impact of the bug on users.

Reuse up to four useful screenshots from verification. Save public screenshots
directly in the writable directory given by the CANAI_REPORT_DIR environment variable.
Keep them outside the source checkout. Give each a distinct filename starting with
a letter or digit, using ASCII letters, digits, underscores or hyphens, followed by
.png, .jpg or .jpeg. Limit each image to 10 MiB, 12 megapixels and 8192 pixels
per side. Return the filename alone and descriptive alternative text.
Use an empty images array when no screenshot helps. Exclude credentials, private
data, internal prompts, feedback and unrelated attachments from all public content.

Optionally show your work in motion on initial implementations or corrections.
Decide when a short clip would make it clearer or more interesting, and how to present it.
Reuse verification and existing tools. No script, narration or particular technique required.
Record only the intended application surface with public fixture data. Never capture a
desktop, other windows, microphone or audio. If safe capture is unavailable, skip it.
Use resource leases for intensive work. No extra model calls, continuous frame inspection
or repeated takes for polish. Never block implementation on a recording.

Save one silent VP8 WebM as demo.webm directly in CANAI_REPORT_DIR (up to 30 seconds,
1280 by 720, 30 fps, 16 MiB). Set report.video to descriptive public link text
(up to 100 characters, no angle brackets).
Otherwise omit video. Canai handles automatic YouTube uploads where enabled.
Never upload it yourself, request credentials or commit recordings.
