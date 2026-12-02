package dev.bpmcrafters.processengineapi.adapter.cibseven.embedded.task.completion

import dev.bpmcrafters.processengineapi.Empty
import dev.bpmcrafters.processengineapi.adapter.cibseven.common.task.ExternalTaskCommandExecutor
import dev.bpmcrafters.processengineapi.adapter.cibseven.common.threading.withThreadContextClassLoader
import dev.bpmcrafters.processengineapi.impl.task.SubscriptionRepository
import dev.bpmcrafters.processengineapi.task.*
import io.github.oshai.kotlinlogging.KotlinLogging
import org.cibseven.bpm.engine.ExternalTaskService
import org.cibseven.bpm.engine.exception.NotFoundException
import java.util.concurrent.CompletableFuture

private val logger = KotlinLogging.logger {}

/**
 * Strategy for completing external tasks using Camunda externalTaskService Java API.
 */
class CibSevenServiceTaskCompletionApiImpl(
  private val workerId: String,
  private val externalTaskService: ExternalTaskService,
  private val subscriptionRepository: SubscriptionRepository,
  private val failureRetrySupplier: FailureRetrySupplier
) : ServiceTaskCompletionApi {

  private val externalTaskCommandExecutor = ExternalTaskCommandExecutor(subscriptionRepository) { failure, _ ->
    failure is NotFoundException
  }

  override fun completeTask(cmd: CompleteTaskCmd): CompletableFuture<Empty> {

    logger.debug { "PROCESS-ENGINE-CIB7-EMBEDDED-006: completing service task ${cmd.taskId}." }
    val variables = cmd.get()
    externalTaskCommandExecutor.execute(cmd.taskId) {
      externalTaskService.complete(
        cmd.taskId,
        workerId,
        variables
      )
    }
    subscriptionRepository.deactivateSubscriptionForTask(cmd.taskId)?.apply {
      withThreadContextClassLoader(termination) {
        termination.accept(TaskInformation(cmd.taskId, emptyMap()).withReason(TaskInformation.COMPLETE))
      }
      logger.debug { "PROCESS-ENGINE-CIB7-EMBEDDED-007: successfully completed service task ${cmd.taskId}." }
    }
    return CompletableFuture.completedFuture(Empty)
  }

  override fun completeTaskByError(cmd: CompleteTaskByErrorCmd): CompletableFuture<Empty> {
    logger.debug { "PROCESS-ENGINE-CIB7-EMBEDDED-008: throwing error ${cmd.errorCode} in service task ${cmd.taskId}." }
    val variables = cmd.get()
    externalTaskCommandExecutor.execute(cmd.taskId) {
      externalTaskService.handleBpmnError(
        cmd.taskId,
        workerId,
        cmd.errorCode,
        cmd.errorMessage,
        variables
      )
    }
    subscriptionRepository.deactivateSubscriptionForTask(cmd.taskId)?.apply {
      withThreadContextClassLoader(termination) {
        termination.accept(TaskInformation(cmd.taskId, emptyMap()).withReason(TaskInformation.COMPLETE))
      }
      logger.debug { "PROCESS-ENGINE-CIB7-EMBEDDED-009: successfully thrown error in service task ${cmd.taskId}." }
    }
    return CompletableFuture.completedFuture(Empty)
  }

  override fun failTask(cmd: FailTaskCmd): CompletableFuture<Empty> {
    logger.debug { "PROCESS-ENGINE-CIB7-EMBEDDED-010: failing service task ${cmd.taskId}." }
    val (retries, retryTimeoutInSeconds) = failureRetrySupplier.apply(cmd.taskId)
    externalTaskCommandExecutor.execute(cmd.taskId) {
      externalTaskService.handleFailure(
        cmd.taskId,
        workerId,
        cmd.reason,
        cmd.errorDetails,
        cmd.retryCount ?: retries,
        cmd.retryBackoff?.toMillis() ?: (retryTimeoutInSeconds * 1000)
      )
    }
    subscriptionRepository.deactivateSubscriptionForTask(cmd.taskId)?.apply {
      withThreadContextClassLoader(termination) {
        termination.accept(TaskInformation(cmd.taskId, emptyMap()).withReason(TaskInformation.COMPLETE))
      }
      logger.debug { "PROCESS-ENGINE-CIB7-EMBEDDED-011: successfully failed service task ${cmd.taskId} handling." }
    }
    return CompletableFuture.completedFuture(Empty)
  }
}
