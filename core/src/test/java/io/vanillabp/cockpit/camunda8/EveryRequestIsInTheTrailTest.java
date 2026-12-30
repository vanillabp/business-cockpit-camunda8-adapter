package io.vanillabp.cockpit.camunda8;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import io.vanillabp.integration.test.utils.SuppressOutputExtension;

/**
 * The trail is only useful if it is complete. So every request to the cluster goes through
 * {@code Camunda8Trail.call} of the adapter, which writes the question and the answer. This test reads
 * the sources of every release line, because a build compiles only one of them.
 */
@ExtendWith(SuppressOutputExtension.class)
public class EveryRequestIsInTheTrailTest {

  @Test
  @DisplayName("No source sends a request by itself")
  public void noSourceSendsARequestByItself() throws IOException {

    try (var files = Files.walk(Path.of("src", "main"))) {
      final var sources = files.filter(file -> file.toString().endsWith(".java")).toList();
      assertTrue(sources.size() > 20, "the sources were not found: "
          + sources);
      final var sendingByThemselves = new java.util.ArrayList<Path>();
      for (final var source : sources) {
        if (Files.readString(source).contains(".send()")) {
          sendingByThemselves.add(source);
        }
      }
      assertEquals(List.of(), sendingByThemselves);
    }

  }

}
