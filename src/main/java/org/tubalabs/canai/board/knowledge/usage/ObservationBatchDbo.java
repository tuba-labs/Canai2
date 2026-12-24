package org.tubalabs.canai.board.knowledge.usage;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** A restartable exchange write. Version text has already been retained before publication. */
record ObservationBatchDbo(Map<UUID, List<ObservationDbo>> categories) {
  ObservationBatchDbo {
    categories = Map.copyOf(categories);
  }

  Map<ObservationDbo.Id, ObservationDbo> changes(UUID category) throws IOException {
    final Map<ObservationDbo.Id, ObservationDbo> changes = new LinkedHashMap<>();
    for (final ObservationDbo row : categories.get(category)) {
      if (changes.put(row.id(), row) != null) {
        throw new IOException("Repeated observation in batch " + row.id());
      }
    }
    return changes;
  }
}
