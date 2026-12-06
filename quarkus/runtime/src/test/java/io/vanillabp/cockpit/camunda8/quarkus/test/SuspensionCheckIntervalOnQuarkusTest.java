package io.vanillabp.cockpit.camunda8.quarkus.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import io.smallrye.config.PropertiesConfigSource;
import io.smallrye.config.SmallRyeConfigBuilder;
import io.vanillabp.camunda8.deployment.Camunda8DeploymentService;
import io.vanillabp.cockpit.camunda8.Camunda8CockpitSettings;
import io.vanillabp.cockpit.camunda8.quarkus.Camunda8CockpitOverlayProperties;
import io.vanillabp.cockpit.camunda8.quarkus.Camunda8CockpitProducer;
import io.vanillabp.integration.extension.spi.settings.VanillaBpSettings;
import io.vanillabp.integration.test.utils.SuppressOutputExtension;

/**
 * The suspension check interval as Quarkus maps it. Quarkus would read a bare number as seconds
 * and a short form like <code>1h</code> by itself. The key is mapped as text, so the core sees
 * what the application wrote and refuses every form but ISO-8601. The settings are the ones the
 * producer makes, from the same mapping SmallRye Config builds at runtime, without a cluster.
 */
@ExtendWith(SuppressOutputExtension.class)
public class SuspensionCheckIntervalOnQuarkusTest {

  private static final String KEY = "vanillabp.adapters.c8.cockpit.suspension-check-interval";

  private static Camunda8CockpitSettings settingsOf(
      final String value) {

    final var overlay = new SmallRyeConfigBuilder()
        .withMapping(Camunda8CockpitOverlayProperties.class)
        .withSources(new PropertiesConfigSource(Map.of(KEY, value), "test"))
        .build()
        .getConfigMapping(Camunda8CockpitOverlayProperties.class);
    final var platform = mock(VanillaBpSettings.class);
    when(platform.adapterIdsOfType(Camunda8DeploymentService.ADAPTER_TYPE)).thenReturn(List.of("c8"));
    return new Camunda8CockpitProducer().businessCockpitCamunda8Settings(overlay, platform);

  }

  private static String whyTheStartEnds(
      final String value) {

    return assertThrows(IllegalStateException.class, () -> settingsOf(value)).getMessage();

  }

  @Test
  @DisplayName("An ISO-8601 duration is taken, and PT0S switches the check off")
  public void anIsoDurationIsTaken() {

    assertEquals(Duration.ofMinutes(30), settingsOf("PT30M").suspensionCheckInterval("c8"));
    assertEquals(Duration.ZERO, settingsOf("PT0S").suspensionCheckInterval("c8"));

  }

  @Test
  @DisplayName("A bare number, a short form, a bare 0 and a negative value end the start with the ISO form")
  public void everyOtherFormEndsTheStart() {

    final var bareNumber = whyTheStartEnds("3600000");
    assertTrue(bareNumber.contains("'PT1H' if you meant 3600000 milliseconds"), bareNumber);
    final var shortForm = whyTheStartEnds("1h");
    assertTrue(shortForm.contains("'"
        + KEY
        + "' is '1h'. Write it as an ISO-8601 duration: 'PT1H'."), shortForm);
    final var bareZero = whyTheStartEnds("0");
    assertTrue(bareZero.contains("Write 'PT0S' to switch the check off"), bareZero);
    final var negative = whyTheStartEnds("-PT1H");
    assertTrue(negative.contains("'"
        + KEY
        + "' is '-PT1H', which is negative."), negative);

  }

}
