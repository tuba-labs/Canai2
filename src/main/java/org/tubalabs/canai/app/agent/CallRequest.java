package org.tubalabs.canai.app.agent;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.tubalabs.canai.integration.ai.HarnessMedia;
import org.tubalabs.canai.integration.ai.HarnessRequest;
import org.tubalabs.canai.integration.ai.HarnessRequest.Continuation;
import org.tubalabs.canai.integration.ai.HarnessThread;

/** Live calls carry no credentials or Java callbacks in the serialized request. */
@JsonIgnoreProperties(ignoreUnknown = true)
record CallRequest(RunSubmission run, Optional<HarnessThread> thread, UUID conversation,
                   int mediaBytes, String continuation, boolean interactiveMcp,
                   boolean interactiveCommands) {
  static CallRequest of(HarnessRequest request, Duration timeout) {
    final Continuation state = request.continuation();
    final UUID id = state == null ? UUID.randomUUID() : state.id();
    final RunSubmission run = new RunSubmission(id, "", "", request.choice(), request.prompt(),
        request.workspace().toAbsolutePath().toString(),
        request.runDirectory().toAbsolutePath().toString(), request.access(), request.operation(),
        timeout, request.responseText().isPresent(), Optional.empty(), request.repositoryFork());
    return new CallRequest(run, request.thread(), request.conversation(),
        request.media().map(HarnessMedia::maxBytes).orElse(0), state == null ? "" : state.data(),
        request.interactiveMcp(), request.interactiveCommands());
  }
}
