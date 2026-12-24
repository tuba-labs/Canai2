package org.tubalabs.canai.http;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.concurrent.TimeoutException;
import java.util.function.Consumer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.tubalabs.canai.app.restart.RestartAdmission;
import org.tubalabs.canai.app.restart.RestartAdmission.Operation;
import org.tubalabs.canai.app.restart.RestartAdmission.Permit;
import org.tubalabs.canai.app.settings.ModelPricingDbo;
import org.tubalabs.canai.app.settings.ModelPricingService;
import org.tubalabs.canai.app.settings.pricing.RateSuggestionService;
import org.tubalabs.canai.board.InvalidSetting;
import org.tubalabs.canai.integration.ai.AgentException;
import org.tubalabs.canai.integration.ai.HarnessProgress;

@RestController
@RequiredArgsConstructor
@Slf4j
class ModelPricingController {
  private static final String UNAVAILABLE = "No sourced rates available for this model.";
  private final ModelPricingService pricing;
  private final RateSuggestionService suggestions;
  private final ObjectMapper json;
  private final RestartAdmission admission;

  @PostMapping(value = "/settings/pricing", produces = MediaType.TEXT_PLAIN_VALUE)
  ResponseEntity<String> save(@RequestParam(defaultValue = "") String settingsToken,
      @RequestParam String harness, @RequestParam String model, @RequestParam String input,
      @RequestParam String cached, @RequestParam String output, HttpSession session) {
    FormToken.require(session, settingsToken, "Reopen App settings.");
    try {
      pricing.save(new ModelPricingDbo(harness, model, input, cached, output));
      return ResponseEntity.ok("Model pricing saved.");
    } catch (final InvalidSetting e) {
      return ResponseEntity.badRequest().header("X-Canai-Field", e.getField()).body(e.getMessage());
    } catch (final IllegalArgumentException e) {
      return ResponseEntity.badRequest().body(e.getMessage());
    } catch (final IOException e) {
      log.error("Could not save model pricing", e);
      return ResponseEntity.internalServerError().body("Could not save model pricing.");
    }
  }

  @PostMapping("/settings/pricing/suggest")
  void suggest(@RequestParam(defaultValue = "") String settingsToken,
      @RequestParam String harness, @RequestParam String model, HttpSession session,
      HttpServletResponse response) {
    FormToken.require(session, settingsToken, "Reopen App settings.");
    try (final Permit permit = admission.interactive(Operation.PRICING)) {
      new OperationStream(json, UNAVAILABLE).write(response,
          updates -> preview(harness, model, updates));
    }
  }

  private ResponseEntity<?> preview(String harness, String model,
      Consumer<HarnessProgress> updates) {
    try {
      return ResponseEntity.ok(suggestions.suggest(harness, model, updates));
    } catch (final AgentException e) {
      return ResponseEntity.badRequest().body(e.getCause() instanceof TimeoutException
          ? "Rate lookup timed out." : "Check the connected harness and subscription.");
    } catch (final IllegalArgumentException | IOException e) {
      return ResponseEntity.badRequest().body(UNAVAILABLE);
    }
  }
}
