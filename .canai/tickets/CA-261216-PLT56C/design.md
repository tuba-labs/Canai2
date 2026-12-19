## Manual test cards

Base implementation on `test` at `c5679114`. Restrict card changes in `fragments/tickets.html` and `app.css` to the displayed `MANUAL_TEST` lane.

- Move the full ticket ID into the linked title. Remove the separate ID row.
- Show estimated USD cost immediately before the existing priority icon. Preserve category labels.
- Keep **Ready for history** on the left of the footer. Right-align the passed-goals counter, such as `[12/13]`, and an accessible selection checkbox. Omit Reviewed memories.
- Keep selection browser-local, outside the Ready form. Preserve checked IDs across `board-poll.js` refreshes while tickets remain in Manual test. Defer mass actions and persistence.
- Allow long titles and footer controls to wrap without horizontal overflow.

## Card data

Have `BoardController` supply summaries keyed by `TicketId` for TEST tickets. Read each ticket consistently through its existing repository lock.

Extract the current-result matching logic from `ManualTestReadiness` for reuse. Count active goals with a `PASSED` response matching both the current `responseVersion` and exact goal text. Show `[0/0]` when empty. Preserve release eligibility rules.

Calculate cost from `prompts().history()` metadata across all recorded attempts, including retries and rewrites. Prefer the reported engine, falling back to the requested engine. Use `BigDecimal` and `TokenCost` with the formula `(input − cached) × inputRate + cached × cachedRate + output × outputRate`. Treat missing cache breakdown as uncached and explain the assumption in the tooltip. Round the total once to cents. Mark partial estimates and show an em dash when no usage can be priced. Recalculate with current rates without modifying ticket history.

## App settings

Add **Model pricing** under Harnesses in `settings.html` and `AppSettingsPage`. Follow the ui-design skill’s aligned two-column layout. Select a harness and model from `HarnessRegistry`, independent of reasoning effort. Provide three nonnegative decimal rates in USD per million tokens, converted exactly to per-token values. Support explicitly priced Tool default choices.

Seed Codex defaults from [OpenAI’s Standard USD rate card](https://help.openai.com/en/articles/20001415-chatgpt-rate-card-for-enterprise-usd-pricing).

| Model | Input | Cached | Output |
|---|---:|---:|---:|
| 6.3 Astra, 6.2 Astra | 8 | 0.40 | 40 |
| 6.2 Sol, 6.1 Sol | 2 | 0.10 | 10 |
| 6.1 Terra | 1 | 0.05 | 5 |
| 6 Luna | 0.10 | 0.01 | 0.50 |

Use `Harness.cost()` for defaults. Persist overrides independently per harness/model through a typed pricing DBO, service and `YamlSettingsStore` in the app runtime. Protect saves with `FormToken`. Preserve existing Codex settings. Label costs as estimates because subscription allowances and credit pricing can differ.

Add **Suggest rates with AI**. On explicit request, run the connected harness read-only using an app-level prompt, available model names and subscription information from `HarnessQuotaCache`. Exclude credentials, usernames and ticket content. Request sourced USD estimates, validate the structured reply against the selected model, and preview editable values before Save. Reuse synchronous progress streaming. Missing account information, unsupported pricing, timeout or invalid replies leave existing values intact. Board polling never invokes AI.

## Integration and verification

Shared cards (`CA-261216-22CTHE`), polling (`CA-261216-TNPJLG`), quota metadata (`CA-261216-XVHEEZ`) and synchronous progress (`CA-261216-NA5K8G`) are available at the pin. Preserve the Running footer introduced by `CA-261216-Q4HQ58`, verified after the pin at `c518bd4e`. Coordinate shared CSS with `CA-261217-24N2U6`. No blocking dependencies.

Extend `TicketRegistrationControllerTest` and `BoardSettingsControllerTest`. Cover iteration changes, archived and edited goals, mixed-model retries, missing telemetry, decimal precision, saved overrides and rejected AI suggestions using offline fixtures. Verify that one million input tokens including 800,000 cached plus 100,000 output at Astra defaults displays `$5.92`.

Browser-check narrow cards, selection across polling, unchanged Ready actions and unaffected lanes. Run `.\mvnw.cmd test` and `.\mvnw.cmd checkstyle:check` after implementation.

Design only. No files changed or tests run.