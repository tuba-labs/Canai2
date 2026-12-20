package org.tubalabs.canai.app.notification.matrix;

import java.util.Optional;
import org.tubalabs.canai.integration.node.NodeRelease;

final class MatrixInstallPrompt {
  private MatrixInstallPrompt() {
  }

  static String render(Optional<NodeRelease> download, String correction) {
    final String prerequisites = download.map(release -> """
        No usable Node.js 24+ and npm pair. Download %s
        to the workspace root with its original filename. Verify SHA-256 %s
        before extracting into a subdirectory. Keep the archive for Canai. Use the bundled
        node and npm locally. Check both versions. Do not install anything globally.
        """.formatted(release.url(), release.sha256())).orElse("""
        Reuse the verified Node.js 24+ and npm. CANAI_NODE is the executable and
        CANAI_NPM_CLI the npm JS entry point. Invoke the latter using that executable.
        Prepend its bin directory to the command PATH if necessary.
        """);
    return """
        Prepare only local dependencies for all boards. Work non-interactively.
        Inspect platform, CPU, libc, tools and package errors as needed. Run local commands,
        download official release files over HTTPS, diagnose failures, correct and retry
        independently until verified or blocked. Use this private workspace for installs,
        extraction, caches and temporary files. Do not access credentials, sessions,
        encryption keys, repositories or board data. Never contact a homeserver, sign in,
        join rooms, send messages, change settings or modify system installations.
        """ + prerequisites + """
        Stage @matrix-org/matrix-sdk-crypto-nodejs@0.8.0 under
        node_modules/@matrix-org/matrix-sdk-crypto-nodejs with exactly one matching native
        .node asset. Preserve original package.json, LICENSE, index.js and binary bytes.
        Choose the method. If npm or postinstall fails, use proxy-aware tools like curl
        (curl.exe on Windows) and tar to extract the package from registry.npmjs.org
        and download the matching matrix-org/matrix-rust-sdk-crypto-nodejs v0.8.0 release
        from GitHub. Use api.github.com for asset metadata. Keep TLS verification on.
        If curl fails certificate checks, try fetch with node --use-env-proxy when
        supported. For extraction errors, create the package directory first and extract
        only package/package.json, package/index.js and package/LICENSE from the tarball.
        Test the native load and getVersions() locally. Canai independently verifies
        and publishes. Never print secrets, private paths, environment dumps or logs.
        Send progress JSON like {"progress":40,"message":"sdk"} on stage changes.
        Use integer 10-85 and message node, npm, sdk, native, load or repair.
        Finish with only {"status":"staged"} or, if still blocked, a JSON diagnostic
        like {"status":"failed","operation":"native","cause":"tls"}.
        operation: node, npm, sdk, native, load. cause: sandbox, network, tls, permissions,
        space, platform, integrity, extract, incompatible or unknown.
        """ + correction;
  }
}
