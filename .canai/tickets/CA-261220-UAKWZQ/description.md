Make Matrix encryption available as part of the Canai application distribution. Users should be able to configure Matrix without installing additional runtimes, package managers, native libraries or external clients.

Integrate Trixnity using its JVM artifacts, Vodozemac encryption driver and required supporting dependencies. Prefer its lightweight bot mode and keep the integration behind a narrow Java-facing adapter. Use established cryptographic implementations throughout.

Canai uses Java 21 and Spring Boot 3.5.16. Its dependency management selects Kotlin 1.9.25, whereas the investigated Trixnity packages use Kotlin 2.3.21. Select compatible maintained versions and resolve dependency management conflicts without unnecessarily changing unrelated application dependencies.

The exact native libraries included in Trixnity’s JVM distribution remain unverified. Inspect the published artifacts and verify actual native loading from the packaged Canai application. Establish the supported operating systems and CPU architectures, including Windows and Linux. Investigate macOS and ARM coverage and explicitly identify any gaps. A Kotlin/Native target listing alone is insufficient evidence of JVM support.

Keep this work focused on packaging, library compatibility and the integration boundary. Avoid introducing a separate background service, runtime downloads or a user-selectable Matrix implementation.