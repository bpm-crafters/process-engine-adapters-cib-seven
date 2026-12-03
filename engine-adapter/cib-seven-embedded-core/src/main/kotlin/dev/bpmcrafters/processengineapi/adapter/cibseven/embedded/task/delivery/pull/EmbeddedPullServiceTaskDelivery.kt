package dev.bpmcrafters.processengineapi.adapter.cibseven.embedded.task.delivery.pull

import dev.bpmcrafters.processengineapi.CommonRestrictions
import dev.bpmcrafters.processengineapi.adapter.cibseven.common.task.ExternalTaskNotFoundException
import dev.bpmcrafters.processengineapi.adapter.cibseven.common.threading.withThreadContextClassLoader
import dev.bpmcrafters.processengineapi.adapter.cibseven.embedded.task.delivery.ExternalServiceTaskDelivery
import dev.bpmcrafters.processengineapi.adapter.cibseven.embedded.task.delivery.pull.EmbeddedPullServiceTaskDeliveryMetrics.DropReason.EXPIRED_WHILE_IN_QUEUE
import dev.bpmcrafters.processengineapi.adapter.cibseven.embedded.task.delivery.pull.EmbeddedPullServiceTaskDeliveryMetrics.DropReason.NO_MATCHING_SUBSCRIPTIONS
import dev.bpmcrafters.processengineapi.adapter.cibseven.embedded.task.delivery.pull.EmbeddedPullServiceTaskDeliveryMetrics.FetchAndLockSkipReason.NO_SUBSCRIPTIONS
import dev.bpmcrafters.processengineapi.adapter.cibseven.embedded.task.delivery.pull.EmbeddedPullServiceTaskDeliveryMetrics.FetchAndLockSkipReason.QUEUE_FULL
import dev.bpmcrafters.processengineapi.adapter.cibseven.embedded.task.delivery.toTaskInformation
import dev.bpmcrafters.processengineapi.impl.task.SubscriptionRepository
import dev.bpmcrafters.processengineapi.impl.task.TaskSubscriptionHandle
import dev.bpmcrafters.processengineapi.impl.task.filterBySubscription
import dev.bpmcrafters.processengineapi.task.TaskInformation
import dev.bpmcrafters.processengineapi.task.TaskType
import io.github.oshai.kotlinlogging.KotlinLogging
import org.cibseven.bpm.engine.ExternalTaskService
import org.cibseven.bpm.engine.externaltask.ExternalTaskQueryBuilder
import org.cibseven.bpm.engine.externaltask.LockedExternalTask
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.atomic.AtomicInteger

private val logger = KotlinLogging.logger {}

/**
 * Delivers external tasks to subscriptions.
 * This implementation uses internal Java API and pulls tasks for delivery.
 */
