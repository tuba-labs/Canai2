package org.tubalabs.canai.integration.github;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.Base64;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class GitHubAppTest {
  private static final GitHubRepository REPOSITORY = new GitHubRepository("team", "board");
  private static final String INSTALLATION = "https://api.github.com/repos/team/board/installation";
  private static final String ORG_INSTALLATION = "https://api.github.com/orgs/team/installation";
  private static final String USER_INSTALLATION = "https://api.github.com/users/team/installation";

  @Test
  void signsWithTheGitHubPemAndRequestsARepositoryScopedToken(@TempDir Path directory)
      throws Exception {
    final KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
    generator.initialize(2048);
    final KeyPair keyPair = generator.generateKeyPair();
    final Path key = writeGitHubPem(directory, keyPair);
    final ObjectMapper json = new ObjectMapper();
    final GitHubAppJwt jwt = new GitHubAppJwt(json, "1234", key.toString());
    final RestClient.Builder builder = GitHubApp.configure(RestClient.builder());
    final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    final AtomicReference<String> authorization = new AtomicReference<>();

    server.expect(requestTo(INSTALLATION)).andExpect(method(HttpMethod.GET))
        .andExpect(header(HttpHeaders.AUTHORIZATION, startsWith("Bearer ")))
        .andExpect(request -> authorization.set(request.getHeaders().getFirst(
            HttpHeaders.AUTHORIZATION)))
        .andRespond(withSuccess("{\"id\":321}", MediaType.APPLICATION_JSON));
    server.expect(requestTo("https://api.github.com/app/installations/321/access_tokens"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(content().json("""
            {"repositories":["board"],"permissions":{"contents":"read"}}
            """, JsonCompareMode.STRICT))
        .andRespond(withStatus(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON)
            .body("{\"token\":\"fixture-app-token\"}"));

    final GitHubInstallationToken token = new GitHubApp(jwt, builder.build()).authorize(REPOSITORY);

    assertThat(token).isEqualTo(new GitHubInstallationToken(321, "fixture-app-token"));
    server.verify();
    final String[] parts = authorization.get().substring("Bearer ".length()).split("\\.");
    assertThat(parts).hasSize(3);
    final Base64.Decoder decoder = Base64.getUrlDecoder();
    final JsonNode claims = json.readTree(decoder.decode(parts[1]));
    assertThat(claims.path("iss").textValue()).isEqualTo("1234");
    final Signature verifier = Signature.getInstance("SHA256withRSA");
    verifier.initVerify(keyPair.getPublic());
    verifier.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
    assertThat(verifier.verify(decoder.decode(parts[2]))).isTrue();
  }

  @Test
  void requestsRepositoryScopedContentsWriteForPublication() {
    final GitHubAppJwt jwt = mock(GitHubAppJwt.class);
    when(jwt.sign()).thenReturn("fixture-jwt");
    final RestClient.Builder builder = GitHubApp.configure(RestClient.builder());
    final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    server.expect(requestTo(INSTALLATION))
        .andRespond(withSuccess("{\"id\":321}", MediaType.APPLICATION_JSON));
    server.expect(requestTo("https://api.github.com/app/installations/321/access_tokens"))
        .andExpect(method(HttpMethod.POST))
        .andExpect(content().json("""
            {"repositories":["board"],"permissions":{"contents":"write"}}
            """, JsonCompareMode.STRICT))
        .andRespond(withSuccess("{\"token\":\"fixture-publish\"}", MediaType.APPLICATION_JSON));
    final GitHubApp app = new GitHubApp(jwt, builder.build());
    assertThat(app.authorizePublication(REPOSITORY))
        .isEqualTo(new GitHubInstallationToken(321, "fixture-publish"));
    server.verify();
  }

  @Test
  void rejectsReadOnlyPublicationToken() {
    final GitHubAppJwt jwt = mock(GitHubAppJwt.class);
    when(jwt.sign()).thenReturn("fixture-jwt");
    final RestClient.Builder builder = GitHubApp.configure(RestClient.builder());
    final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    server.expect(requestTo(INSTALLATION))
        .andRespond(withSuccess("{\"id\":321}", MediaType.APPLICATION_JSON));
    server.expect(requestTo("https://api.github.com/app/installations/321/access_tokens"))
        .andRespond(withSuccess("""
            {"token":"fixture","permissions":{"contents":"read"}}
            """, MediaType.APPLICATION_JSON));
    final GitHubApp app = new GitHubApp(jwt, builder.build());
    assertThatThrownBy(() -> app.authorizePublication(REPOSITORY))
        .hasMessageContaining("Contents write");
    server.verify();
  }

  @Test
  void requestsBothWritesOnlyForThisRepositoryAndExplainsMissingApproval() {
    final GitHubAppJwt jwt = mock(GitHubAppJwt.class);
    when(jwt.sign()).thenReturn("fixture-jwt");
    final RestClient.Builder builder = GitHubApp.configure(RestClient.builder());
    final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    server.expect(requestTo(INSTALLATION))
        .andRespond(withSuccess("{\"id\":321}", MediaType.APPLICATION_JSON));
    server.expect(requestTo("https://api.github.com/app/installations/321/access_tokens"))
        .andExpect(content().json("""
            {"repositories":["board"],"permissions":{"contents":"write","workflows":"write"}}
            """, JsonCompareMode.STRICT))
        .andRespond(withStatus(HttpStatus.UNPROCESSABLE_ENTITY)
            .body("Permissions requested are not granted. Authorization: Bearer secret"));
    final GitHubApp app = new GitHubApp(jwt, builder.build());
    assertThatThrownBy(() -> app.authorizeWorkflowPublication(REPOSITORY))
        .isInstanceOfSatisfying(GitHubRepositoryAccessException.class,
            error -> assertThat(error.reason())
                .isEqualTo(GitHubRepositoryAccessException.Reason.WORKFLOWS))
        .hasMessageContainingAll("Contents", "Workflows", "approve", "retry")
        .hasMessageNotContaining("secret");
    server.verify();
  }

  @Test
  void explainsWhenTheInstallationCannotAccessTheRepository() {
    final GitHubAppJwt jwt = mock(GitHubAppJwt.class);
    when(jwt.sign()).thenReturn("fixture-jwt");
    final RestClient.Builder builder = GitHubApp.configure(RestClient.builder());
    final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    server.expect(requestTo(INSTALLATION)).andRespond(withStatus(HttpStatus.NOT_FOUND));
    final GitHubApp app = new GitHubApp(jwt, builder.build());

    assertThatThrownBy(() -> app.authorize(REPOSITORY))
        .isInstanceOf(GitHubRepositoryAccessException.class)
        .hasMessageContaining("Check the clone URL");
    server.verify();
  }

  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void opensAnExistingInstallationForTheRepositoryOwner(boolean organization) {
    final GitHubAppJwt jwt = mock(GitHubAppJwt.class);
    when(jwt.sign()).thenReturn("fixture-jwt");
    final RestClient.Builder builder = GitHubApp.configure(RestClient.builder());
    final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    if (!organization) {
      server.expect(requestTo(ORG_INSTALLATION)).andRespond(withStatus(HttpStatus.NOT_FOUND));
    }
    final String url = organization
        ? "https://github.com/organizations/team/settings/installations/321"
        : "https://github.com/settings/installations/321";
    server.expect(requestTo(organization ? ORG_INSTALLATION : USER_INSTALLATION))
        .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer fixture-jwt"))
        .andRespond(withSuccess("{\"html_url\":\"" + url + "\"}", MediaType.APPLICATION_JSON));

    final GitHubApp app = new GitHubApp(jwt, builder.build());
    assertThat(app.accessPage(Optional.of(REPOSITORY))).isEqualTo(URI.create(url));
    server.verify();
  }

  @Test
  void opensTheInstallPageWhenTheOwnerHasNoInstallation() {
    final GitHubAppJwt jwt = mock(GitHubAppJwt.class);
    when(jwt.sign()).thenReturn("fixture-jwt");
    final RestClient.Builder builder = GitHubApp.configure(RestClient.builder());
    final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    server.expect(requestTo(ORG_INSTALLATION)).andRespond(withStatus(HttpStatus.NOT_FOUND));
    server.expect(requestTo(USER_INSTALLATION)).andRespond(withStatus(HttpStatus.NOT_FOUND));
    server.expect(requestTo("https://api.github.com/app"))
        .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer fixture-jwt"))
        .andRespond(withSuccess("{\"slug\":\"test-app\"}", MediaType.APPLICATION_JSON));

    final GitHubApp app = new GitHubApp(jwt, builder.build());
    assertThat(app.accessPage(Optional.of(REPOSITORY)))
        .isEqualTo(URI.create("https://github.com/apps/test-app/installations/new"));
    server.verify();
  }

  private static Path writeGitHubPem(Path directory, KeyPair keyPair) throws Exception {
    final ByteBuffer pkcs8 = derValue(ByteBuffer.wrap(keyPair.getPrivate().getEncoded()));
    derValue(pkcs8); // version
    derValue(pkcs8); // algorithm
    final ByteBuffer key = derValue(pkcs8);
    final byte[] bytes = new byte[key.remaining()];
    key.get(bytes);
    return Files.writeString(directory.resolve("github-app.pem"),
        "-----BEGIN RSA PRIVATE KEY-----\n" + Base64.getMimeEncoder().encodeToString(bytes)
            + "\n-----END RSA PRIVATE KEY-----\n");
  }

  private static ByteBuffer derValue(ByteBuffer input) {
    input.get(); // tag
    final int size = Byte.toUnsignedInt(input.get());
    int length = size;
    if (size >= 128) {
      length = 0;
      for (int i = 0; i < size - 128; i++) {
        length = (length << 8) | Byte.toUnsignedInt(input.get());
      }
    }
    final ByteBuffer value = input.slice(input.position(), length);
    input.position(input.position() + length);
    return value;
  }
}
