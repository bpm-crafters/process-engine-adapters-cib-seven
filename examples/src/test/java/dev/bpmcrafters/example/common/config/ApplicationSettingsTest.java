package dev.bpmcrafters.example.common.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

class ApplicationSettingsTest {

  private static final ApplicationSettingsCheck SETTINGS_CHECK = ApplicationSettingsCheck.forPrefixes(
    "camunda",
    "cibseven",
    "management.health.camunda",
    "dev.bpm-crafters"
  );

  @ParameterizedTest
  @MethodSource("applicationFiles")
  void usesOnlyKnownAndCurrentSettings(Path applicationFile) {
    assertThat(SETTINGS_CHECK.findProblems(applicationFile)).isEmpty();
  }

  static List<Path> applicationFiles() throws IOException {
    try (Stream<Path> files = Files.list(Path.of("src/main/resources"))) {
      return files.filter(file -> file.getFileName().toString().matches("application.*\\.ya?ml")).sorted().toList();
    }
  }
}
