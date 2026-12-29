package dev.bpmcrafters.processengineapi.adapter.cibseven.embedded.springboot

import dev.bpmcrafters.processengineapi.adapter.cibseven.embedded.springboot.CibSevenEmbeddedAdapterProperties.Companion.DEFAULT_PREFIX
import org.springframework.boot.context.properties.bind.BindException
import org.springframework.boot.context.properties.bind.BindHandler
import org.springframework.boot.context.properties.bind.Bindable
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.boot.context.properties.bind.UnboundConfigurationPropertiesException
import org.springframework.boot.context.properties.bind.handler.NoUnboundElementsBindHandler
import org.springframework.boot.context.properties.source.UnboundElementsSourceFilter
import org.springframework.core.env.Environment

/**
 * Finds adapter settings that have no effect or are deprecated.
 * Unknown keys from environment variables and system properties are not reported.
 */
internal class CibSevenEmbeddedAdapterSettingsCheck(private val environment: Environment) {

  fun findProblems(): List<String> = findUnknownSettings() + findDeprecatedSettings()

  private fun findUnknownSettings(): List<String> = try {
    Binder.get(environment).bind(
      DEFAULT_PREFIX,
      Bindable.of(CibSevenEmbeddedAdapterProperties::class.java),
      NoUnboundElementsBindHandler(BindHandler.DEFAULT, UnboundElementsSourceFilter())
    )
    emptyList()
  } catch (e: BindException) {
    // Any other cause is an invalid value, which the regular binding of the properties reports.
    (e.cause as? UnboundConfigurationPropertiesException)?.unboundProperties.orEmpty()
      .map { "${it.name} is unknown and has no effect" }
  }

  private fun findDeprecatedSettings(): List<String> = REPLACEMENTS_BY_DEPRECATED_SETTING
    .filterKeys { environment.containsProperty(it) }
    .map { (setting, replacement) -> "$setting is deprecated, replacement: $replacement" }

  private companion object {
    val REPLACEMENTS_BY_DEPRECATED_SETTING = listOf("service-tasks", "user-tasks").associate { tasks ->
      "$DEFAULT_PREFIX.$tasks.schedule-delivery-fixed-rate-in-seconds" to "$DEFAULT_PREFIX.$tasks.schedule-delivery-fixed-rate"
    }
  }
}
