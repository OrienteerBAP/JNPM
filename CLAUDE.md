# CLAUDE.md

JNPM is a Java implementation of the NPM client: query the registry, download tarballs, traverse
dependencies and install packages from Java, a CLI, a Maven plugin or a CDN servlet.
It is a published library (Maven Central, `org.orienteer.jnpm`). Public API changes reach users.

## The loop

```bash
mvn -B verify                    # the one check: compile, tests, checkstyle, javadoc. ~10 s, no network
mvn test -pl jnpm -Dtest=CDNTest # one test class
mvn -B verify -Plive-tests       # same tests + 3 live-only ones against real registry.npmjs.org
```

A change is done when `mvn -B verify` is green. Run `-Plive-tests` as well when the change touches
registry calls, deserialization (`dm/`), download or traversal.

## Rules

- **Java 8 source level.** No `var`, no `List.of`, no records, no text blocks. CI builds on JDK 8.
- **Checkstyle fails the build** at `verify` (`check_style.xml`, main code only):
  - every public type needs a Javadoc comment
  - every new package needs a `package-info.java`
  - lines up to 200 characters, no `main` outside `cli/JNPM`
- **Tabs for indentation**, as in the existing code.
- **Never deploy or release.** `mvn deploy` and `mvn release:*` publish to Maven Central and are
  denied in `.claude/settings.json`. A push to `master` deploys a snapshot from CI.
- **No new dependency without asking.** `jnpm` ships as a library and as an uber JAR.
- Versions of dependencies live in `dependencyManagement` of the parent `pom.xml`.
- Servlet API, Wicket and Lombok are `provided`: code in `cdn/` must not leak into the core path.

## Tests

- Every test class configures the service through `TestRegistry` (`TestRegistry.configure()` or
  `TestRegistry.settings()`). Never call `JNPMSettings.builder()` directly in a test: it would
  point at the real registry and at `~/.jnpm`.
- **Default mode is replay**: a local MockWebServer serves fixtures from
  `jnpm/src/test/resources/registry` (and `maven/src/test/resources/registry`).
- A package without a fixture answers 404, which JNPM treats as "package not found" (`null` or an
  empty `Maybe`). Look for `TestRegistry: 404 for ...` in the test output before suspecting the code.
- **New package in a test**: add it to `jnpm/src/test/record-fixtures.sh`, run the script, commit
  the fixtures. Keep them small: trim versions, repack tarballs.
- **Live-only tests** start with `TestRegistry.assumeLive()` and are skipped in replay mode. Use it
  only when a test needs hundreds of packages.
- `JNPMService` is a JVM-wide singleton and can be configured once. Surefire runs 3 forks, so each
  test class may get its own JVM or share one: do not rely on either.
- Test homes: `target/.jnpm` (replay) and `target/.jnpm-live` (live). Tarballs are cached there
  between runs: use `mvn clean` when a result looks stale.
- `TestRegistry` exists twice (once per module) on purpose: test code is not shared between modules.

## Map

| Where | What |
|---|---|
| `jnpm/.../JNPMService.java` | Entry point, singleton, synchronous API. `JNPMSettings` holds configuration |
| `jnpm/.../RxJNPMService.java` | Retrofit interface plus RxJava2 default methods: version matching, `traverse` |
| `jnpm/.../JNPMCallAdapter.java` | Turns HTTP 404 and 405 into an empty `Maybe` |
| `jnpm/.../dm/` | Jackson models of registry documents: `PackageInfo`, `VersionInfo`, search |
| `jnpm/.../traversal/` | `TraversalTree`, `TraversalContext`, `ITraversalRule` (prod, dev, optional, peer) |
| `jnpm/.../InstallationStrategy.java` | 7 layouts: `FLAT`, `NPM`, `SIMPLE`, `SIMPLE_VERSIONED`, `WEBJARS`, `ONE_DUMP`, `DIST` |
| `jnpm/.../JNPMUtils.java` | Tarball reading and extraction, MIME types, version predicates |
| `jnpm/.../cdn/` | `CDNServlet`, `CDNWicketResource`, `CDNRequest` (URL parsing, redirects) |
| `jnpm/.../cli/` | Picocli commands `download` and `extract`; `java -jar jnpm/target/jnpm-uber.jar --help` |
| `maven/.../JNPMMojo.java` | Maven plugin, goal `jnpm:install` |

Paths above are under `src/main/java/org/orienteer/`. User-facing documentation is `README.md`:
update it when the API, CLI options, plugin parameters or strategies change.

## Release (human only)

`mvn release:prepare release:perform` tags `v<version>` and deploys through the `release` profile.
The release plugin passes `-Plive-tests`, so a release cannot be built without the live tests.
