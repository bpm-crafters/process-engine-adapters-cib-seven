---
title: Process Engine Adapter CIB Seven Embedded
---

# Decisions and supported features

## Message Correlation

Correlation API implementation supports the following restrictions:

| Key                       | Value                | Description                                                                                                   |
|---------------------------|----------------------|---------------------------------------------------------------------------------------------------------------|
| `tenantId`                | The id of the tenant | Correlates messages for process instances with given tenant id.                                               |
| `withoutTenantId`         | none                 | If restriction is present, correlate only with process instances without tenant id.                           |
| `useGlobalCorrelationKey` | `true` or `false`    | If set to false (default if not set), correlate using local variables, use global process variable otherwise. |

## Task Information

Currently, the Process Engine Adapter CIB Seven Embedded supports the following values in task information meta block, mapped from the CIB Seven engine:

The `TaskInformation.getMeta()` provides meta information about the task in form of a `Map<String, String>` for maximum compatibility. The Original Type column
denotes
the real type, you want to access if reading the field. For this purpose, `TaskInformation` offers special access methods `getMetaValueAsOffsetDate` and
`getMetaValueAsStringSet`.

### User Tasks

| Key                  | Original Type  | Description                                                                 | Example                       |
|----------------------|----------------|-----------------------------------------------------------------------------|-------------------------------|
| activityId           | String         | Id of the element in BPMN (Task definition key)                             | approve_user_task             |
| processDefinitionId  | String         | Id of process definition (given at deployment time)                         | approval_process:912834729348 |
| processDefinitionKey | String         | Id of the process element in BPMN (Process Definition key)                  | approval_process              |
| processInstanceId    | String         | Id of the process instance                                                  | a1b2c3d4-...                  |
| tenantId             | String         | Tenant Id                                                                   | my_tenant                     |
| taskName             | String         | Name of the user task (from BPMN or modified by the create listener)        | Approve Order                 |
| taskDescription      | String         | Description of the user task (from BPMN or modified by the create listener) | Approve provided order.       |
| formKey              | String         | Form key of the user task                                                   | embedded:deployment:form.html |
| assignee             | String         | Assignee of the user task                                                   | USER12345                     |
| candidateUsers       | Set\<String\>  | Set of candidate users, separated by a `,`                                  | USER12345,USER12346,USER12347 |
| candidateGroups      | Set\<String\>  | Set of candidate groups, separated by a `,`                                 | marketing,sales               |
| creationDate         | OffsetDateTime | Time stamp of task creation formatted as ISO-8601 in UTC                    | 2025-05-01T10:00:00.000Z      |
| followUpDate         | OffsetDateTime | Time stamp of task follow-up formatted as ISO-8601 in UTC                   | 2025-05-02T10:00:00.000Z      |
| dueDate              | OffsetDateTime | Time stamp of task due formatted as ISO-8601 in UTC                         | 2025-05-05T10:00:00.000Z      |
| lastUpdatedDate      | OffsetDateTime | Time stamp of task last update formatted as ISO-8601 in UTC                 | 2025-05-05T10:00:00.000Z      |

### Service Tasks

| Key                  | Original Type  | Description                                                | Example                       |
|----------------------|----------------|------------------------------------------------------------|-------------------------------|
| activityId           | String         | Id of the element in BPMN (Task definition key)            | approve_service_task          |
| activityInstanceId   | String         | Id of the activity instance of the service task            | approve_service_task:a1b2c3d4 |
| processDefinitionId  | String         | Id of process definition (given at deployment time)        | approval_process:912834729348 |
| processDefinitionKey | String         | Id of the process element in BPMN (Process Definition key) | approval_process              |
| processInstanceId    | String         | Id of the process instance                                 | a1b2c3d4-...                  |
| tenantId             | String         | Tenant Id                                                  | my_tenant                     |
| topicName            | String         | Topic name (from BPMN) for external task                   | topic_approve                 |
| creationDate         | OffsetDateTime | Time stamp of task creation formatted as ISO-8601 in UTC   | 2025-05-01T10:00:00.000Z      |

If CIB Seven confirms that a service task disappeared before a completion, BPMN error, or failure command reached it,
the command future fails with the adapter's `ExternalTaskNotFoundException`. The adapter logs the rejected command
once at `DEBUG`, even if the handler ignores the future, and ends the local delivery with reason `DELETE`. If the
exception propagates out of the handler, the adapter skips a follow-up failure command.

When a failure command omits the retry count, the default `LinearMemoryFailureRetrySupplier` counts the retries of the
task in memory, starting from the configured `retries`. If the command omits the backoff, the configured retry timeout
still applies. The supplier releases a task's retry state once the task is completed, fails for the last time or no
longer exists, and evicts the least recently used retry state above 10,000 tracked tasks per adapter instance. If an
evicted task is retried again, its count starts from the configured retries.

## Engine Command Executor

`EngineCommandExecutor` is an embedded-adapter-specific class that controls how the API calls are dispatched to the
embedded CIB Seven engine: `correlateMessage`, `sendSignal`, `startProcess`, `deploy`, the service and user task
completion commands and the user task modification commands.

Engine failures always complete the returned future exceptionally, also with a same-thread executor, so read them
with `join()` or `get()` instead of catching them around the call.

By default, all engine calls are submitted asynchronously to `ForkJoinPool.commonPool()`. This means they run on a
**different thread** from the caller and do **not** participate in the caller's `@Transactional` context — a rollback
on the calling thread will **not** roll back the engine operation.

### Customizing execution

Provide a Spring bean of type `EngineCommandExecutor` to override the default. The
auto-configured default is annotated with `@ConditionalOnMissingBean`, so your bean takes precedence automatically.

**Same-thread (synchronous) execution** — engine calls run on the calling thread and honour `@Transactional`:

```kotlin
@Bean
fun engineCommandExecutor(): EngineCommandExecutor =
  EngineCommandExecutor(Executor { it.run() })
```

**Virtual-thread execution** — lightweight concurrency without pinning platform threads:

```kotlin
@Bean
fun engineCommandExecutor(): EngineCommandExecutor =
  EngineCommandExecutor(Executors.newVirtualThreadPerTaskExecutor())
```
