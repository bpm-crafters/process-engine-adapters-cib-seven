package dev.bpmcrafters.processengineapi.adapter.cibseven.remote.springboot

import dev.bpmcrafters.processengineapi.adapter.cibseven.common.threading.ThreadContextClassLoaderThreadFactory
import dev.bpmcrafters.processengineapi.adapter.cibseven.remote.serialization.AdapterDataConverter
import dev.bpmcrafters.processengineapi.adapter.cibseven.remote.correlation.CorrelationApiImpl
import dev.bpmcrafters.processengineapi.adapter.cibseven.remote.correlation.SignalApiImpl
import dev.bpmcrafters.processengineapi.adapter.cibseven.remote.decision.EvaluateDecisionApiImpl
import dev.bpmcrafters.processengineapi.adapter.cibseven.remote.deploy.DeploymentApiImpl
import dev.bpmcrafters.processengineapi.adapter.cibseven.remote.process.ProcessDefinitionMetaDataResolver
import dev.bpmcrafters.processengineapi.adapter.cibseven.remote.process.StartProcessApiImpl
import dev.bpmcrafters.processengineapi.adapter.cibseven.remote.springboot.schedule.DefaultPullServiceTaskDeliveryMetrics
import dev.bpmcrafters.processengineapi.adapter.cibseven.remote.springboot.schedule.NoOpPullServiceTaskDeliveryMetrics
import dev.bpmcrafters.processengineapi.adapter.cibseven.remote.task.TaskSubscriptionApiImpl
import dev.bpmcrafters.processengineapi.adapter.cibseven.remote.task.completion.FailureRetrySupplier
import dev.bpmcrafters.processengineapi.adapter.cibseven.remote.task.completion.LinearMemoryFailureRetrySupplier
import dev.bpmcrafters.processengineapi.adapter.cibseven.remote.task.delivery.pull.PullServiceTaskDeliveryMetrics
import dev.bpmcrafters.processengineapi.correlation.CorrelationApi
import dev.bpmcrafters.processengineapi.correlation.SignalApi
import dev.bpmcrafters.processengineapi.decision.EvaluateDecisionApi
import dev.bpmcrafters.processengineapi.deploy.DeploymentApi
import dev.bpmcrafters.processengineapi.impl.task.InMemSubscriptionRepository
import dev.bpmcrafters.processengineapi.impl.task.SubscriptionRepository
import dev.bpmcrafters.processengineapi.process.StartProcessApi
import dev.bpmcrafters.processengineapi.task.TaskExecutionObserver
import dev.bpmcrafters.processengineapi.task.TaskSubscriptionApi
import io.github.oshai.kotlinlogging.KotlinLogging
import io.micrometer.core.instrument.MeterRegistry
import io.toolisticon.spring.condition.ConditionalOnMissingQualifiedBean
import jakarta.annotation.PostConstruct
import org.cibseven.community.rest.client.api.*
import org.cibseven.community.rest.client.api.SignalApi as SignalRestApi
import org.cibseven.community.rest.client.invoker.ApiClient
import dev.bpmcrafters.processengineapi.adapter.cibseven.remote.variables.ValueMapper
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.boot.autoconfigure.AutoConfiguration
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Conditional
import org.springframework.core.env.Environment
import org.springframework.stereotype.Component
import java.util.concurrent.*

private val logger = KotlinLogging.logger {}

@AutoConfiguration(
  afterName = [
    "org.springframework.boot.actuate.autoconfigure.metrics.CompositeMeterRegistryAutoConfiguration",
    "org.springframework.boot.micrometer.metrics.autoconfigure.CompositeMeterRegistryAutoConfiguration"
  ]
)
@EnableConfigurationProperties(value = [CibSevenRemoteAdapterProperties::class])
@Conditional(CibSevenRemoteAdapterEnabledCondition::class)
class CibSevenRemoteAdapterAutoConfiguration(private val environment: Environment) {

  @PostConstruct
  fun report() {
    logger.debug { "PROCESS-ENGINE-C7-REMOTE-200: Configuration applied." }
  }

  @PostConstruct
  fun warnAboutSettings() {
    CibSevenRemoteAdapterSettingsCheck(environment).findProblems().forEach { problem ->
      logger.warn { "PROCESS-ENGINE-C7-REMOTE-204: $problem" }
    }
  }

  @Bean("cib-seven-remote-task-subscription-api")
  @Qualifier("cib-seven-remote-task-subscription-api")
  fun taskSubscriptionApi(
    subscriptionRepository: SubscriptionRepository,
    observers: ObjectProvider<TaskExecutionObserver>
  ): TaskSubscriptionApi = TaskSubscriptionApiImpl(
    subscriptionRepository = subscriptionRepository,
    observers = observers.orderedStream().toList()
  )

