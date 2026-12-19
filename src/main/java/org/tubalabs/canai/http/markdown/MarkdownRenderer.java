package org.tubalabs.canai.http.markdown;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiFunction;
import org.commonmark.Extension;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.node.AbstractVisitor;
import org.commonmark.node.Image;
import org.commonmark.node.Link;
import org.commonmark.node.Node;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.NodeRenderer;
import org.commonmark.renderer.html.HtmlNodeRendererContext;
import org.commonmark.renderer.html.HtmlRenderer;
import org.springframework.stereotype.Component;

@Component
public final class MarkdownRenderer {
  private static final List<Extension> EXTENSIONS = List.of(TablesExtension.create());
  private final Parser parser = Parser.builder().extensions(EXTENSIONS).build();
  private final HtmlRenderer html = renderer()
      .nodeRendererFactory(ImageTextRenderer::new)
      .build();
  private final HtmlRenderer withImages = renderer().build();

  private static HtmlRenderer.Builder renderer() {
    return HtmlRenderer.builder().extensions(EXTENSIONS).escapeHtml(true).sanitizeUrls(true);
  }

  public String render(String markdown) {
    return html.render(parser.parse(markdown == null ? "" : markdown));
  }

  /** Only opt in to embedded images for a context that can resolve trusted file IDs. */
  public String render(String markdown, BiFunction<String, Boolean, Optional<String>> resolve) {
    final Node document = parser.parse(markdown);
    document.accept(new AbstractVisitor() {
      @Override
      public void visit(Link link) {
        link.setDestination(resolve.apply(link.getDestination(), false).orElse(""));
        visitChildren(link);
      }

      @Override
      public void visit(Image image) {
        resolve.apply(image.getDestination(), true).ifPresentOrElse(image::setDestination,
            () -> {
              while (image.getFirstChild() != null) {
                image.insertBefore(image.getFirstChild());
              }
              image.unlink();
            });
      }
    });
    return withImages.render(document);
  }

  private record ImageTextRenderer(HtmlNodeRendererContext context) implements NodeRenderer {
    @Override
    public Set<Class<? extends Node>> getNodeTypes() {
      return Set.of(Image.class);
    }

    @Override
    public void render(Node image) {
      for (Node child = image.getFirstChild(); child != null; child = child.getNext()) {
        context.render(child);
      }
    }
  }
}
