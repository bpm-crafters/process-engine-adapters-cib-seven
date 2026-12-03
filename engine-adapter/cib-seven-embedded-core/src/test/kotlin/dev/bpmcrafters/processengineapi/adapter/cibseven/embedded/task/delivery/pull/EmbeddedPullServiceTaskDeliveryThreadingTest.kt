package dev.bpmcrafters.processengineapi.adapter.cibseven.embedded.task.delivery.pull

import dev.bpmcrafters.processengineapi.adapter.cibseven.common.task.ExternalTaskNotFoundException
import dev.bpmcrafters.processengineapi.adapter.cibseven.embedded.shared.EngineCommandExecutor
import dev.bpmcrafters.processengineapi.adapter.cibseven.embedded.task.completion.CibSevenServiceTaskCompletionApiImpl
import dev.bpmcrafters.processengineapi.adapter.cibseven.embedded.task.delivery.pull.EmbeddedPullServiceTaskDeliveryMetrics.DropReason.EXPIRED_WHILE_IN_QUEUE
import dev.bpmcrafters.processengineapi.adapter.cibseven.embedded.task.delivery.pull.EmbeddedPullServiceTaskDeliveryMetrics.DropReason.NO_MATCHING_SUBSCRIPTIONS
import dev.bpmcrafters.processengineapi.adapter.cibseven.embedded.task.delivery.pull.EmbeddedPullServiceTaskDeliveryMetrics.FetchAndLockSkipReason.QUEUE_FULL
import dev.bpmcrafters.processengineapi.impl.task.InMemSubscriptionRepository
import dev.bpmcrafters.processengineapi.impl.task.TaskSubscriptionHandle
import dev.bpmcrafters.processengineapi.task.TaskInformation
import dev.bpmcrafters.processengineapi.task.CompleteTaskCmd
import dev.bpmcrafters.processengineapi.task.TaskType
import dev.bpmcrafters.processengineapi.test.assertMissingTaskLoggedOnce
import dev.bpmcrafters.processengineapi.test.captureAdapterLogs
import org.assertj.core.api.Assertions.assertThat
import org.awaitility.kotlin.await
import org.awaitility.kotlin.untilAsserted
import org.cibseven.bpm.engine.ExternalTaskService
import org.cibseven.bpm.engine.exception.NotFoundException
import org.cibseven.bpm.engine.externaltask.ExternalTask
import org.cibseven.bpm.engine.externaltask.ExternalTaskQuery
import org.cibseven.bpm.engine.externaltask.ExternalTaskQueryBuilder
import org.cibseven.bpm.engine.externaltask.ExternalTaskQueryTopicBuilder
import org.cibseven.bpm.engine.externaltask.LockedExternalTask
import org.cibseven.bpm.engine.variable.Variables
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.assertAll
import org.junit.jupiter.api.assertThrows
import org.mockito.Mockito.RETURNS_SELF
import org.mockito.kotlin.any
import org.mockito.kotlin.anyOrNull
import org.mockito.kotlin.atLeast
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.eq
import org.mockito.kotlin.inOrder
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.times
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.time.Duration
import java.time.Instant
import java.util.Date
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit.MILLISECONDS
import java.util.concurrent.TimeUnit.SECONDS

@Timeout(30)
internal class EmbeddedPullServiceTaskDeliveryThreadingTest {

  private val workerId = "worker"
  private val slowTopic = "slow-topic"
  private val fastTopic = "fast-topic"
  private val failingTopic = "failing-topic"
  private val erroringTopic = "erroring-topic"
  private val missingTopic = "missing-topic"
  private val configuredRetries = 3

  private val externalTaskService = mock<ExternalTaskService>()
  private val fetchAndLockBuilder = mock<ExternalTaskQueryBuilder>()
  private val existingTasksQuery = mock<ExternalTaskQuery>(defaultAnswer = RETURNS_SELF)
  private val subscriptionRepository = InMemSubscriptionRepository()
  private val executor = ThreadPoolExecutor(2, 2, 0, MILLISECONDS, LinkedBlockingQueue())
  private val metrics = mock<EmbeddedPullServiceTaskDeliveryMetrics>()

  private val taskDelivery = EmbeddedPullServiceTaskDelivery(
    externalTaskService = externalTaskService,
    workerId = workerId,
    subscriptionRepository = subscriptionRepository,
    maxTasks = 10,
    lockDurationInSeconds = 60,
    retryTimeoutInSeconds = 10,
    retries = configuredRetries,
    executorService = executor,
    metrics = metrics,
  )

