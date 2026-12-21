package org.tubalabs.canai.app.report.site;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import org.tubalabs.canai.app.report.DreamPostDbo;
import org.tubalabs.canai.app.report.ReportSnapshot;
import org.tubalabs.canai.app.report.ReportSnapshot.Iteration;

@Component
public final class BlogRenderer {
  private static final ObjectMapper JSON = new ObjectMapper();
  private final SpringTemplateEngine engine = new SpringTemplateEngine();

  public BlogRenderer() {
    final ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
    resolver.setCharacterEncoding(StandardCharsets.UTF_8.name());
    engine.setTemplateResolver(resolver);
  }

  public Map<String, byte[]> empty() throws IOException {
    return index(List.of(), List.of());
  }

  public Map<String, byte[]> index(List<ReportSnapshot.Article> articles,
      List<DreamPostDbo> dreams) throws IOException {
    final Map<String, byte[]> files = new LinkedHashMap<>();
    final Context context = new Context(Locale.ENGLISH);
    context.setVariable("fmt", new BlogFormat());
    context.setVariable("index", articles);
    context.setVariable("root", "");
    context.setVariable("dreams", dreams.stream()
        .filter(p -> p.publicSummary().isEmpty()).toList());
    context.setVariable("findings", dreams.stream()
        .filter(p -> p.publicSummary().isPresent()).toList());
    final List<Map<String, String>> index = new ArrayList<>();
    articles.forEach(post -> index.add(Map.of("title", post.title(),
        "published", post.published().toInstant().toString(),
        "path", post.path(), "preview", post.preview())));
    for (final DreamPostDbo post : dreams) {
      final String title = "Dreaming · " + post.publicSummary().orElseGet(post::description);
      index.add(Map.of("title", title, "published", post.at().toString(), "path", post.path(),
          "preview", post.publicSummary().isPresent() ? post.metadata()
              : "Automatically approved during knowledge maintenance."));
    }
    files.put("articles.json", JSON.writeValueAsBytes(index));
    files.put(".nojekyll", new byte[0]);
    files.put("blog.css", new ClassPathResource("blog/blog.css").getContentAsByteArray());
    files.put("index.html", page(context, "index", "Development log"));
    context.setVariable("revision", 1);
    for (final DreamPostDbo post : dreams) {
      if (post.publicSummary().isPresent()) {
        context.setVariable("finding", post);
        final String title = "Dreaming · " + post.publicSummary().orElseThrow();
        files.put(post.path(), page(context, "finding", title));
      }
    }
    return files;
  }

  public Map<String, byte[]> render(ReportSnapshot report) throws IOException {
    return render(report, List.of());
  }

  public Map<String, byte[]> render(ReportSnapshot report, List<DreamPostDbo> dreams)
      throws IOException {
    final Map<String, byte[]> files = index(report.index(), dreams);
    final String id = report.article().ticket().value();
    final String path = report.article().path();
    final String folder = path.substring(0, path.lastIndexOf('/') + 1);
    final Context context = new Context(Locale.ENGLISH);
    context.setVariable("fmt", new BlogFormat());
    context.setVariable("article", report.article());
    context.setVariable("root", folder.isEmpty() ? "" : "../../");
    context.setVariable("iterations", report.iterations());
    context.setVariable("details", report.details().orElse(null));
    context.setVariable("id", id);
    context.setVariable("revision", report.revision());
    files.put(path, page(context, "article", report.article().title()));
    if (report.details().isPresent()) {
      context.setVariable("total", report.details().orElseThrow().runs().stream()
          .mapToLong(run -> run.timing().elapsedMs()).sum());
      files.put(folder + id + "-details.html",
          page(context, "details", "Ticket details · " + id));
    }
    for (final Iteration iteration : report.iterations()) {
      for (int i = 0; i < iteration.images().size(); i++) {
        files.put(folder + id + "-" + iteration.number() + "-" + i + ".png",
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
