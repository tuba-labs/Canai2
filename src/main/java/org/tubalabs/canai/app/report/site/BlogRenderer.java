package org.tubalabs.canai.app.report.site;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import org.tubalabs.canai.app.report.ReportSnapshot;
import org.tubalabs.canai.app.report.ReportSnapshot.Iteration;

@Component
public final class BlogRenderer {
  private final SpringTemplateEngine engine = new SpringTemplateEngine();

  public BlogRenderer() {
    final ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
    resolver.setCharacterEncoding(StandardCharsets.UTF_8.name());
    engine.setTemplateResolver(resolver);
  }

  public Map<String, byte[]> empty() throws IOException {
    return index(List.of());
  }

  private Map<String, byte[]> index(List<ReportSnapshot.Article> articles) throws IOException {
    final Map<String, byte[]> files = new LinkedHashMap<>();
    final Context context = new Context(Locale.ENGLISH);
    context.setVariable("fmt", new BlogFormat());
    context.setVariable("index", articles);
    files.put(".nojekyll", new byte[0]);
    files.put("blog.css", new ClassPathResource("blog/blog.css").getContentAsByteArray());
    files.put("index.html", page(context, "index", "Development log"));
    return files;
  }

  public Map<String, byte[]> render(ReportSnapshot report) throws IOException {
    final Map<String, byte[]> files = index(report.index());
    final String id = report.article().ticket().value();
    final Context context = new Context(Locale.ENGLISH);
    context.setVariable("fmt", new BlogFormat());
    context.setVariable("article", report.article());
    context.setVariable("iterations", report.iterations());
    context.setVariable("details", report.details().orElse(null));
    context.setVariable("id", id);
    context.setVariable("revision", report.revision());
    files.put(id + ".html", page(context, "article", report.article().title()));
    if (report.details().isPresent()) {
      context.setVariable("total", report.details().orElseThrow().runs().stream()
          .mapToLong(run -> run.timing().elapsedMs()).sum());
      files.put(id + "-details.html", page(context, "details", "Ticket details · " + id));
    }
    for (final Iteration iteration : report.iterations()) {
      for (int i = 0; i < iteration.images().size(); i++) {
        files.put(id + "-" + iteration.number() + "-" + i + ".png",
            iteration.images().get(i).png());
      }
    }
    return files;
  }

  private byte[] page(Context context, String view, String title) {
    context.setVariable("view", view);
    context.setVariable("title", title);
    return engine.process("blog/page.html", context).getBytes(StandardCharsets.UTF_8);
  }
}
