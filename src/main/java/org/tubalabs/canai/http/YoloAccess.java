package org.tubalabs.canai.http;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.HexFormat;
import java.util.function.BooleanSupplier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.board.registration.BoardBaseDbo;
import org.tubalabs.canai.app.settings.BoardSettingsManager;

/** Check the TLS peer and the current host grant on each request, independently of form tokens. */
@Component
@RequiredArgsConstructor
@Slf4j
public final class YoloAccess {
  private final BoardSettingsManager settings;

  public void require(HttpServletRequest request, BoardBaseDbo board) {
    if (!allowed(request, board)) {
      throw new ActionForbidden("YOLO access denied. Open Canai directly on the server or use"
          + " HTTPS with a client certificate authorized for this board.");
    }
  }

  public boolean allowed(HttpServletRequest request, BoardBaseDbo board) {
    return authorization(request, board).getAsBoolean();
  }

  /** Capture the verified transport identity, never the servlet request or a cached grant. */
  public BooleanSupplier authorization(HttpServletRequest request, BoardBaseDbo board) {
    if (LocalRequest.direct(request)) {
      return () -> true;
    }
    final String origin = request.getHeader("Origin");
    final Object certificates = request.getAttribute("jakarta.servlet.request.X509Certificate");
    if (!request.isSecure()
        || origin != null && !origin.equals("https://" + request.getHeader("Host"))
        || !(certificates instanceof X509Certificate[] chain) || chain.length == 0
        || chain[0] == null) {
      return () -> false;
    }
    final X509Certificate peer = chain[0];
    return () -> granted(board, peer);
  }

  private boolean granted(BoardBaseDbo board, X509Certificate peer) {
    try {
      peer.checkValidity();
      final byte[] digest = MessageDigest.getInstance("SHA-256").digest(peer.getEncoded());
      return settings.yoloOperator(board, HexFormat.of().formatHex(digest));
    } catch (final CertificateException | IOException failure) {
      log.warn("Could not verify YOLO access for board {}", board.id());
      return false;
    } catch (final NoSuchAlgorithmException failure) {
      throw new IllegalStateException(failure);
    }
  }
}
