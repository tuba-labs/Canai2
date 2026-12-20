Allow users to define optional Markdown instructions for each board category. Use the label “Category instructions” and leave the field empty by default.

Categories already determine which Product knowledge and Lessons accompany a ticket. Extend this concept so categories can also influence how the agent approaches its work. For example, UI instructions could emphasize visual hierarchy and usability, while Accessibility instructions could emphasize keyboard navigation and screen reader compatibility. A ticket selecting both categories should benefit from both perspectives.

Provide a board-level interface for viewing, editing and clearing instructions for existing categories. Persist instructions with the board's category information, preserving compatibility with existing categories and tickets. Support categories discovered through Product knowledge and Lessons as well as explicitly created categories.

Introduce a `${categoryInstructions}` prompt placeholder. Resolve it from the ticket's selected categories, including each non-empty instruction once, clearly identified by category and in deterministic order. Preserve Markdown content and the existing single-pass template expansion behavior.

Include the placeholder in the bundled design, implementation and implementation-resume prompts. Keep it independent of `${fullTicket}` to avoid unintentionally changing merge, revert and cancellation behavior. Make the placeholder available through the existing prompt customization and help mechanisms. Preserve existing prompt overrides and their upgrade review process.

Treat category instructions as complementary guidance. Existing workflow constraints, human instructions, approved Product knowledge, communication requirements and response contracts retain precedence. Explain in the editor that instructions from multiple categories are combined and should be written to work together. Do not silently prioritize one category over another. Whether contradictory category instructions warrant automatic detection remains an open question for future consideration.

Keep the initial scope focused on composable instructions. Exclude named agents, separate personas, individual agent memory, scheduling, automatic role selection and changes to engine selection. Follow the existing UI design conventions and use the ui-design skill for UI changes.