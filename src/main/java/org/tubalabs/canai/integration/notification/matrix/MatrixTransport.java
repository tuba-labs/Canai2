package org.tubalabs.canai.integration.notification.matrix;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.integration.notification.BlogPreview;
import org.tubalabs.canai.integration.notification.DeliveryFeedback;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixDeviceException;
import org.tubalabs.canai.integration.notification.matrix.session.MatrixDeviceStorage;
import org.tubalabs.canai.integration.notification.matrix.trixnity.TrixnityRooms;

@Component
@RequiredArgsConstructor
final class MatrixTransport implements MatrixClient, MatrixDiscovery {
  private final MatrixDeviceStorage devices;
  private final TrixnityRooms rooms;
  private final BlogPreview previews;

  @Override
  public Response submit(Request request) {
    return exchange(request.directory(), request.destination(), Optional.of(request));
  }

  @Override
  public DeliveryFeedback refresh(Path directory, MatrixAddress destination) {
    return DeliveryFeedback.valueOf(exchange(Optional.of(directory), destination,
        Optional.empty()).code());
  }

  private Response exchange(Optional<Path> directory, MatrixAddress address, Optional<Request> send) {
    try {
      return devices.exchange(directory, address, profile -> {
        final TrixnityRooms.Result result = send.map(request ->
            rooms.send(profile, request.transaction(), request.body(),
                request.parent().orElse(null), request.trustAllDevices(),
                request.preview().map(Preview::post).flatMap(previews::png).orElse(null),
                request.preview().map(Preview::fallback).orElse(request.body())))
            .orElseGet(() -> rooms.refresh(profile));
        return new Response(result.getCode(), result.getEvent(), 0);
      });
    } catch (final MatrixDeviceException rejected) {
      return new Response(rejected.getFeedback().name(), null, rejected.getRetryAt());
    } catch (final IOException unavailable) {
      return Response.failure(DeliveryFeedback.MATRIX_STORAGE);
    }
  }
}
