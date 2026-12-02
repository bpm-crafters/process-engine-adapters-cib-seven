package dev.bpmcrafters.processengineapi.adapter.cibseven.remote.springboot

import dev.bpmcrafters.processengineapi.CommonRestrictions.BUSINESS_KEY
import dev.bpmcrafters.processengineapi.adapter.cibseven.common.task.ExternalTaskNotFoundException
import dev.bpmcrafters.processengineapi.deploy.DeployBundleCommand
import dev.bpmcrafters.processengineapi.deploy.DeploymentApi
import dev.bpmcrafters.processengineapi.deploy.NamedResource
import dev.bpmcrafters.processengineapi.process.StartProcessByDefinitionCmd
import dev.bpmcrafters.processengineapi.task.CompleteTaskCmd
import dev.bpmcrafters.processengineapi.task.SubscribeForTaskCmd
import dev.bpmcrafters.processengineapi.task.TaskInformation
import dev.bpmcrafters.processengineapi.task.TaskType
import dev.bpmcrafters.processengineapi.test.JGivenBaseIntegrationTest
import dev.bpmcrafters.processengineapi.test.ProcessTestHelper
import org.assertj.core.api.Assertions.assertThat
import org.cibseven.community.rest.client.api.ProcessInstanceApi
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.assertThrows
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.test.annotation.DirtiesContext
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit.SECONDS

@SpringBootTest(
  classes = [CibSevenRemoteTestApplication::class],
  webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT
)
@DirtiesContext
@Testcontainers
abstract class AbstractCibSevenRemoteApiITestBase(
  override val processTestHelper: ProcessTestHelper
) : JGivenBaseIntegrationTest(processTestHelper) {

  companion object {
    const val KEY = "simple-process"
    const val START_MESSAGE = "startMessage"
    const val BPMN = "bpmn/$KEY.bpmn"
    const val DMN = "decision/main_decision.dmn"
    const val USER_TASK = "user-perform-task"
    const val EXTERNAL_TASK = "execute-action-external"

    @JvmStatic
    @Container
    val cibSevenContainer = CibSevenRunTestContainer("run-latest")

    @JvmStatic
    @DynamicPropertySource
    fun configure(registry: DynamicPropertyRegistry) {
      val engineRest = "http://localhost:${cibSevenContainer.firstMappedPort}/engine-rest"
      // REST client used by the adapter (pull delivery, completion, correlation, deployment, DMN)
      registry.add("dev.bpm-crafters.process-api.adapter.cib-seven-remote.client.base-url") { engineRest }
      // Official external task client (subscribe delivery)
      registry.add("cibseven.bpm.client.base-url") { "$engineRest/" }
      registry.add("camunda.bpm.client.base-url") { "$engineRest/" }
    }
  }

  @Autowired
  lateinit var deploymentApi: DeploymentApi

  @Autowired
  lateinit var processInstanceApi: ProcessInstanceApi

  @BeforeEach
  fun setUp() {
    deploymentApi
      .deploy(
        DeployBundleCommand(
          listOf(
            NamedResource.fromClasspath(BPMN),
            NamedResource.fromClasspath(DMN),
          )
        )
      ).get()
  }

  @AfterEach
  fun tearDown() {
    processTestHelper.clearAllSubscriptions()
  }

  protected fun completeDeletedExternalTask(): ExternalTaskNotFoundException {
    val restrictions = mapOf(BUSINESS_KEY to UUID.randomUUID().toString())
    val delivered = CompletableFuture<TaskInformation>()
    val terminated = CompletableFuture<TaskInformation>()
    processTestHelper.getTaskSubscriptionApi().subscribeForTask(
      SubscribeForTaskCmd(
        restrictions = restrictions,
        taskType = TaskType.EXTERNAL,
        taskDescriptionKey = EXTERNAL_TASK,
        action = { task, _ -> delivered.complete(task) },
        termination = { task -> terminated.complete(task) }
      )
    ).get(10, SECONDS)
    val process = processTestHelper.getStartProcessApi()
      .startProcess(StartProcessByDefinitionCmd(KEY, restrictions))
      .get(10, SECONDS)
    processTestHelper.triggerExternalTaskDeliveryManually()
    val taskId = delivered.get(10, SECONDS).taskId

    processInstanceApi.deleteProcessInstance(process.instanceId, false, false, false, true)

    val failure = assertThrows<ExecutionException> {
      processTestHelper.getServiceTaskCompletionApi()
        .completeTask(CompleteTaskCmd(taskId) { emptyMap() })
        .get(10, SECONDS)
    }
    val missing = assertInstanceOf(ExternalTaskNotFoundException::class.java, failure.cause)
    assertThat(missing.taskId).isEqualTo(taskId)
    val termination = terminated.get(10, SECONDS)
    assertThat(termination.taskId).isEqualTo(taskId)
    assertThat(termination.meta[TaskInformation.REASON]).isEqualTo(TaskInformation.DELETE)
    return missing
  }
}
