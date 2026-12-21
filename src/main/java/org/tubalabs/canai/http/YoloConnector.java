package org.tubalabs.canai.http;

import org.eclipse.jetty.server.HttpConfiguration;
import org.eclipse.jetty.server.HttpConnectionFactory;
import org.eclipse.jetty.server.SecureRequestCustomizer;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;
import org.eclipse.jetty.util.ssl.SslContextFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.ssl.SslBundle;
import org.springframework.boot.ssl.SslBundles;
import org.springframework.boot.web.context.WebServerApplicationContext;
import org.springframework.boot.web.embedded.jetty.JettyWebServer;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.tubalabs.canai.app.restart.AdmissionOpened;
import org.tubalabs.canai.app.restart.RestartCheckpoint;

/** Optional mutual TLS listener. Keep the original HTTP listener for local tools and MCP. */
@Component
@ConditionalOnProperty("canai.yolo.port")
final class YoloConnector implements RestartCheckpoint {
  private final String address;
  private final int port;
  private final WebServerApplicationContext context;
  private final SslBundle bundle;
  private ServerConnector listener;

  YoloConnector(@Value("${canai.yolo.address}") String address,
      @Value("${canai.yolo.port}") int port, SslBundles bundles,
      WebServerApplicationContext context) {
    if (address.isBlank() || port < 1 || port > 65535) {
      throw new IllegalArgumentException("Specify the YOLO listener address and port.");
    }
    this.address = address;
    this.port = port;
    this.context = context;
    bundle = bundles.getBundle("yolo");
    if (bundle.getStores().getTrustStore() == null || bundle.getStores().getKeyStore() == null) {
      throw new IllegalStateException("Configure both YOLO server keys and client trust.");
    }
  }

  // A prewarmed standby shares this port with the current owner.
  @EventListener(AdmissionOpened.class)
  synchronized void listen() throws Exception {
    if (listener != null) {
      return;
    }
    final Server server = ((JettyWebServer) context.getWebServer()).getServer();
    final SslContextFactory.Server tls = new SslContextFactory.Server();
    tls.setSslContext(bundle.createSslContext());
    tls.setNeedClientAuth(true);
    final HttpConfiguration http = new HttpConfiguration();
    http.addCustomizer(new SecureRequestCustomizer());
    final ServerConnector connector =
        new ServerConnector(server, tls, new HttpConnectionFactory(http));
    connector.setHost(address);
    connector.setPort(port);
    server.addConnector(connector);
    connector.start();
    listener = connector;
  }

  @Override
  public synchronized void save() {
    if (listener != null) {
      try {
        listener.stop();
      } catch (final Exception failure) {
        throw new IllegalStateException("Could not release the YOLO HTTPS port.", failure);
      }
      listener.getServer().removeConnector(listener);
      listener = null;
    }
  }
}
