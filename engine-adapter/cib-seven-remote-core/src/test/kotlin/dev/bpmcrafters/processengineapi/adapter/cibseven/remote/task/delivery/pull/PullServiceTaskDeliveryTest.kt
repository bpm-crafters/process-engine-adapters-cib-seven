package dev.bpmcrafters.processengineapi.adapter.cibseven.remote.task.delivery.pull

import dev.bpmcrafters.processengineapi.adapter.cibseven.common.task.ExternalTaskNotFoundException
import dev.bpmcrafters.processengineapi.adapter.cibseven.remote.task.completion.FeignServiceTaskCompletionApiImpl
import dev.bpmcrafters.processengineapi.adapter.cibseven.remote.variables.ValueMapper
import dev.bpmcrafters.processengineapi.impl.task.InMemSubscriptionRepository
import dev.bpmcrafters.processengineapi.impl.task.TaskSubscriptionHandle
import dev.bpmcrafters.processengineapi.task.CompleteTaskCmd
import dev.bpmcrafters.processengineapi.task.TaskInformation
import dev.bpmcrafters.processengineapi.task.TaskInformation.Companion.DELETE
import dev.bpmcrafters.processengineapi.task.TaskInformation.Companion.REASON
import dev.bpmcrafters.processengineapi.task.TaskType
import dev.bpmcrafters.processengineapi.test.assertMissingTaskLoggedOnce
import dev.bpmcrafters.processengineapi.test.captureAdapterLogs
import org.assertj.core.api.Assertions.assertThat
import org.cibseven.bpm.engine.variable.Variables
import org.cibseven.community.rest.client.api.ExternalTaskApi
import org.cibseven.community.rest.client.dto.ExternalTaskFailureDto
import org.cibseven.community.rest.client.dto.LockedExternalTaskDto
import org.cibseven.community.rest.client.invoker.ApiException
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertAll
import org.junit.jupiter.api.assertThrows
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.time.OffsetDateTime
import java.util.concurrent.CompletionException
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit.MILLISECONDS

internal class PullServiceTaskDeliveryTest {

  private val workerId = "worker"
  private val topic = "topic"
  private val externalTaskApi = mock<ExternalTaskApi>()
  private val valueMapper = mock<ValueMapper>()
  private val subscriptionRepository = InMemSubscriptionRepository()
  private val executor = ThreadPoolExecutor(1, 1, 0, MILLISECONDS, LinkedBlockingQueue())
  private val taskDelivery = PullServiceTaskDelivery(
    externalTaskApi = externalTaskApi,
    processDefinitionMetaDataResolver = mock(),
    workerId = workerId,
    subscriptionRepository = subscriptionRepository,
    maxTasks = 2,
    lockDurationInSeconds = 10,
    retryTimeoutInSeconds = 10,
    retries = 1,
    executor = executor,
    valueMapper = valueMapper,
    deserializeOnServer = false,
    metrics = mock()
  )

  @AfterEach
  fun tearDown() {
    executor.shutdownNow()
  }

  @Test
  fun `missing task from REST completion ends delivery without reporting failure`() {
    val missing = notFound("""{"type":"RestException","message":"External task with id 1 does not exist"}""")
    doThrow(missing).whenever(externalTaskApi).completeExternalTaskResource(eq("1"), any())
    val completionApi = FeignServiceTaskCompletionApiImpl(workerId, externalTaskApi, subscriptionRepository, mock(), valueMapper)
    val terminated = mutableListOf<TaskInformation>()
    lateinit var completionFailure: Throwable
    val subscription = subscription(
      action = { delivered, _ ->
        val failure = assertThrows<CompletionException> {
          completionApi.completeTask(CompleteTaskCmd(delivered.taskId) { emptyMap() }).join()
        }
        completionFailure = requireNotNull(failure.cause)
        throw failure
      },
      termination = { terminated.add(it) }
    )
    subscriptionRepository.createTaskSubscription(subscription)
    val task = lockedTask("1")
    whenever(valueMapper.mapDtos(any(), any())).thenReturn(Variables.createVariables())

    val logs = captureAdapterLogs {
      taskDelivery.createTaskActionHandlerCallable(task, subscription).call()
    }

    assertAll(
      { assertMissingTaskLoggedOnce(logs, "1") },
      { verify(externalTaskApi, never()).handleFailure(eq("1"), any()) },
      { assertThat(completionFailure).isInstanceOfSatisfying(ExternalTaskNotFoundException::class.java) {
          assertThat(it.taskId).isEqualTo("1")
        } },
      { assertThat(completionFailure.cause).isSameAs(missing) },
      { assertThat(terminated.map { it.taskId to it.meta[REASON] }).containsExactly("1" to DELETE) },
      { assertThat(subscriptionRepository.getActiveSubscriptionForTask("1")).isNull() },
      { assertThat(subscriptionRepository.getTaskSubscriptions()).containsExactly(subscription) }
    )
  }

  @Test
  fun `unrelated 404 from handler follows normal failure reporting`() {
    val businessFailure = notFound("""{"message":"Order 42 not found"}""")
    val subscription = subscription(action = { _, _ -> throw RuntimeException(businessFailure) })
    subscriptionRepository.createTaskSubscription(subscription)
    val task = lockedTask("1").retries(2)
    whenever(valueMapper.mapDtos(any(), any())).thenReturn(Variables.createVariables())

    taskDelivery.createTaskActionHandlerCallable(task, subscription).call()

    val failure = argumentCaptor<ExternalTaskFailureDto>()
    verify(externalTaskApi).handleFailure(eq("1"), failure.capture())
    assertThat(failure.singleValue.retries).isEqualTo(1)
  }

  private fun subscription(
    action: (TaskInformation, Map<String, Any?>) -> Unit,
    termination: (TaskInformation) -> Unit = {}
  ) = TaskSubscriptionHandle(
    taskType = TaskType.EXTERNAL,
    restrictions = emptyMap(),
    taskDescriptionKey = topic,
    payloadDescription = null,
    action = action,
    termination = termination
  )

  private fun lockedTask(id: String): LockedExternalTaskDto = LockedExternalTaskDto()
    .id(id)
    .topicName(topic)
    .processDefinitionId("process:1:definition")
    .lockExpirationTime(OffsetDateTime.now().plusSeconds(10))
    .variables(emptyMap())

  private fun notFound(body: String) = ApiException(404, emptyMap(), body)
}
