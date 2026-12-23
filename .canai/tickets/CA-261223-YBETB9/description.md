In investigation chat, sending these four lines makes them appear as a single paragraph under **You**:

```text
the options are
-test
-abort
-retry
```

Markdown treats the single newlines as soft breaks, which browsers normally display as spaces. The saved message and the AI prompt already preserve the original text.

By default, display the original user message safely as plain text. Use the original text already available to the chat because Markdown conversion can discard whitespace before the HTML reaches the browser.

Preserve explicit line breaks, consecutive blank lines, indentation and repeated spaces in both ordinary messages and messages sent during work, including when reopening a conversation. Long lines can wrap to fit.

Keep Markdown preview available as an explicit formatted view and retain access to resolved links and attachments. Leave Copy, assistant Markdown, the saved message and the AI prompt unchanged. Limit the change to investigation chat.