package dev.bpmcrafters.processengineapi.adapter.cibseven.embedded.task.completion

import org.assertj.core.api.Assertions.assertThat
import org.mockito.kotlin.verifyNoInteractions
import dev.bpmcrafters.processengineapi.task.CompleteTaskCmd
import dev.bpmcrafters.processengineapi.adapter.cibseven.embedded.shared.EngineCommandExecutor
import dev.bpmcrafters.processengineapi.impl.task.SubscriptionRepository
import dev.bpmcrafters.processengineapi.task.CompleteTaskByErrorCmd
import org.cibseven.bpm.engine.TaskService
import org.junit.jupiter.api.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify

internal class CibSevenUserTaskCompletionApiImplTest {

  private val taskService = mock<TaskService>()
  private val completionApi = CibSevenUserTaskCompletionApiImpl(
    taskService = taskService,
    subscriptionRepository = mock<SubscriptionRepository>(),
    commandExecutor = EngineCommandExecutor { it.run() }
  )

  @Test
  fun `completeTaskByError passes error code, message and payload to the engine`() {
    completionApi.completeTaskByError(
      CompleteTaskByErrorCmd(
        taskId = "task",
        errorCode = "REJECTED",
        errorMessage = "Document incomplete",
        payloadSupplier = { mapOf("rejectionReason" to "missing signature") }
      )
    ).join()

    verify(taskService).handleBpmnError(
      "task",
      "REJECTED",
      "Document incomplete",
      mapOf("rejectionReason" to "missing signature")
    )
  }

  @Test
  fun `completeTask runs on the engine command executor`() {
    val scheduled = mutableListOf<Runnable>()
    val api = CibSevenUserTaskCompletionApiImpl(taskService, mock(), EngineCommandExecutor { scheduled.add(it) })

    val result = api.completeTask(CompleteTaskCmd("task") { mapOf("approved" to true) })

    verifyNoInteractions(taskService)
    scheduled.single().run()
    assertThat(result).isCompleted
    verify(taskService).complete("task", mapOf("approved" to true))
  }

}
