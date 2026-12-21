package org.tubalabs.canai.app.report.video;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.extern.slf4j.Slf4j;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.board.ticket.TicketId;

@Slf4j
public record VideoLinks(Map<UUID, VideoLinkDbo> links) {
  public static VideoLinks read(Path checkout, BoardBaseDbo board, VideoLinks previous) {
    try {
      final VideoStore store = new VideoStore(checkout, board);
      final List<UUID> ids = store.ids("links");
      if (ids.size() == previous.links.size() && previous.links.keySet().containsAll(ids)) {
        return previous;
      }
      final Map<UUID, VideoLinkDbo> result = new HashMap<>();
      for (final UUID id : ids) {
        try {
          result.put(id, store.link(id));
        } catch (final IOException | RuntimeException e) {
          log.warn("Check YouTube link {} on {}", id, board.id());
          if (previous.links.containsKey(id)) {
            result.put(id, previous.links.get(id));
          }
        }
      }
      return new VideoLinks(Map.copyOf(result));
    } catch (final IOException | RuntimeException e) {
      log.warn("YouTube links unavailable for {}. Continuing blog publication.", board.id());
      return previous;
    }
  }

  public Optional<UUID> version(TicketId ticket) {
    final String ids = links.values().stream().filter(link -> link.ticket().equals(ticket))
        .map(link -> link.exchange() + "/" + link.video()).sorted().collect(Collectors.joining());
    return ids.isEmpty() ? Optional.empty()
        : Optional.of(UUID.nameUUIDFromBytes(ids.getBytes(StandardCharsets.UTF_8)));
  }

  public Optional<String> url(TicketId ticket, int iteration, UUID exchange) {
    return Optional.ofNullable(links.get(exchange))
        .filter(link -> link.ticket().equals(ticket) && link.iteration() == iteration)
        .map(VideoLinkDbo::url);
  }
}