  private val slowTasksMayFinish = CountDownLatch(1)
  private val startedTaskIds = CopyOnWriteArrayList<String>()
  private val finishedTaskIds = CopyOnWriteArrayList<String>()
  private val terminatedTaskIds = CopyOnWriteArrayList<String>()
  private val terminationReasons = CopyOnWriteArrayList<Any?>()

  @BeforeEach
  fun setUp() {
    subscribe(slowTopic) { taskId ->
      startedTaskIds.add(taskId)
      slowTasksMayFinish.await()
      finishedTaskIds.add(taskId)
    }
    subscribe(fastTopic) { taskId ->
      startedTaskIds.add(taskId)
      finishedTaskIds.add(taskId)
    }
    subscribe(failingTopic) { taskId ->
      startedTaskIds.add(taskId)
      throw IllegalStateException("handler failed")
    }

    whenever(externalTaskService.fetchAndLock(any(), any())).thenReturn(fetchAndLockBuilder)
    whenever(fetchAndLockBuilder.topic(any(), any())).thenReturn(mock<ExternalTaskQueryTopicBuilder>(defaultAnswer = RETURNS_SELF))
    whenever(externalTaskService.createExternalTaskQuery()).thenReturn(existingTasksQuery)
  }

  @AfterEach
  fun tearDown() {
    slowTasksMayFinish.countDown()
    executor.shutdownNow()
    executor.awaitTermination(10, SECONDS)
  }

  @Test
  fun `slow task does not block delivery of a fast task`() {
    doReturn(listOf(lockedTask("slow", slowTopic)), listOf(lockedTask("fast", fastTopic)))
      .whenever(fetchAndLockBuilder).execute()

    taskDelivery.refresh()
    await untilAsserted { assertThat(startedTaskIds).containsExactly("slow") }

    taskDelivery.refresh()
    await untilAsserted { assertThat(finishedTaskIds).containsExactly("fast") }
  }

  @Test
  fun `fetches only as many tasks as worker threads are free`() {
    doReturn(listOf(lockedTask("slow-1", slowTopic)), listOf(lockedTask("slow-2", slowTopic)))
      .whenever(fetchAndLockBuilder).execute()

    taskDelivery.refresh()
    taskDelivery.refresh()
    taskDelivery.refresh()

    inOrder(externalTaskService, metrics) {
      verify(externalTaskService).fetchAndLock(2, workerId)
      verify(externalTaskService).fetchAndLock(1, workerId)
      verify(metrics).incrementFetchAndLockTasksSkippedCounter(QUEUE_FULL)
    }
    verify(externalTaskService, times(2)).fetchAndLock(any(), any())
  }

  @Test
  fun `records fetched, completed and timed deliveries per topic`() {
    doReturn(listOf(lockedTask("fast-1", fastTopic), lockedTask("fast-2", fastTopic)))
      .whenever(fetchAndLockBuilder).execute()

    taskDelivery.refresh()

    await untilAsserted { verify(metrics, times(2)).incrementCompletedTasksCounter(fastTopic) }
    verify(metrics).incrementFetchedAndLockedTasksCounter(fastTopic, 2)
    verify(metrics, times(2)).recordTaskQueueTime(eq(fastTopic), any())
    verify(metrics, times(2)).recordTaskExecutionTime(eq(fastTopic), any())
  }

  @Test
  fun `task without matching subscription is dropped`() {
    doReturn(listOf(lockedTask("unknown", "unknown-topic"))).whenever(fetchAndLockBuilder).execute()

    taskDelivery.refresh()

    verify(metrics).incrementDroppedTasksCounter("unknown-topic", NO_MATCHING_SUBSCRIPTIONS)
    assertThat(executor.taskCount).isZero()
  }

  @Test
  fun `task whose lock expired while waiting in the queue is dropped without delivery`() {
    val expiredTask = lockedTask("expired", fastTopic, lockExpiration = Instant.now().minusSeconds(1))
    doReturn(listOf(expiredTask)).whenever(fetchAndLockBuilder).execute()

    taskDelivery.refresh()

    await untilAsserted { verify(metrics).incrementDroppedTasksCounter(fastTopic, EXPIRED_WHILE_IN_QUEUE) }
    assertThat(startedTaskIds).isEmpty()
    verify(metrics, never()).incrementCompletedTasksCounter(any())
  }

