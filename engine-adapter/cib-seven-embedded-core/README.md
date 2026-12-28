# CIB7 Embedded Core Adapter

Core implementation of the [Process Engine API](https://github.com/bpm-crafters/process-engine-api) for CIB Seven embedded process engine.

## 🎯 Purpose

This module is the **framework-agnostic implementation** of the Process Engine API for CIB Seven:

- **Direct adapter** - No Spring Boot or other framework dependencies
- **Foundation** - Base for framework-specific adapters (e.g., Spring Boot starter)
- **Maximum control** - Programmatic configuration and lifecycle management

Use this when you need direct integration with CIB Seven without framework overhead.

## 🏗️ Architecture

This module implements the Process Engine API interfaces for CIB Seven embedded engine:

```
Process Engine API (Interface)
       ↓ implements
CIB7 Embedded Core (this module)
       ↓ uses
CIB Seven Engine
```

### Key Components

**Process Management:**

- `StartProcessApiImpl` - Start process instances
- `DeploymentApiImpl` - Deploy process definitions

**Task Management:**

- `CibSevenTaskSubscriptionApiImpl` - Subscribe to external/service tasks
- `CibSevenServiceTaskCompletionApiImpl` - Complete service tasks
- `CibSevenUserTaskCompletionApiImpl` - Complete user tasks
- `CibSevenUserTaskModificationApiImpl` - Modify user task properties

**Message & Signal:**

- `CorrelationApiImpl` - Correlate messages to process instances
- `SignalApiImpl` - Broadcast signals

## ⚙️ Configuration

### Maven Dependency

Set `cibseven.version` to the CIB Seven version listed for your adapter version in the [compatibility table](../../README.md#compatibility).

```xml

<dependencyManagement>
  <dependencies>
    <dependency>
      <groupId>org.cibseven.bpm</groupId>
      <artifactId>cibseven-bom</artifactId>
      <version>${cibseven.version}</version>
      <scope>import</scope>
      <type>pom</type>
    </dependency>
  </dependencies>
</dependencyManagement>

<dependencies>
<dependency>
  <groupId>dev.bpm-crafters.process-engine-adapters</groupId>
  <artifactId>process-engine-adapter-cib-seven-embedded-core</artifactId>
  <version>${project.version}</version>
</dependency>
<dependency>
  <groupId>org.cibseven.bpm</groupId>
  <artifactId>cibseven-engine</artifactId>
</dependency>
</dependencies>
```

### Programmatic Usage Example

```kotlin
// Obtain CIB Seven ProcessEngine instance
val processEngine: ProcessEngine = // ... your engine initialization

// Create API implementations
val startProcessApi = StartProcessApiImpl(processEngine)
val taskSubscriptionApi = CibSevenTaskSubscriptionApiImpl(processEngine)
val taskCompletionApi = CibSevenServiceTaskCompletionApiImpl(processEngine)

// Use the APIs
val processInstance = startProcessApi.startProcessByDefinitionKey(
  definitionKey = "myProcess",
  variables = mapOf("var1" to "value1")
)
```

For complete examples, see the [Spring Boot starter](../cib-seven-embedded-spring-boot-starter/) which builds on this core.

## 🛠️ Development Setup

### Building

Build this module and its dependencies:

```bash
mvn clean install -pl engine-adapter/cib-seven-embedded-core -am
```

### Running Tests

Execute integration tests:

```bash
mvn test -pl engine-adapter/cib-seven-embedded-core
```

Tests use:

- **[adapter-testing](../adapter-testing/)** - BDD test infrastructure (JGiven stages)
- **CIB Seven test utilities** - In-memory H2 database, process assertions
- **Test JAR** - This module exports test utilities for downstream projects

### Test Structure

```
src/
├── main/kotlin/        # Core adapter implementations
│   └── dev/bpmcrafters/processengineapi/adapter/cib7/embedded/
│       ├── process/    # Process start, deployment
│       ├── task/       # Task subscription, completion, modification
│       └── correlation/ # Message correlation, signals
├── test/kotlin/        # Integration tests (BDD with JGiven)
    └── dev/bpmcrafters/processengineapi/adapter/cib7/embedded/
```

## 📚 Dependencies

**Core:**

- **Process Engine API** - Interface definitions
- **CIB Seven Engine** - Process engine (provided scope)

**Testing:**

- **adapter-testing** - Test fixtures and JGiven stages
- **CIB Seven test utilities** - JUnit5, assertions, mockito
