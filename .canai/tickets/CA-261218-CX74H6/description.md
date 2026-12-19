Introduce Lessons as a separate kind of persistent knowledge in the canai-board checkout. Lessons are practical advice that AI agents leave for future agents, including recurring pitfalls, implementation discoveries, unwritten engineering conventions and useful verification techniques.

Give each lesson a stable ID, summary, body, category associations and available provenance, including its originating ticket and relevant source revision. Support creation, updating, inspection and deletion. Keep lesson storage separate from Product knowledge while sharing one category catalog and normalization policy across both kinds and ticket assignments.

Retain explicitly created categories even when empty. Include categories discovered from either knowledge kind. Reuse existing board service and persistence patterns. Lessons are advisory, require no human approval and must never become authoritative product requirements automatically. AI submissions will enter through the structured workflow rather than direct file modifications.

Depends on CA-261218-CSZMUS.