package dev.bpmcrafters.processengineapi.adapter.cibseven.embedded.springboot

import dev.bpmcrafters.processengineapi.adapter.cibseven.embedded.springboot.CibSevenEmbeddedAdapterProperties.Companion.DEFAULT_PREFIX
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.boot.context.properties.source.ConfigurationPropertySources
import org.springframework.core.env.MapPropertySource
import org.springframework.core.env.StandardEnvironment

class CibSevenEmbeddedAdapterSettingsCheckTest {

  private val validSettings = mapOf(
    "$DEFAULT_PREFIX.enabled" to true,
    "$DEFAULT_PREFIX.service-tasks.worker-id" to "worker",
    "$DEFAULT_PREFIX.service-tasks.delivery-strategy" to "embedded_scheduled",
    "$DEFAULT_PREFIX.service-tasks.schedule-delivery-fixed-rate" to "10s",
    "$DEFAULT_PREFIX.user-tasks.delivery-strategy" to "embedded_scheduled",
    "$DEFAULT_PREFIX.deployment.deploy-only-on-change" to true,
  )

  @Test
  fun `reports nothing for known and current settings`() {
    assertThat(findProblems(validSettings)).isEmpty()
  }

  @Test
  fun `reports an unknown setting`() {
    val problems = findProblems(validSettings + ("$DEFAULT_PREFIX.user-tasks.not-a-setting" to true))

    assertThat(problems).containsExactly("$DEFAULT_PREFIX.user-tasks.not-a-setting is unknown and has no effect")
  }

  @Test
  fun `reports a deprecated setting with its replacement`() {
    val problems = findProblems(validSettings + ("$DEFAULT_PREFIX.user-tasks.schedule-delivery-fixed-rate-in-seconds" to 5))

    assertThat(problems).containsExactly(
      "$DEFAULT_PREFIX.user-tasks.schedule-delivery-fixed-rate-in-seconds is deprecated, " +
        "replacement: $DEFAULT_PREFIX.user-tasks.schedule-delivery-fixed-rate"
    )
  }

  @Test
  fun `leaves an invalid value to the regular binding`() {
    assertThat(findProblems(validSettings + ("$DEFAULT_PREFIX.enabled" to "maybe"))).isEmpty()
  }

  private fun findProblems(settings: Map<String, Any>): List<String> {
    val environment = StandardEnvironment()
    environment.propertySources.addFirst(MapPropertySource("application", settings))
    ConfigurationPropertySources.attach(environment)
    return CibSevenEmbeddedAdapterSettingsCheck(environment).findProblems()
  }
}
