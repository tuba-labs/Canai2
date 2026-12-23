Give AI-written tickets an independent edit that preserves what implementers and testers need, with no length target.

- Add a board setting, off by default. When enabled, edit chat drafts, investigation conversions, automatic batches and standalone rewrites before review or registration.
- Give the editor the draft and full conversation, including interview answers and corrections, or the original standalone input. Leave useful detail intact.
- Edit only the title, description and AI-generated goals. Allow dropping redundant goals. Preserve requirements, essential rationale, exclusions, open questions, attachment references, human goals and existing template and workflow constraints.
- For investigations, run up to three rounds of editing and review by the original investigator. Stop on agreement. Feed specific losses or changes of meaning back to the editor.
- After three rejections, call the investigator once more to produce the final draft, retaining agreed improvements. Standalone rewrites get one independent edit only.
- On failure or invalid output, keep the original draft and warn.
- For evaluation, save the original, all revisions, verdicts, rejection reasons and final text in local files outside Git. No comparison UI.