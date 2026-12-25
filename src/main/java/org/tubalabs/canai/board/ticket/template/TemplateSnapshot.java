package org.tubalabs.canai.board.ticket.template;

import com.fasterxml.jackson.dataformat.yaml.YAMLMapper;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.tubalabs.canai.board.ticket.StoredTicketTypes;
import org.tubalabs.canai.tools.RepositoryFiles;
import org.tubalabs.canai.tools.RepositoryYaml;

/** Publish the header last so a failed edit leaves the previous revision readable. */
public record TemplateSnapshot(RepositoryFiles files, Path directory) {
  private static final YAMLMapper YAML = RepositoryYaml.builder()
      .addHandler(new StoredTicketTypes()).build();

  public void save(TicketTemplate template) throws IOException {
    files.createDirectories(directory);
    final UUID revision = template.fields().revision();
    values("goals").save(revision, template.goals());
    bindCategories(revision, template.categories());
    files.writeText(header(), YAML.writeValueAsString(template.fields()));
  }

  public void bindCategories(UUID revision, List<String> references) throws IOException {
    values("categories").save(revision, references);
  }

  public TicketTemplate read() throws IOException {
    final TicketTemplateDbo fields = metadata();
    return new TicketTemplate(fields, values("goals").load(fields.revision(), fields.goals()),
        values("categories").load(fields.revision(), fields.categories()));
  }

  public TicketTemplateDbo metadata() throws IOException {
    return YAML.readValue(files.text(header()), TicketTemplateDbo.class);
  }

  public Path header() {
    return directory.resolve("template.yml");
  }

  private TemplateValues values(String field) {
    return new TemplateValues(files, directory, field);
  }
}
