package dev.bpmcrafters.processengineapi.adapter.cibseven.embedded.deploy

import dev.bpmcrafters.processengineapi.adapter.cibseven.embedded.shared.EngineCommandExecutor
import dev.bpmcrafters.processengineapi.deploy.DeployBundleCommand
import dev.bpmcrafters.processengineapi.deploy.NamedResource
import org.assertj.core.api.Assertions.assertThat
import org.cibseven.bpm.engine.RepositoryService
import org.cibseven.bpm.engine.repository.Deployment
import org.cibseven.bpm.engine.repository.DeploymentBuilder
import org.junit.jupiter.api.Test
import org.mockito.BDDMockito.given
import org.mockito.Mockito.mock
import org.mockito.kotlin.any
import org.mockito.kotlin.eq
import org.mockito.kotlin.never
import org.mockito.kotlin.verify
import java.util.*
import java.util.concurrent.Executor

class DeploymentApiImplTest {

  private val repositoryService: RepositoryService = mock()
  private val deploymentApiImpl = DeploymentApiImpl(repositoryService, EngineCommandExecutor(Executor { it.run() }))

  @Test
  fun `empty tenant id was not set`() {
    val deploymentBuilder: DeploymentBuilder = mock()
    given(repositoryService.createDeployment()).willReturn(deploymentBuilder)
    val deployment: Deployment = mock()
    given(deploymentBuilder.deploy()).willReturn(deployment)
    given(deployment.tenantId).willReturn(null)
    given(deployment.deploymentTime).willReturn(Date())
    given(deployment.id).willReturn("myDeploymentId")
    val resource = NamedResource.fromClasspath("bpmn/simple-process.bpmn")

    val deploymentInformation = deploymentApiImpl.deploy(
      DeployBundleCommand(listOf(resource), "")
    ).get()

    verify(deploymentBuilder, never()).tenantId(any())
    assertThat(deploymentInformation.tenantId).isNull()
  }

  @Test
  fun `duplicate filtering is not enabled by default`() {
    val deploymentBuilder = givenDeploymentBuilder()

    deploymentApiImpl.deploy(
      DeployBundleCommand(listOf(NamedResource.fromClasspath("bpmn/simple-process.bpmn")), "")
    ).get()

    verify(deploymentBuilder, never()).enableDuplicateFiltering(any())
    verify(deploymentBuilder, never()).name(any())
    verify(deploymentBuilder, never()).source(any())
  }

  @Test
  fun `deploy only on change filters duplicates under a fallback name, because the engine cannot filter unnamed deployments`() {
    val deploymentBuilder = givenDeploymentBuilder()
    val deployOnlyOnChangeApi = DeploymentApiImpl(
      repositoryService,
      EngineCommandExecutor(Executor { it.run() }),
      deployOnlyOnChange = true
    )

    deployOnlyOnChangeApi.deploy(
      DeployBundleCommand(listOf(NamedResource.fromClasspath("bpmn/simple-process.bpmn")), "")
    ).get()

    verify(deploymentBuilder).enableDuplicateFiltering(eq(true))
    verify(deploymentBuilder).name("ProcessEngineApiEmbedded")
  }

  @Test
  fun `configured deployment name and source scope the deployment`() {
    val deploymentBuilder = givenDeploymentBuilder()
    val scopedDeploymentApi = DeploymentApiImpl(
      repositoryService,
      EngineCommandExecutor(Executor { it.run() }),
      deploymentName = "order-service",
      deploymentSource = "order-service-source",
    )

    scopedDeploymentApi.deploy(
      DeployBundleCommand(listOf(NamedResource.fromClasspath("bpmn/simple-process.bpmn")), "")
    ).get()

    verify(deploymentBuilder).name("order-service")
    verify(deploymentBuilder).source("order-service-source")
  }

  @Test
  fun `blank deployment source is not set, because the engine would not filter duplicates of it`() {
    val deploymentBuilder = givenDeploymentBuilder()
    val blankSourceDeploymentApi = DeploymentApiImpl(
      repositoryService,
      EngineCommandExecutor(Executor { it.run() }),
      deploymentSource = "",
    )

    blankSourceDeploymentApi.deploy(
      DeployBundleCommand(listOf(NamedResource.fromClasspath("bpmn/simple-process.bpmn")), "")
    ).get()

    verify(deploymentBuilder, never()).source(any())
  }

  private fun givenDeploymentBuilder(): DeploymentBuilder {
    val deploymentBuilder: DeploymentBuilder = mock()
    given(repositoryService.createDeployment()).willReturn(deploymentBuilder)
    val deployment: Deployment = mock()
    given(deploymentBuilder.deploy()).willReturn(deployment)
    given(deployment.tenantId).willReturn(null)
    given(deployment.deploymentTime).willReturn(Date())
    given(deployment.id).willReturn("myDeploymentId")
    return deploymentBuilder
  }

}
