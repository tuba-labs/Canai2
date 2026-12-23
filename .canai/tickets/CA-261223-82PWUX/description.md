## Problem

The investigation chat's **Create tickets** dialog displays the unrestricted-access warning whenever YOLO is enabled on the board. This happens even when **No template** is selected or the selected template specifies an ordinary ticket type.

This creates an unnecessary alarm and gives users the impression that they are about to create a YOLO ticket.

## Expected behaviour

- Show the existing YOLO warning only when the selected ticket template explicitly specifies the YOLO ticket type.
- Hide the warning when no template is selected, no templates are available, or the selected template leaves the ticket type unspecified or specifies another type.
- Update warning visibility immediately when the template selection changes.
- Ensure the warning reflects the current selection every time the dialog opens.
- Follow the existing conditional warning behaviour in the regular ticket editor.

## Constraints

Preserve the existing warning text, YOLO availability restrictions, engine requirements, readiness restrictions and explicit human authorization requirements. Keep warnings for actual YOLO ticket proposals and execution decisions intact.

Limit the change to the warning behaviour in the Create tickets dialog. Progress bars, UI skill documentation and unrelated ticket creation behaviour are outside scope.