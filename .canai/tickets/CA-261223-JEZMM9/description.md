Let users create a board category directly from Knowledge → Categories without first registering a ticket or adding knowledge.

Place a **Create** button above the category list, visible even when there are no categories. Update the empty message to point to it. Open a small dialog with a focused **Category name** field and **Create** and **Cancel** actions. After a successful submission, select the returned category in the existing editor so the user can optionally set instructions and ticket color. Protect unsaved edits before switching categories.

Reuse the board’s existing category creation service and naming rules. If the name resolves to an existing category, open it and explain the match without changing its settings. Keep the create action separate from the editor’s Save action.