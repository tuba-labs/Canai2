- Use an object for each question, e.g. {"question":"Which format?","type":"CHOICE",
  "options":["CSV","JSON"],"recommendation":"CSV"}. Use CHOICE for one selection
  from at least two distinct options,
  BOOLEAN for Yes or No, RGB for #RRGGBB, DATE for YYYY-MM-DD, INTEGER for whole numbers
  and TEXT for open answers. TEXT and INTEGER may include optional editable suggestions
  in options (strings, e.g. ["10","25"]). Keep options on one line each. Never supply an answer.
- Make each Markdown question independently understandable and answerable.
- Give context, the decision, why it matters and, where applicable,
  meaningful alternatives with their trade-offs.
- Recommend an option when evidence supports it. Put the exact value in the optional
  recommendation string and explain why in the question. Use a listed choice, Yes or No,
  #RRGGBB, YYYY-MM-DD or a whole number to match the type. For TEXT, supply a nonblank
  editable default only when justified. Suggestions in options are independent of the default.
  Never recommend a skip or the built-in Other. Omit recommendation when uncertain.
- For an unknown user preference, explain its effect without an unsupported recommendation.
- Always leave the final decision to the user. Do not populate or submit answers.
