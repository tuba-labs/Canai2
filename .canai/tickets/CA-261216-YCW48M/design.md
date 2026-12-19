## Board settings

Show **Local repository path** directly above **Git branches**. In `BoardSettingsController.settingsPage`, expose `boards.checkoutDirectory(board).toString()` as `checkoutPath`. This gives the absolute checkout path on the Canai host and honors custom checkout folders and legacy registrations.

In `templates/board/settings.html`, render the path outside the shared settings form so it stays visible on validation and settings-read errors. Reuse the **Runtime folder** row from app settings, including `code.runtime-path` and `th:text`, for selectable, escaped text that wraps on narrow screens.

## Verification

Extend `BoardSettingsControllerTest` to assert the exact path on `GET /r/{id}/settings` for both the legacy `checkout` folder and a custom `source` folder. Check that an invalid save redisplays the path and that app settings omit the row. After implementation, run `.\mvnw.cmd test` and `.\mvnw.cmd checkstyle:check`. Tests were not run for this design-only step.

## Integration

Deployment commit `53139d2f036d` already contains the resolver and styles. No prerequisite ticket identified.