  @Bean("cib-seven-remote-start-process-api")
  @Qualifier("cib-seven-remote-start-process-api")
  fun startProcessApi(
    processDefinitionApi: ProcessDefinitionApi,
    messageApi: MessageApi,
    processInstanceApi: ProcessInstanceApi,
    valueMapper: ValueMapper,
    processDefinitionMetaDataResolver: ProcessDefinitionMetaDataResolver,
  ): StartProcessApi = StartProcessApiImpl(
    processDefinitionApi = processDefinitionApi,
    messageApi = messageApi,
    processInstanceApi = processInstanceApi,
    processDefinitionMetaDataResolver = processDefinitionMetaDataResolver,
    valueMapper = valueMapper
  )

  @Bean("cib-seven-remote-correlation-api")
  @Qualifier("cib-seven-remote-correlation-api")
  fun correlationApi(messageApi: MessageApi, valueMapper: ValueMapper): CorrelationApi = CorrelationApiImpl(
    messageApi = messageApi,
    valueMapper = valueMapper
  )

  @Bean("cib-seven-remote-signal-api")
  @Qualifier("cib-seven-remote-signal-api")
  fun signalApi(signalApi: SignalRestApi, valueMapper: ValueMapper): SignalApi = SignalApiImpl(
    signalApi = signalApi,
    valueMapper = valueMapper
  )

  @Bean("cib-seven-remote-deploy-api")
  @Qualifier("cib-seven-remote-deploy-api")
  fun deployApi(apiClient: ApiClient, properties: CibSevenRemoteAdapterProperties): DeploymentApi = DeploymentApiImpl(
    apiClient = apiClient,
    deployOnlyOnChange = properties.deployment.deployOnlyOnChange,
    deploymentName = properties.deployment.name,
    deploymentSource = properties.deployment.source,
  )

  @Bean("cib-seven-remote-evaluate-decision-api")
  @Qualifier("cib-seven-remote-evaluate-decision-api")
  fun evaluateDecisionApi(decisionDefinitionApi: DecisionDefinitionApi, valueMapper: ValueMapper,
                          dataConverter: AdapterDataConverter): EvaluateDecisionApi = EvaluateDecisionApiImpl(
    decisionDefinitionApi = decisionDefinitionApi,
    valueMapper = valueMapper,
    dataConverter = dataConverter
  )

  /**
   * Subscription Repository.
   */
  @Bean
  @ConditionalOnMissingBean
  fun subscriptionRepository(): SubscriptionRepository = InMemSubscriptionRepository()

  /**
   * Creates a default fixed thread pool used for external task worker executions.
   * This one is used for pull-strategies only.
   */
  @Bean("cib-seven-remote-service-task-worker-executor")
  @Qualifier("cib-seven-remote-service-task-worker-executor")
  @ConditionalOnMissingQualifiedBean(beanClass = ThreadPoolExecutor::class, qualifier = "cib-seven-remote-service-task-worker-executor")
  fun serviceTaskWorkerExecutor(c7AdapterProperties: CibSevenRemoteAdapterProperties): ThreadPoolExecutor =
    ThreadPoolExecutor(
      c7AdapterProperties.serviceTasks.workerThreadPoolSize,
      c7AdapterProperties.serviceTasks.workerThreadPoolSize,
      0L, TimeUnit.MILLISECONDS,
      LinkedBlockingQueue(c7AdapterProperties.serviceTasks.workerThreadPoolQueueCapacity),
      ThreadContextClassLoaderThreadFactory(CibSevenRemoteAdapterAutoConfiguration::class.java.classLoader),
    )

  @Bean
  @ConditionalOnMissingBean
  @ConditionalOnBean(MeterRegistry::class)
  fun defaultPullServiceTaskDeliveryMetrics(registry: MeterRegistry): PullServiceTaskDeliveryMetrics =
    DefaultPullServiceTaskDeliveryMetrics(registry)

  @Bean
  @ConditionalOnMissingBean(PullServiceTaskDeliveryMetrics::class, MeterRegistry::class)
  fun noOpPullServiceTaskDeliveryMetrics(): PullServiceTaskDeliveryMetrics =
    NoOpPullServiceTaskDeliveryMetrics()

  /**
   * Creates a default fixed thread pool for 10 threads used for process engine worker executions.
   * This one is used for pull-strategies only.
   */
  @Bean("cib-seven-remote-user-task-worker-executor")
  @Qualifier("cib-seven-remote-user-task-worker-executor")
  @ConditionalOnMissingQualifiedBean(beanClass = ExecutorService::class, qualifier = "cib-seven-remote-user-task-worker-executor")
  fun userTaskWorkerExecutor(): ExecutorService = Executors.newFixedThreadPool(
    10,
    ThreadContextClassLoaderThreadFactory(CibSevenRemoteAdapterAutoConfiguration::class.java.classLoader),
  )

  /**
   * Failure retry supplier.
   */
  @Bean("cib-seven-remote-failure-retry-supplier")
  @Qualifier("cib-seven-remote-failure-retry-supplier")
  @ConditionalOnMissingBean
  fun defaultFailureRetrySupplier(c7AdapterProperties: CibSevenRemoteAdapterProperties): FailureRetrySupplier {
    return LinearMemoryFailureRetrySupplier(
      retry = c7AdapterProperties.serviceTasks.retries,
      retryTimeout = c7AdapterProperties.serviceTasks.retryTimeoutInSeconds
    )
  }

}