  @Test
  fun `reports the number of tasks still locked by the worker`() {
    doReturn(3L).whenever(existingTasksQuery).count()

    taskDelivery.refresh()

    verify(existingTasksQuery).workerId(workerId)
    assertThat(taskDelivery.stillLockedTasksGauge.get()).isEqualTo(3)
  }

  @Test
  fun `fetches again after a running task has finished`() {
    doReturn(listOf(lockedTask("fast", fastTopic)), emptyList<LockedExternalTask>())
      .whenever(fetchAndLockBuilder).execute()

    taskDelivery.refresh()
    await untilAsserted {
      taskDelivery.refresh()
      verify(externalTaskService, atLeast(2)).fetchAndLock(2, workerId)
    }
  }

  @Test
  fun `running task offered again is not started a second time`() {
    doReturn(listOf(lockedTask("slow", slowTopic)))
      .whenever(fetchAndLockBuilder).execute()

    taskDelivery.refresh()
    taskDelivery.refresh()

    assertThat(executor.taskCount).isEqualTo(1)
  }

  @Test
  fun `running task is not terminated although it is not fetched again`() {
    doReturn(listOf(lockedTask("slow", slowTopic)), emptyList<LockedExternalTask>())
      .whenever(fetchAndLockBuilder).execute()
    doReturn(emptyList<ExternalTask>()).whenever(existingTasksQuery).list()

    taskDelivery.refresh()
    await untilAsserted { assertThat(startedTaskIds).containsExactly("slow") }
    taskDelivery.refresh()

    assertThat(terminatedTaskIds).isEmpty()
  }

  @Test
  fun `delivered task that still exists in the engine is not terminated`() {
    doReturn(listOf(lockedTask("fast", fastTopic)), emptyList<LockedExternalTask>())
      .whenever(fetchAndLockBuilder).execute()
    val stillExistingTask = mock<ExternalTask> { on { id } doReturn "fast" }
    doReturn(listOf(stillExistingTask)).whenever(existingTasksQuery).list()

    taskDelivery.refresh()
    await untilAsserted { assertThat(finishedTaskIds).containsExactly("fast") }
    taskDelivery.refresh()

    assertThat(terminatedTaskIds).isEmpty()
  }

  @Test
  fun `delivered task that is gone from the engine is terminated`() {
    doReturn(listOf(lockedTask("fast", fastTopic)), emptyList<LockedExternalTask>())
      .whenever(fetchAndLockBuilder).execute()
    doReturn(emptyList<ExternalTask>()).whenever(existingTasksQuery).list()

    taskDelivery.refresh()
    await untilAsserted { assertThat(finishedTaskIds).containsExactly("fast") }
    taskDelivery.refresh()

    await untilAsserted { assertThat(terminatedTaskIds).containsExactly("fast") }
    verify(metrics).incrementTerminatedTasksCounter(fastTopic)
  }

  @Test
  fun `failed delivery fails the task and terminates it with reason delete`() {
    doReturn(listOf(lockedTask("failing", failingTopic)))
      .whenever(fetchAndLockBuilder).execute()

    taskDelivery.refresh()

    await untilAsserted { assertThat(terminatedTaskIds).containsExactly("failing") }
    assertThat(terminationReasons).containsExactly(TaskInformation.DELETE)
    assertThat(subscriptionRepository.getActiveSubscriptionForTask("failing")).isNull()
    verify(externalTaskService).handleFailure(eq("failing"), eq(workerId), eq("handler failed"), any(), any())
    verify(metrics).incrementFailedTasksCounter(failingTopic)
    verify(metrics, never()).incrementCompletedTasksCounter(any())
  }

  @Test
  fun `first failed delivery hands the configured retries to the engine`() {
    doReturn(listOf(lockedTask("failing", failingTopic, retries = null)))
      .whenever(fetchAndLockBuilder).execute()

    taskDelivery.refresh()

    await untilAsserted {
      verify(externalTaskService).handleFailure(eq("failing"), eq(workerId), any(), eq(configuredRetries), any())
    }
  }

  @Test
  fun `repeated failed delivery decrements the retries of the task`() {
    doReturn(listOf(lockedTask("failing", failingTopic, retries = 3)))
      .whenever(fetchAndLockBuilder).execute()

    taskDelivery.refresh()

    await untilAsserted {
      verify(externalTaskService).handleFailure(eq("failing"), eq(workerId), any(), eq(2), any())
    }
  }

