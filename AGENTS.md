# AGENTS.md

CIB seven implementation of the BPM Crafters Process Engine API: a Maven multi-module build with Kotlin adapter libraries, Spring Boot starters, test support and Java examples. The [README](README.md) describes the published modules.

## Build and test

Use JDK 21 and the Maven wrapper.

```bash
# Full build, as in CI
./mvnw clean verify -B -ntp -T4

# One module and the modules it depends on
./mvnw verify -pl engine-adapter/cib-seven-embedded-core -am

# One test class
./mvnw verify -pl engine-adapter/cib-seven-remote-spring-boot-starter -am -Dtest=CibSevenRemoteStartProcessApiITest -Dsurefire.failIfNoSpecifiedTests=false

# Compile and package only, without tests and examples
./mvnw clean verify -T4 -DskipTests -DskipExamples
```

- `*ITest` classes run together with the unit tests in the `test` phase; there is no separate integration test phase.
- The tests of `cib-seven-remote-spring-boot-starter` and `cib-seven-remote-testing` start CIB seven with Testcontainers and need a running container engine.

## Working agreements

- Write code, documentation, commits and pull requests in English.
- Before editing, inspect the embedded or remote counterpart (`cib-seven-embedded-*` and `cib-seven-remote-*`) and the matching core or starter module. Keep them symmetric, and check whether both sides need the same change.
- Keep engine access in the `*-core` modules, Spring wiring and properties in the `*-spring-boot-starter` modules, and code shared by both adapters in `cib-seven-adapter-common`.
- Prefer small, module-scoped changes. Add abstraction layers or compatibility shims only when the task requires them.
- Place new code in the existing concern-based packages (`correlation`, `deploy`, `process`, `task`) and follow the established suffixes: `*ApiImpl`, `*AutoConfiguration`, `*Properties`, `*Condition`, `*Test`, `*ITest`.
- Register new auto-configurations in the starter's `AutoConfiguration.imports`.
- Add tests, dependencies or formatting changes only when the requested change needs them.
- Comment only non-obvious invariants or engine-specific behavior, short and factual.
- Leave `target/` and the bundled Cockpit scripts under `examples/java-cib-seven-embedded/src/main/resources/META-INF/resources/webjars` alone unless the task is about them.
- Ask when it is unclear whether work belongs in the adapter modules, the starters, the test support (`engine-adapter/adapter-testing`, `testing/*`) or the examples.
- Branch from `develop` and target it with pull requests. A push to `master` publishes a release to Maven Central.
