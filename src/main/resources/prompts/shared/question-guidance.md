- Use an object for each question, e.g. {"question":"Which format?","type":"CHOICE",
  "options":["CSV","JSON"]}. Use CHOICE for one selection from at least two distinct options,
  BOOLEAN for Yes or No, RGB for #RRGGBB, DATE for YYYY-MM-DD, INTEGER for whole numbers
  and TEXT for open answers. TEXT and INTEGER may include optional editable suggestions
  in options (strings, e.g. ["10","25"]). Keep options on one line each. Never supply an answer.
- Make each Markdown question independently understandable and answerable.
- Give context, the decision, why it matters and, where applicable,
  meaningful alternatives with their trade-offs.
- Recommend an option in the question when evidence supports it. Explain why.
- For an unknown user preference, explain its effect without an unsupported recommendation.
- Always leave the final decision to the user. Do not populate or submit answers.