  @Test
  fun `task is delivered again after its failure could not be reported`() {
    doThrow(IllegalStateException("database unavailable"))
      .whenever(externalTaskService).handleFailure(any(), any(), anyOrNull(), any(), any())
    doReturn(listOf(lockedTask("failing", failingTopic))).whenever(fetchAndLockBuilder).execute()
    val failingTaskInEngine = mock<ExternalTask> { on { id } doReturn "failing" }
    doReturn(listOf(failingTaskInEngine)).whenever(existingTasksQuery).list()

    taskDelivery.refresh()
    await untilAsserted { assertThat(terminatedTaskIds).containsExactly("failing") }
    taskDelivery.refresh()

    await untilAsserted {
      assertThat(startedTaskIds).containsExactly("failing", "failing")
      assertThat(terminatedTaskIds).containsExactly("failing", "failing")
    }
    assertThat(terminationReasons).containsOnly(TaskInformation.DELETE)
  }

  @Test
  fun `error thrown by the handler is reported as failure`() {
    subscribe(erroringTopic) { throw NoClassDefFoundError("missing class") }
    doReturn(listOf(lockedTask("erroring", erroringTopic, retries = 2))).whenever(fetchAndLockBuilder).execute()

    taskDelivery.refresh()

    await untilAsserted { assertThat(terminatedTaskIds).containsExactly("erroring") }
    verify(externalTaskService).handleFailure("erroring", workerId, "missing class", 1, 10_000)
  }

  @Test
  fun `missing task wrapped by the handler ends delivery without reporting failure`() {
    val missing = NotFoundException("Cannot find external task with id '1'")
    doThrow(missing).whenever(externalTaskService).complete(eq("1"), eq(workerId), any())
    val completionApi = CibSevenServiceTaskCompletionApiImpl(
      workerId, externalTaskService, subscriptionRepository, mock(), EngineCommandExecutor { it.run() }
    )
    lateinit var completionFailure: Throwable
    subscribe(missingTopic) { taskId ->
      val failure = assertThrows<ExecutionException> {
        completionApi.completeTask(CompleteTaskCmd(taskId) { emptyMap() }).get()
      }
      completionFailure = requireNotNull(failure.cause)
      throw RuntimeException(failure)
    }
    doReturn(listOf(lockedTask("1", missingTopic, retries = 2))).whenever(fetchAndLockBuilder).execute()

    val logs = captureAdapterLogs {
      taskDelivery.refresh()
      await untilAsserted { assertThat(executor.completedTaskCount).isEqualTo(1) }
    }

    assertAll(
      { assertMissingTaskLoggedOnce(logs, "1") },
      { verify(externalTaskService, never()).handleFailure(eq("1"), any(), anyOrNull(), any(), any()) },
      { assertThat((completionFailure as ExternalTaskNotFoundException).taskId).isEqualTo("1") },
      { assertThat(completionFailure.cause).isSameAs(missing) },
      { assertThat(terminatedTaskIds).containsExactly("1") },
      { assertThat(terminationReasons).containsExactly(TaskInformation.DELETE) },
      { assertThat(subscriptionRepository.getActiveSubscriptionForTask("1")).isNull() },
      { assertThat(subscriptionRepository.getTaskSubscriptions().map { it.taskDescriptionKey }).contains(missingTopic) }
    )
  }

  private fun subscribe(topic: String, action: (String) -> Unit) {
    subscriptionRepository.createTaskSubscription(
      TaskSubscriptionHandle(
        taskType = TaskType.EXTERNAL,
        payloadDescription = null,
        restrictions = mapOf(),
        taskDescriptionKey = topic,
        action = { taskInformation, _ -> action(taskInformation.taskId) },
        termination = { taskInformation ->
          terminationReasons.add(taskInformation.meta[TaskInformation.REASON])
          terminatedTaskIds.add(taskInformation.taskId)
        }
      )
    )
  }

  private fun lockedTask(
    id: String,
    topic: String,
    retries: Int? = null,
    lockExpiration: Instant = Instant.now().plus(Duration.ofMinutes(1)),
  ): LockedExternalTask = mock {
    on { this.id } doReturn id
    on { topicName } doReturn topic
    on { this.retries } doReturn retries
    on { variables } doReturn Variables.createVariables()
    on { lockExpirationTime } doReturn Date.from(lockExpiration)
  }
}