class EmbeddedPullServiceTaskDelivery(
  private val externalTaskService: ExternalTaskService,
  private val workerId: String,
  private val subscriptionRepository: SubscriptionRepository,
  private val maxTasks: Int,
  private val lockDurationInSeconds: Long,
  private val retryTimeoutInSeconds: Long,
  private val retries: Int,
  private val executorService: ThreadPoolExecutor,
  private val metrics: EmbeddedPullServiceTaskDeliveryMetrics,
) : ExternalServiceTaskDelivery, RefreshableDelivery {

  private val runningTaskIds = ConcurrentHashMap.newKeySet<String>()

  internal val stillLockedTasksGauge = AtomicInteger()

  init {
    metrics.registerExecutorThreadsUsedGauge(executorService::getActiveCount)
    metrics.registerExecutorQueueCapacityGauge(executorService.queue::remainingCapacity)
    metrics.registerStillLockedTasksGauge(stillLockedTasksGauge)
  }

  /**
   * Delivers all tasks found in the external service to corresponding subscriptions.
   * Fetches only as many tasks as worker threads are free and never waits for a delivered task to finish.
   */
  override fun refresh() {
    stillLockedTasksGauge.set(countTasksLockedByThisWorker())

    val subscriptions = subscriptionRepository.getTaskSubscriptions().filter { s -> s.taskType == TaskType.EXTERNAL }
    if (subscriptions.isEmpty()) {
      logger.trace { "PROCESS-ENGINE-CIB7-EMBEDDED-035: Pull external tasks disabled because of no active subscriptions" }
      metrics.incrementFetchAndLockTasksSkippedCounter(NO_SUBSCRIPTIONS)
      return
    }

    terminateTasksGoneFromEngine()

    val freeWorkerThreads = executorService.maximumPoolSize - runningTaskIds.size
    val tasksToFetch = maxTasks.coerceAtMost(freeWorkerThreads)
    if (tasksToFetch <= 0) {
      logger.trace { "PROCESS-ENGINE-CIB7-EMBEDDED-045: No free worker thread, skipping task fetch" }
      metrics.incrementFetchAndLockTasksSkippedCounter(QUEUE_FULL)
      return
    }

    logger.trace { "PROCESS-ENGINE-CIB7-EMBEDDED-030: pulling service tasks for subscriptions: $subscriptions" }
    val lockedTasks = externalTaskService
      .fetchAndLock(tasksToFetch, workerId)
      .forSubscriptions(subscriptions)
      .execute()
    lockedTasks
      .groupBy { it.topicName }
      .forEach { (topic, tasks) -> metrics.incrementFetchedAndLockedTasksCounter(topic, tasks.size) }
    lockedTasks
      .forEach { lockedTask ->
        val activeSubscription = subscriptions.firstOrNull { subscription -> subscription.matches(lockedTask) }
        if (activeSubscription == null) {
          logger.warn { "PROCESS-ENGINE-CIB7-EMBEDDED-044: no subscription found for fetched task ${lockedTask.id} with topic '${lockedTask.topicName}'." }
          metrics.incrementDroppedTasksCounter(lockedTask.topicName, NO_MATCHING_SUBSCRIPTIONS)
        } else {
          submitUnlessRunning(lockedTask, activeSubscription)
        }
      }
  }

  private fun submitUnlessRunning(lockedTask: LockedExternalTask, activeSubscription: TaskSubscriptionHandle) {
    val taskId = lockedTask.id
    if (!runningTaskIds.add(taskId)) {
      logger.trace { "PROCESS-ENGINE-CIB7-EMBEDDED-046: skipping task $taskId since it is still running." }
      return
    }
    try {
      executorService.submit {
        try {
          deliver(lockedTask, activeSubscription)
        } finally {
          runningTaskIds.remove(taskId)
        }
      }
    } catch (e: RejectedExecutionException) {
      runningTaskIds.remove(taskId)
      throw e
    }
  }

  private fun deliver(lockedTask: LockedExternalTask, activeSubscription: TaskSubscriptionHandle) {
    val start = Instant.now()
    val lockExpiration = lockedTask.lockExpirationTime.toInstant()
    val lockAcquisition = lockExpiration.minusMillis(getLockDurationForSubscription(activeSubscription))
    metrics.recordTaskQueueTime(lockedTask.topicName, Duration.between(lockAcquisition, start))
    if (!start.isBefore(lockExpiration)) {
      logger.debug { "PROCESS-ENGINE-CIB7-EMBEDDED-049: dropping task ${lockedTask.id} since its lock expired while it waited in the queue." }
      metrics.incrementDroppedTasksCounter(lockedTask.topicName, EXPIRED_WHILE_IN_QUEUE)
      return
    }
    try {
      val isAlreadyDeliveredToSubscription = subscriptionRepository.getActiveSubscriptionForTask(lockedTask.id) == activeSubscription
      if (isAlreadyDeliveredToSubscription) {
        logger.trace { "PROCESS-ENGINE-CIB7-EMBEDDED-041: skipping task ${lockedTask.id} since it is unchanged." }
      } else {
        val taskInformation = lockedTask.toTaskInformation().withReason(TaskInformation.CREATE)
        subscriptionRepository.activateSubscriptionForTask(lockedTask.id, activeSubscription)
        val variables = lockedTask.variables.filterBySubscription(activeSubscription)
        logger.debug { "PROCESS-ENGINE-CIB7-EMBEDDED-031: delivering service task ${lockedTask.id}." }
        withThreadContextClassLoader(activeSubscription.action) {
          activeSubscription.action.accept(taskInformation, variables)
        }
        logger.debug { "PROCESS-ENGINE-CIB7-EMBEDDED-032: successfully delivered service task ${lockedTask.id}." }
      }
      metrics.incrementCompletedTasksCounter(lockedTask.topicName)
    } catch (e: Throwable) {
      if (ExternalTaskNotFoundException.matches(e, lockedTask.id)) {
        return
      }
      val jobRetries: Int = lockedTask.retries?.minus(1) ?: retries
      val failureMessage = "PROCESS-ENGINE-CIB7-EMBEDDED-033: failing delivering task ${lockedTask.id}: ${e.message}"
      if (jobRetries > 0) logger.warn(e) { failureMessage } else logger.error(e) { failureMessage }
      metrics.incrementFailedTasksCounter(lockedTask.topicName)
      try {
        externalTaskService.handleFailure(lockedTask.id, workerId, e.message, jobRetries, retryTimeoutInSeconds * 1000)
        logger.debug { "PROCESS-ENGINE-CIB7-EMBEDDED-034: successfully failed delivering task ${lockedTask.id}: ${e.message}" }
      } catch (reportError: Exception) {
        logger.error(reportError) { "PROCESS-ENGINE-CIB7-EMBEDDED-048: failed reporting the failure of task ${lockedTask.id}, it is delivered again once its lock expires." }
      } finally {
        cleanupFailedDelivery(lockedTask.id)
      }
    } finally {
      metrics.recordTaskExecutionTime(lockedTask.topicName, Duration.between(start, Instant.now()))
    }
  }

  private fun cleanupFailedDelivery(taskId: String) {
    val subscription = subscriptionRepository.deactivateSubscriptionForTask(taskId) ?: return
    try {
      withThreadContextClassLoader(subscription.termination) {
        subscription.termination.accept(TaskInformation(taskId, emptyMap()).withReason(TaskInformation.DELETE))
      }
    } catch (terminationError: Exception) {
      logger.error { "PROCESS-ENGINE-CIB7-EMBEDDED-047: failed cleaning up delivery state for task $taskId: ${terminationError.message}" }
    }
  }

  private fun terminateTasksGoneFromEngine() {
    val idleDeliveredTaskIds = subscriptionRepository.getDeliveredTaskIds(TaskType.EXTERNAL).toSet() - runningTaskIds
    if (idleDeliveredTaskIds.isEmpty()) {
      return
    }
    val taskIdsInEngine = externalTaskService
      .createExternalTaskQuery()
      .externalTaskIdIn(idleDeliveredTaskIds)
      .list()
      .map { it.id }
      .toSet()
    (idleDeliveredTaskIds - taskIdsInEngine).forEach { taskId ->
      executorService.submit { terminate(taskId) }
    }
  }

  private fun terminate(taskId: String) {
    subscriptionRepository.deactivateSubscriptionForTask(taskId)?.let { subscription ->
      withThreadContextClassLoader(subscription.termination) {
        subscription.termination.accept(
          TaskInformation(
            taskId,
            emptyMap()
          ).withReason(TaskInformation.DELETE)
        )
      }
      metrics.incrementTerminatedTasksCounter(subscription.taskDescriptionKey ?: "?")
    }
    logger.trace { "PROCESS-ENGINE-CIB7-EMBEDDED-043: deactivating $taskId, task is gone." }
  }

  private fun countTasksLockedByThisWorker(): Int =
    externalTaskService
      .createExternalTaskQuery()
      .workerId(workerId)
      .locked()
      .count()
      .toInt()

  private fun ExternalTaskQueryBuilder.forSubscriptions(subscriptions: List<TaskSubscriptionHandle>): ExternalTaskQueryBuilder {
    subscriptions
      .filter { it.taskDescriptionKey != null }
      .distinctBy { it.taskDescriptionKey }
      .forEach { subscription ->
        val lockDurationInMilliseconds = getLockDurationForSubscription(subscription)
        this
          .topic(subscription.taskDescriptionKey, lockDurationInMilliseconds)
          .enableCustomObjectDeserialization()
        // FIXME -> consider complex tenant filtering
      }
    return this
  }

  internal fun getLockDurationForSubscription(subscription: TaskSubscriptionHandle): Long {
    val customLockDuration = subscription.restrictions[CommonRestrictions.WORKER_LOCK_DURATION_IN_MILLISECONDS]
    return customLockDuration?.toLong() ?: (lockDurationInSeconds * 1000)
  }
}

