package dev.bpmcrafters.example.common.config;

import static java.util.stream.Collectors.toMap;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.boot.configurationmetadata.ConfigurationMetadataProperty;
import org.springframework.boot.configurationmetadata.ConfigurationMetadataRepositoryJsonBuilder;
import org.springframework.boot.configurationmetadata.Deprecation;
import org.springframework.boot.context.properties.source.ConfigurationPropertyName;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * Compares the settings of an application file with the Spring Boot configuration metadata on the classpath.
 */
public final class ApplicationSettingsCheck {

  private static final String METADATA_LOCATION = "classpath*:META-INF/spring-configuration-metadata.json";

  private final List<ConfigurationPropertyName> checkedPrefixes;
  private final Map<ConfigurationPropertyName, ConfigurationMetadataProperty> documentedSettings;

  private ApplicationSettingsCheck(List<ConfigurationPropertyName> checkedPrefixes) {
    this.checkedPrefixes = checkedPrefixes;
    this.documentedSettings = readDocumentedSettings();
  }

  public static ApplicationSettingsCheck forPrefixes(String... prefixes) {
    return new ApplicationSettingsCheck(Stream.of(prefixes).map(ConfigurationPropertyName::of).toList());
  }

  public List<String> findProblems(Path applicationFile) {
    var yaml = new YamlPropertiesFactoryBean();
    yaml.setResources(new FileSystemResource(applicationFile));

    return Objects.requireNonNull(yaml.getObject()).keySet().stream()
      .map(String.class::cast)
      .filter(key -> isChecked(relaxedName(key)))
      .sorted()
      .flatMap(key -> findProblem(key).stream())
      .toList();
  }

  private Optional<String> findProblem(String key) {
    var setting = findSetting(relaxedName(key));
    if (setting.isEmpty()) {
      return Optional.of("%s is unknown".formatted(key));
    }
    return setting
      .filter(ConfigurationMetadataProperty::isDeprecated)
      .map(deprecated -> "%s is deprecated, %s".formatted(key, describe(deprecated.getDeprecation())));
  }

  private Optional<ConfigurationMetadataProperty> findSetting(ConfigurationPropertyName name) {
    var setting = documentedSettings.get(name);
    return setting != null ? Optional.of(setting) : findSurroundingMap(name);
  }

  private Optional<ConfigurationMetadataProperty> findSurroundingMap(ConfigurationPropertyName name) {
    return Stream.iterate(name.getParent(), parent -> !parent.isEmpty(), ConfigurationPropertyName::getParent)
      .map(documentedSettings::get)
      .filter(Objects::nonNull)
      .filter(ApplicationSettingsCheck::isMap)
      .findFirst();
  }

  private boolean isChecked(ConfigurationPropertyName name) {
    return checkedPrefixes.stream().anyMatch(prefix -> prefix.isAncestorOf(name));
  }

  private Map<ConfigurationPropertyName, ConfigurationMetadataProperty> readDocumentedSettings() {
    var metadata = ConfigurationMetadataRepositoryJsonBuilder.create();
    try {
      for (var resource : new PathMatchingResourcePatternResolver().getResources(METADATA_LOCATION)) {
        try (var json = resource.getInputStream()) {
          metadata.withJsonResource(json);
        }
      }
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return metadata.build().getAllProperties().values().stream()
      .filter(property -> isChecked(relaxedName(property.getId())))
      .collect(toMap(property -> relaxedName(property.getId()), property -> property));
  }

  private static boolean isMap(ConfigurationMetadataProperty property) {
    return property.getType() != null && property.getType().startsWith("java.util.Map");
  }

  private static String describe(Deprecation deprecation) {
    return deprecation.getReplacement() != null
      ? "replacement: " + deprecation.getReplacement()
      : "reason: " + deprecation.getReason();
  }

  private static ConfigurationPropertyName relaxedName(String key) {
    return ConfigurationPropertyName.adapt(key, '.');
  }
}
