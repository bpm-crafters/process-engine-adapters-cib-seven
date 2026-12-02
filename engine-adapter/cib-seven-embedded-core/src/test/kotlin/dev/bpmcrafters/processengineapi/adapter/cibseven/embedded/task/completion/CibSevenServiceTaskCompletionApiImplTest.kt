package dev.bpmcrafters.processengineapi.adapter.cibseven.embedded.task.completion

import org.mockito.kotlin.verifyNoInteractions
import dev.bpmcrafters.processengineapi.adapter.cibseven.common.task.ExternalTaskNotFoundException
import dev.bpmcrafters.processengineapi.adapter.cibseven.embedded.shared.EngineCommandExecutor
import dev.bpmcrafters.processengineapi.impl.task.SubscriptionRepository
import dev.bpmcrafters.processengineapi.task.CompleteTaskCmd
import dev.bpmcrafters.processengineapi.task.FailTaskCmd
import org.assertj.core.api.Assertions.assertThat
import org.cibseven.bpm.engine.ExternalTaskService
import org.cibseven.bpm.engine.exception.NotFoundException
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.kotlin.any
import org.mockito.kotlin.doThrow
import org.mockito.kotlin.eq
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.time.Duration
import java.util.concurrent.ExecutionException

internal class CibSevenServiceTaskCompletionApiImplTest {

  private val externalTaskService = mock<ExternalTaskService>()
  private val completionApi = CibSevenServiceTaskCompletionApiImpl(
    workerId = "worker",
    externalTaskService = externalTaskService,
    subscriptionRepository = mock<SubscriptionRepository>(),
    failureRetrySupplier = FixedFailureRetrySupplier,
    commandExecutor = EngineCommandExecutor { it.run() }
  )

  @Test
  fun `failTask passes provided retryBackoff in milliseconds to cib seven engine`() {
    completionApi.failTask(
      FailTaskCmd("task", "reason", "details", 2, Duration.ofSeconds(3))
    ).join()

    verify(externalTaskService).handleFailure("task", "worker", "reason", "details", 2, 3_000)
  }

  @Test
  fun `failTask converts supplier retry timeout seconds to milliseconds`() {
    completionApi.failTask(
      FailTaskCmd("task", "reason", "details", null, null)
    ).join()

    verify(externalTaskService).handleFailure("task", "worker", "reason", "details", 4, 7_000)
  }

  @Test
  fun `failTask with a retry count does not consume tracked retries`() {
    val retrySupplier = LinearMemoryFailureRetrySupplier(retry = 3, retryTimeout = 5)
    val api = completionApiWith(retrySupplier)

    api.failTask(FailTaskCmd("task", "reason", "details", 2, null)).join()

    verify(externalTaskService).handleFailure("task", "worker", "reason", "details", 2, 5_000)
    assertThat(retrySupplier.apply("task").retryCount).isEqualTo(2)
  }

  @Test
  fun `completing a task releases its tracked retries`() {
    val retrySupplier = LinearMemoryFailureRetrySupplier(retry = 3, retryTimeout = 5)
    val api = completionApiWith(retrySupplier)
    api.failTask(FailTaskCmd("task", "reason", "details", null, null)).join()

    api.completeTask(CompleteTaskCmd("task") { emptyMap() }).join()

    assertThat(retrySupplier.apply("task").retryCount).isEqualTo(2)
  }

  @Test
  fun `last failure releases the tracked retries`() {
    val retrySupplier = LinearMemoryFailureRetrySupplier(retry = 2, retryTimeout = 5)
    val api = completionApiWith(retrySupplier)
    api.failTask(FailTaskCmd("task", "reason", "details", null, null)).join()

    api.failTask(FailTaskCmd("task", "reason", "details", null, null)).join()

    verify(externalTaskService).handleFailure("task", "worker", "reason", "details", 0, 5_000)
    assertThat(retrySupplier.apply("task").retryCount).isEqualTo(1)
  }

  @Test
  fun `missing task releases its tracked retries`() {
    val retrySupplier = LinearMemoryFailureRetrySupplier(retry = 3, retryTimeout = 5)
    val api = completionApiWith(retrySupplier)
    api.failTask(FailTaskCmd("task", "reason", "details", null, null)).join()
    doThrow(NotFoundException("gone")).whenever(externalTaskService).complete(eq("task"), eq("worker"), any())

    val failure = assertThrows<ExecutionException> { api.completeTask(CompleteTaskCmd("task") { emptyMap() }).get() }

    assertThat(failure.cause).isInstanceOf(ExternalTaskNotFoundException::class.java)

    assertThat(retrySupplier.apply("task").retryCount).isEqualTo(2)
  }

  private fun completionApiWith(retrySupplier: FailureRetrySupplier) = CibSevenServiceTaskCompletionApiImpl(
    workerId = "worker",
    externalTaskService = externalTaskService,
    subscriptionRepository = mock<SubscriptionRepository>(),
    failureRetrySupplier = retrySupplier,
    commandExecutor = EngineCommandExecutor { it.run() }
  )

  private object FixedFailureRetrySupplier : FailureRetrySupplier {
    override fun apply(taskId: String) = FailureRetrySupplier.FailureRetry(
      retryCount = 4,
      retryTimeout = 7
    )
  }

  @Test
  fun `completeTask runs on the engine command executor`() {
    val scheduled = mutableListOf<Runnable>()
    val api = CibSevenServiceTaskCompletionApiImpl(
      "worker", externalTaskService, mock<SubscriptionRepository>(), FixedFailureRetrySupplier, EngineCommandExecutor { scheduled.add(it) }
    )

    val result = api.completeTask(CompleteTaskCmd("task") { emptyMap() })

    verifyNoInteractions(externalTaskService)
    scheduled.single().run()
    assertThat(result).isCompleted
    verify(externalTaskService).complete("task", "worker", emptyMap())
  }

}