internal fun TaskSubscriptionHandle.matches(task: LockedExternalTask): Boolean =
  this.taskType == TaskType.EXTERNAL
    && (this.taskDescriptionKey == null || this.taskDescriptionKey == task.topicName)
    && this.restrictions
      .minus(CommonRestrictions.WORKER_LOCK_DURATION_IN_MILLISECONDS)
      .all { (key, value) ->
        when (key) {
          CommonRestrictions.EXECUTION_ID -> value == task.executionId
          CommonRestrictions.ACTIVITY_ID -> value == task.activityId
          CommonRestrictions.BUSINESS_KEY -> value == task.businessKey
          CommonRestrictions.TENANT_ID -> value == task.tenantId
          CommonRestrictions.WITHOUT_TENANT_ID -> task.tenantId.isNullOrBlank()
          CommonRestrictions.PROCESS_INSTANCE_ID -> value == task.processInstanceId
          CommonRestrictions.PROCESS_DEFINITION_KEY -> value == task.processDefinitionKey
          CommonRestrictions.PROCESS_DEFINITION_ID -> value == task.processDefinitionId
          CommonRestrictions.PROCESS_DEFINITION_VERSION_TAG -> value == task.processDefinitionVersionTag
          else -> {
            logger.debug { "PROCESS-ENGINE-CIB7-EMBEDDED-041: Unknown restriction key: $key" }
            false
          }
        }
      }
