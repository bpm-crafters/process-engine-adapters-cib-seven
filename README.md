# Process Engine Adapter CIB Seven

[![incubating](https://img.shields.io/badge/lifecycle-INCUBATING-orange.svg)](https://github.com/holisticon#open-source-lifecycle)
[![Development branches](https://github.com/bpm-crafters/process-engine-adapters-cib-seven/actions/workflows/development.yml/badge.svg)](https://github.com/bpm-crafters/process-engine-adapters-cib-seven/actions/workflows/development.yml)
[![Maven Central Version](https://img.shields.io/maven-central/v/dev.bpm-crafters.process-engine-adapters/process-engine-adapter-cib-seven-bom)](https://maven-badges.herokuapp.com/maven-central/dev.bpm-crafters.process-engine-adapters/process-engine-adapter-cib-seven-bom)

## Purpose of the library

This library provides an adapter implementation of [Process Engine API](https://github.com/bpm-crafters/process-engine-api) for [CIB Seven](https://github.com/cibseven/cibseven) process engine.

## 📚 Documentation

The documentation can be found [here](https://bpm-crafters.github.io/process-engine-api-docs/stable/) or in its
respective [repository](https://github.com/bpm-crafters/process-engine-api-docs).

## Compatibility

| Adapter Version                                                                                        | CIB Seven Version | API Version | Spring Boot |
|--------------------------------------------------------------------------------------------------------|-------------------|-------------|-------------|
| [2026.12.2](https://github.com/bpm-crafters/process-engine-adapters-cib-seven/releases/tag/2026.12.2)  | 3.0.0             | 1.8         | 4.0         |
| [2026.12.1](https://github.com/bpm-crafters/process-engine-adapters-cib-seven/releases/tag/2026.12.1)  | 2.2.0             | 1.8         | 4.0         |
| [2026.11.2](https://github.com/bpm-crafters/process-engine-adapters-cib-seven/releases/tag/2026.11.2)  | 2.2.0             | 1.8         | 4.0         |
| [2026.11.1](https://github.com/bpm-crafters/process-engine-adapters-cib-seven/releases/tag/2026.11.1)  | 2.2.0             | 1.8         | 4.0         |
| [2026.09.1](https://github.com/bpm-crafters/process-engine-adapters-cib-seven/releases/tag/2026.09.1)  | 2.2.0             | 1.7         | 4.0         |
| [2026.08.1](https://github.com/bpm-crafters/process-engine-adapters-cib-seven/releases/tag/2026.08.1)  | 2.2.0             | 1.7         | 4.0         |
| [2026.07.1](https://github.com/bpm-crafters/process-engine-adapters-cib-seven/releases/tag/2026.07.1)  | 2.2.0             | 1.7         | 4.0         |
| [2026.04.1](https://github.com/bpm-crafters/process-engine-adapters-cib-seven/releases/tag/2026.04.1)  | 2.1.0             | 1.5         | 3.5         |
| [2026.02.1](https://github.com/bpm-crafters/process-engine-adapters-cib-seven/releases/tag/2026.02.1)  | 2.1.0             | 1.5         | 3.5         |
| [2025.12.1](https://github.com/bpm-crafters/process-engine-adapters-cib-seven/releases/tag/2025.12.1)  | 2.1.0             | 1.4         | 3.5         |

### Spring Boot 4

The adapter starter requires Spring Boot 4. The CIB seven engine starters are `provided`
dependencies of the adapter, so your application brings them itself (e.g.
`cibseven-bpm-spring-boot-starter`, `cibseven-bpm-spring-boot-starter-webapp`). If you are on
CIB seven 2.2.0, use the `-4` variants (e.g. `cibseven-bpm-spring-boot-starter-4`) instead, because
the regular 2.x starters are based on Spring Boot 3.

The CIB seven starters do not bring a connection pool, and the 2.2.0 `-4` variants also lack
`spring-boot-jdbc` with the DataSource / transaction manager auto-configurations — add
`spring-boot-starter-jdbc` (or `-data-jpa`) to your application.

If you are still on Spring Boot 3.5, stay on adapter version `2026.04.1`.



## Anatomy

- [`process-engine-adapter-cib-seven-testing`](https://central.sonatype.com/artifact/dev.bpm-crafters.process-engine-adapters/process-engine-adapter-cib-seven-testing): Test fixtures and utilities for testing CIB Seven adapters
- [`process-engine-adapter-cib-seven-embedded-core`](https://central.sonatype.com/artifact/dev.bpm-crafters.process-engine-adapters/process-engine-adapter-cib-seven-embedded-core): CIB Seven Embedded Adapter implementation
- [`process-engine-adapter-cib-seven-embedded-spring-boot-starter`](https://central.sonatype.com/artifact/dev.bpm-crafters.process-engine-adapters/process-engine-adapter-cib-seven-embedded-spring-boot-starter): CIB Seven Embedded Adapter Spring Boot Starter
- [`process-engine-adapter-cib-seven-embedded-testing`](https://central.sonatype.com/artifact/dev.bpm-crafters.process-engine-adapters/process-engine-adapter-cib-seven-embedded-testing): [Process Engine API Testing](https://github.com/bpm-crafters/process-engine-api-testing) support running an in-memory CIB Seven engine
- [`process-engine-adapter-cib-seven-remote-core`](https://central.sonatype.com/artifact/dev.bpm-crafters.process-engine-adapters/process-engine-adapter-cib-seven-remote-core): CIB Seven Remote (REST) Adapter implementation
- [`process-engine-adapter-cib-seven-remote-spring-boot-starter`](https://central.sonatype.com/artifact/dev.bpm-crafters.process-engine-adapters/process-engine-adapter-cib-seven-remote-spring-boot-starter): CIB Seven Remote (REST) Adapter Spring Boot Starter
- [`process-engine-adapter-cib-seven-remote-testing`](https://central.sonatype.com/artifact/dev.bpm-crafters.process-engine-adapters/process-engine-adapter-cib-seven-remote-testing): [Process Engine API Testing](https://github.com/bpm-crafters/process-engine-api-testing) support running against a remote CIB Seven engine (Testcontainers or a given URL)
- [`process-engine-adapter-cib-seven-bom`](https://central.sonatype.com/artifact/dev.bpm-crafters.process-engine-adapters/process-engine-adapter-cib-seven-bom): Maven BOM containing dependency definitions.

## Usage

Add the BOM to your Maven project and add the corresponding adapter implementation:

```xml
<dependency>
  <groupId>dev.bpm-crafters.process-engine-adapters</groupId>
  <artifactId>process-engine-adapter-cib-seven-bom</artifactId>
  <version>${process-engine-adapter-cib-seven.version}</version>
  <scope>import</scope>
  <type>pom</type>
</dependency>
```

