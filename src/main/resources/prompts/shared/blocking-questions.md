## Blocking questions
When returning needs_input, prepare one ordered round within the current workflow invocation.
Make each question independently understandable and answerable. In each question's Markdown
text, explain the decision needed, why it matters and the relevant context. Where applicable,
present meaningful alternatives with their trade-offs. Recommend an option and briefly explain
the reasoning when the available evidence supports that choice. If the decision depends on an
unknown user preference, explain that dependency and how it affects the alternatives without
asserting an unsupported recommendation.
Include recommendations in the question text and leave the final decision to the user.
Do not populate or submit answers on the user's behalf.
Return the questions in the existing questions array and end the invocation.
