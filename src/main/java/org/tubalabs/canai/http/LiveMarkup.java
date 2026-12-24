package org.tubalabs.canai.http;

import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.thymeleaf.context.Context;
import org.thymeleaf.context.IExpressionContext;
import org.thymeleaf.linkbuilder.StandardLinkBuilder;
import org.thymeleaf.spring6.SpringTemplateEngine;

/** Render shared fragments without a servlet session, URL rewriting or form credentials. */
@Component
final class LiveMarkup {
  private final SpringTemplateEngine engine = new SpringTemplateEngine();

  LiveMarkup(SpringTemplateEngine pages) {
    engine.setTemplateResolvers(pages.getTemplateResolvers());
    engine.setLinkBuilder(new StandardLinkBuilder() {
      @Override
      protected String computeContextPath(IExpressionContext context, String base,
          Map<String, Object> parameters) {
        return context.getVariable("applicationPath").toString();
      }
    });
  }

  String render(String path, String template, String fragment, Map<String, Object> model) {
    final Context context = new Context(Locale.ENGLISH, model);
    context.setVariable("applicationPath", path);
    context.setVariable("ticketToken", "");
    return engine.process(template, Set.of(fragment), context);
  }
}
