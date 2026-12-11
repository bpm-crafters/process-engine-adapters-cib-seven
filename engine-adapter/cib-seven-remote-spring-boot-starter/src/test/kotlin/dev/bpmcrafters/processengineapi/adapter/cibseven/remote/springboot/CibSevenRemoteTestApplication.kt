package dev.bpmcrafters.processengineapi.adapter.cibseven.remote.springboot

import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.datatype.jdk8.Jdk8Module
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule
import com.fasterxml.jackson.module.kotlin.KotlinModule
import com.tngtech.jgiven.integration.spring.EnableJGiven
import dev.bpmcrafters.processengineapi.adapter.cibseven.remote.springboot.CibSevenRemoteAdapterProperties.ExternalServiceTaskDeliveryStrategy.REMOTE_SCHEDULED
import dev.bpmcrafters.processengineapi.adapter.cibseven.remote.springboot.CibSevenRemoteAdapterProperties.ExternalServiceTaskDeliveryStrategy.REMOTE_SUBSCRIBED
import dev.bpmcrafters.processengineapi.adapter.cibseven.remote.task.delivery.UserTaskDelivery
import dev.bpmcrafters.processengineapi.adapter.cibseven.remote.task.delivery.pull.PullServiceTaskDelivery
import dev.bpmcrafters.processengineapi.adapter.cibseven.remote.task.delivery.subscribe.SubscribingServiceTaskDelivery
import dev.bpmcrafters.processengineapi.decision.EvaluateDecisionApi
import dev.bpmcrafters.processengineapi.impl.task.SubscriptionRepository
import dev.bpmcrafters.processengineapi.process.StartProcessApi
import dev.bpmcrafters.processengineapi.task.ServiceTaskCompletionApi
import dev.bpmcrafters.processengineapi.task.TaskSubscriptionApi
import dev.bpmcrafters.processengineapi.task.UserTaskCompletionApi
import dev.bpmcrafters.processengineapi.test.ProcessTestHelper
import io.github.oshai.kotlinlogging.KotlinLogging
import org.cibseven.bpm.client.spi.DataFormatConfigurator
import org.cibseven.bpm.client.variable.impl.format.json.JacksonJsonDataFormat
import org.cibseven.community.rest.client.api.ProcessInstanceApi
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.context.annotation.Bean
import java.text.SimpleDateFormat
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule as Jackson3KotlinModule

private val logger = KotlinLogging.logger {}

@EnableJGiven
@SpringBootApplication
class CibSevenRemoteTestApplication {


  @Bean
  fun objectMapper(): ObjectMapper = ObjectMapper().apply {
    registerModule(KotlinModule.Builder().build())
    registerModule(Jdk8Module())
    registerModule(JavaTimeModule())
    dateFormat = SimpleDateFormat(ENGINE_DATE_FORMAT)
  }

  @ConditionalOnServiceTaskDeliveryStrategy(
    strategy = REMOTE_SCHEDULED
  )
  @Bean
  fun remoteScheduledProcessTestHelper(
    processInstanceApi: ProcessInstanceApi,
    startProcessApi: StartProcessApi,
    taskSubscriptionApi: TaskSubscriptionApi,
    userTaskDelivery: UserTaskDelivery,
    serviceTaskDelivery: PullServiceTaskDelivery,
    userTaskCompletionApi: UserTaskCompletionApi,
    serviceTaskCompletionApi: ServiceTaskCompletionApi,
    subscriptionRepository: SubscriptionRepository,
    evaluateDecisionApi: EvaluateDecisionApi,
  ): ProcessTestHelper = CibSevenRemoteProcessTestHelper(
    processInstanceApi = processInstanceApi,
    startProcessApi = startProcessApi,
    taskSubscriptionApi = taskSubscriptionApi,
    userTaskDelivery = userTaskDelivery,
    serviceTaskDelivery = serviceTaskDelivery,
    userTaskCompletionApi = userTaskCompletionApi,
    serviceTaskCompletionApi = serviceTaskCompletionApi,
    subscriptionRepository = subscriptionRepository,
    evaluateDecisionApi = evaluateDecisionApi,
  )

  @ConditionalOnServiceTaskDeliveryStrategy(
    strategy = REMOTE_SUBSCRIBED
  )
  @Bean
  fun remoteSubscribedProcessTestHelper(
    processInstanceApi: ProcessInstanceApi,
    startProcessApi: StartProcessApi,
    taskSubscriptionApi: TaskSubscriptionApi,
    userTaskDelivery: UserTaskDelivery,
    serviceTaskDelivery: SubscribingServiceTaskDelivery,
    userTaskCompletionApi: UserTaskCompletionApi,
    serviceTaskCompletionApi: ServiceTaskCompletionApi,
    subscriptionRepository: SubscriptionRepository,
    evaluateDecisionApi: EvaluateDecisionApi,
  ): ProcessTestHelper = CibSevenRemoteProcessTestHelper(
    processInstanceApi = processInstanceApi,
    startProcessApi = startProcessApi,
    taskSubscriptionApi = taskSubscriptionApi,
    userTaskDelivery = userTaskDelivery,
    serviceTaskDelivery = serviceTaskDelivery,
    userTaskCompletionApi = userTaskCompletionApi,
    serviceTaskCompletionApi = serviceTaskCompletionApi,
    subscriptionRepository = subscriptionRepository,
    evaluateDecisionApi = evaluateDecisionApi,
  )

}

private const val ENGINE_DATE_FORMAT = "yyyy-MM-dd'T'HH:mm:ss.SSSz"

/**
 * Configured SPIN Jackson 3 Mapper of the external task client.
 * Java time and `Optional` support are built into Jackson 3, so only the Kotlin module is added.
 * Don't forget to look into **META-INF/services**
 */
class JacksonDataFormatConfigurator : DataFormatConfigurator<JacksonJsonDataFormat> {

  override fun configure(dataFormat: JacksonJsonDataFormat) {
    dataFormat.objectMapper = (dataFormat.objectMapper as JsonMapper).rebuild()
      .addModule(Jackson3KotlinModule.Builder().build())
      .defaultDateFormat(SimpleDateFormat(ENGINE_DATE_FORMAT))
      .build()
  }

  override fun getDataFormatClass(): Class<JacksonJsonDataFormat> {
    return JacksonJsonDataFormat::class.java
  }
}
