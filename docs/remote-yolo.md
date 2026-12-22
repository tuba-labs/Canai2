# Manage YOLO from another computer

An operator can give Codex all the privileges of the Canai server account.
Depending on those privileges, Codex could permanently delete all server
data or restart the server. Give access only to people you trust with that
account. Use a dedicated, least-privileged server account.

Direct local access still works. Remote control is off by default. To use
it, the server administrator sets up an HTTPS listener with client
certificates and grants individual operators access to specific boards.

## Configure the server

1. Give each operator a distinct client certificate and private key for
   TLS client authentication. Install them in that operator's browser
   or OS certificate store. Protect the key and keep it on that device.
2. Provision a server certificate matching the host name operators will use.
   The browser must trust its issuer. Put the server key and chain in a
   PKCS12 keystore. Use a separate truststore containing only the client
   certificates or dedicated issuing authority you trust for **board access**.
   The HTTPS port serves the whole Canai UI. Any trusted client can use
   ordinary board features even without a YOLO grant.
3. In the server account's `~/canai2/application.yml`, configure the private
   interface, an unused port and a [Spring Boot SSL bundle](https://docs.spring.io/spring-boot/3.5/reference/features/ssl.html)
   named `yolo`. Adapt the example to your network and protected store locations.
   Keep the configuration and both stores outside Git. Supply the referenced
   passwords through protected server configuration.

```yaml
server:
  address: 127.0.0.1
canai:
  yolo:
    address: 192.0.2.10
    port: 8443
spring:
  ssl:
    bundle:
      jks:
        yolo:
          keystore:
            location: file:/C:/CanaiTLS/server.p12
            type: PKCS12
            password: ${CANAI_TLS_KEYSTORE_PASSWORD}
          truststore:
            location: file:/C:/CanaiTLS/operators.p12
            type: PKCS12
            password: ${CANAI_TLS_TRUSTSTORE_PASSWORD}
```

4. Restart Canai. Keep the original HTTP port on loopback for local
   administration and MCP. Restrict the new port to the intended network.
   Connect directly to the HTTPS port. Canai checks the
   [client certificate supplied by the servlet container](https://jakarta.ee/specifications/servlet/6.0/jakarta-servlet-spec-6.0#protocol-attributes).
   A proxy that terminates TLS hides that identity. Never forward local
   requests in a way that makes a remote browser appear to be on loopback.

## Grant and withdraw access

Verify the operator's public client certificate and SHA-256 fingerprint with
the operator. For example, use `keytool -printcert -file operator.cer`.
Use the fingerprint of the individual certificate, in lowercase hexadecimal
without colons. In the server runtime's `boards/<board-id>/` directory,
beside `settings.yml`, create `yolo-operator-<fingerprint>.yml` with the
exact registered `gitPath` as its repository value.

```yaml
repository: "https://example.org/team/project.git"
```

Repeat for each authorized board and client. Protect these files from
untrusted writes. Removing a grant stops subsequent management requests,
including in an existing browser session. Rotate grants when certificates
change. To remove access to the listener itself, withdraw trust for the client
and restart with the updated truststore.

Removing a grant leaves previously authorized work alone. To pause queued
work, disable YOLO in **Board settings → Board defaults**. Running processes
continue. Maintenance approvals, application-wide YOLO prompt changes and
MCP still require direct local access.

## Use YOLO

Open the HTTPS address, choose your client certificate, and enable YOLO
in **Board settings → Board defaults**. Create a YOLO ticket, review the
warning and save it. Reopen the To do ticket and save edits before choosing
**Ready**. With planning on, review the read-only plan, request changes,
reject it or approve one attempt. With planning off, Ready authorizes one
attempt. A plan provides oversight but cannot enforce limits once Codex runs.

Ticket records stay on the Canai server, outside synchronized board history
and development reports. **Approve and archive** in Test removes the ticket
from the board and keeps its records, attachments and execution exchanges in
the local archive. Dependency checks continue to use a local receipt. Run
directories and separately saved outputs stay in place.

Canai checkpoints completed YOLO and maintenance tickets on the **canai-logs**
branch in the registration’s separate `.board-logs` repository. It has no
remote. Sharing board history never publishes this branch. Protect the local
archive and run directories as sensitive data.

## Run a task in an investigation

The same board grant covers YOLO investigations. Choose Codex as the board’s
investigation engine. Start a new investigation and select **YOLO** beside
Model and Effort before sending the first message. That choice stays with
the conversation. Codex can modify or delete files with the server account’s
privileges. Keep credentials out of messages and attachments.

With planning on, use **Plan** and review the proposed operations. **Request
changes** asks for a revised read-only plan. **Reject** ends the review.
**Approve** authorizes one attempt. With planning off, **Send and run**
authorizes one attempt immediately. After a stop or interruption, check for
partial changes before sending another request.

Each follow-up starts a fresh Codex session with recent conversation history
and attachment references. History stays on the server outside board sync and
development reports. Disabling YOLO keeps history available to authorized
operators and blocks further runs. Investigations have no ticket or Test step.
