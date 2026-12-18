package dev.bpmcrafters.processengineapi.adapter.cibseven.remote.deploy

import dev.bpmcrafters.processengineapi.deploy.DeployBundleCommand
import dev.bpmcrafters.processengineapi.deploy.NamedResource
import org.apache.hc.client5.http.classic.methods.HttpPost
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient
import org.apache.hc.core5.http.ClassicHttpRequest
import org.apache.hc.core5.http.io.HttpClientResponseHandler
import org.apache.hc.core5.http.io.entity.EntityUtils
import org.assertj.core.api.Assertions.assertThat
import org.cibseven.community.rest.client.dto.DeploymentWithDefinitionsDto
import org.cibseven.community.rest.client.invoker.ApiClient
import org.junit.jupiter.api.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.argumentCaptor
import org.mockito.kotlin.doReturn
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.time.OffsetDateTime

internal class DeploymentApiImplTest {

  private val httpClient: CloseableHttpClient = mock()
  private val apiClient: ApiClient = mock {
    on { basePath } doReturn "http://localhost:8080/engine-rest"
    on { httpClient } doReturn httpClient
  }

  @Test
  fun `deploys whole bundle with duplicate filtering under the default name by default`() {
    val formFields = deployAndCaptureFormFields(DeploymentApiImpl(apiClient))

    assertThat(formFields).containsExactlyInAnyOrderEntriesOf(
      mapOf(
        "deployment-name" to "ProcessEngineApiRemote",
        "enable-duplicate-filtering" to "true",
        "deploy-changed-only" to "false",
      )
    )
  }

  @Test
  fun `deploy only on change deploys changed resources only`() {
    val formFields = deployAndCaptureFormFields(DeploymentApiImpl(apiClient, deployOnlyOnChange = true))

    assertThat(formFields).containsEntry("enable-duplicate-filtering", "true")
    assertThat(formFields).containsEntry("deploy-changed-only", "true")
  }

  @Test
  fun `configured deployment name and source scope the deployment`() {
    val formFields = deployAndCaptureFormFields(
      DeploymentApiImpl(apiClient, deploymentName = "order-service", deploymentSource = "order-service-source")
    )

    assertThat(formFields).containsEntry("deployment-name", "order-service")
    assertThat(formFields).containsEntry("deployment-source", "order-service-source")
  }

  @Test
  fun `blank deployment source is not sent, because the engine would not filter duplicates of it`() {
    val formFields = deployAndCaptureFormFields(DeploymentApiImpl(apiClient, deploymentSource = ""))

    assertThat(formFields).doesNotContainKey("deployment-source")
  }

  private fun deployAndCaptureFormFields(deploymentApi: DeploymentApiImpl): Map<String, String> {
    doReturn(DeploymentWithDefinitionsDto().apply {
      id = "myDeploymentId"
      deploymentTime = OffsetDateTime.now()
    }).whenever(httpClient).execute(any<ClassicHttpRequest>(), any<HttpClientResponseHandler<*>>())

    deploymentApi.deploy(DeployBundleCommand(listOf(NamedResource("simple-process.bpmn", "<definitions/>".byteInputStream())), "")).get()

    val request = argumentCaptor<ClassicHttpRequest>().apply {
      verify(httpClient).execute(capture(), any<HttpClientResponseHandler<*>>())
    }.firstValue as HttpPost
    val multipartBody = EntityUtils.toString(request.entity)
    return Regex("""name="([^"]+)"\r\nContent-Type: text/plain[^\r]*\r\n(?:[^\r]+\r\n)*\r\n([^\r]*)\r\n""")
      .findAll(multipartBody)
      .associate { it.groupValues[1] to it.groupValues[2] }
  }
}
