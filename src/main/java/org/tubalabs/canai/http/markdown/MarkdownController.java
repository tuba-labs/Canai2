package org.tubalabs.canai.http.markdown;

import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;

@Controller
@RequestMapping("/markdown")
@RequiredArgsConstructor
class MarkdownController {
  private static final String EXAMPLE = """
      # Ticket notes

      Describe the **change** and how to verify it.

      - Add a short summary
      - List the steps to test it
      """;

  private final MarkdownRenderer markdown;

  @GetMapping
  String editor(Model model) {
    model.addAttribute("source", EXAMPLE);
    return "markdown/index";
  }

  @PostMapping(path = "/preview", consumes = MediaType.TEXT_PLAIN_VALUE,
      produces = "text/html;charset=UTF-8")
  @ResponseBody
  String preview(@RequestBody(required = false) String source) {
    return markdown.render(source);
  }
}
