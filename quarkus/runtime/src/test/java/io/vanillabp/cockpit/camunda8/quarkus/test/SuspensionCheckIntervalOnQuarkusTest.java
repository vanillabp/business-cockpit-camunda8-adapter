package io.vanillabp.cockpit.camunda8.quarkus.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.eclipse.microprofile.config.spi.ConfigSource;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import io.smallrye.config.EnvConfigSource;
import io.smallrye.config.PropertiesConfigSource;
import io.smallrye.config.SmallRyeConfigBuilder;
import io.vanillabp.camunda8.deployment.Camunda8DeploymentService;
import io.vanillabp.cockpit.camunda8.Camunda8CockpitSettings;
import io.vanillabp.cockpit.camunda8.Camunda8SuspensionCheckInterval;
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

    return settingsOf(new PropertiesConfigSource(Map.of(KEY, value), "test"));

  }

  private static Camunda8CockpitSettings settingsOf(
      final ConfigSource... sources) {

    final var config = new SmallRyeConfigBuilder()
        .withMapping(Camunda8CockpitOverlayProperties.class)
        .withSources(sources)
        .build();
    final var overlay = config.getConfigMapping(Camunda8CockpitOverlayProperties.class);
    final var platform = mock(VanillaBpSettings.class);
    when(platform.adapterIdsOfType(Camunda8DeploymentService.ADAPTER_TYPE)).thenReturn(List.of("c8"));
    return new Camunda8CockpitProducer().businessCockpitCamunda8Settings(overlay, config, platform);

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
    assertTrue(bareZero.contains("Write it as an ISO-8601 duration: 'PT0S', which switches the check off."), bareZero);
    final var negative = whyTheStartEnds("-PT1H");
    assertTrue(negative.contains("'"
        + KEY
        + "' is '-PT1H', which is negative."), negative);

  }

  @Test
  @DisplayName("An empty value and a value of blanks only end the start, though MicroProfile Config sees no value")
  public void anEmptyValueEndsTheStart() {

    final var expected = "'"
        + KEY
        + "' is empty. Write an ISO-8601 duration such as 'PT5S', or remove the key to keep the default 'PT1H'.";
    final var emptyValue = whyTheStartEnds("");
    assertTrue(emptyValue.contains(expected), emptyValue);
    final var blanksOnly = whyTheStartEnds("   ");
    assertTrue(blanksOnly.contains(expected), blanksOnly);

  }

  @Test
  @DisplayName("An empty environment variable ends the start as well")
  public void anEmptyEnvironmentVariableEndsTheStart() {

    final var emptyVariable = assertThrows(
        IllegalStateException.class,
        () -> settingsOf(
            new EnvConfigSource(Map.of("VANILLABP_ADAPTERS_C8_COCKPIT_SUSPENSION_CHECK_INTERVAL", ""), 300)))
        .getMessage();

    assertTrue(emptyVariable.contains("'"
        + KEY
        + "' is empty."), emptyVariable);

  }

  @Test
  @DisplayName("An empty value at an adapter id in quotes names that adapter id")
  public void anEmptyValueAtAnAdapterIdInQuotesNamesIt() {

    final var platform = mock(VanillaBpSettings.class);
    when(platform.adapterIdsOfType(Camunda8DeploymentService.ADAPTER_TYPE)).thenReturn(List.of("c8.eu"));
    final var config = new SmallRyeConfigBuilder()
        .withMapping(Camunda8CockpitOverlayProperties.class)
        .withSources(new PropertiesConfigSource(
            Map.of("vanillabp.adapters.\"c8.eu\".cockpit.suspension-check-interval", ""), "test"))
        .build();
    final var overlay = config.getConfigMapping(Camunda8CockpitOverlayProperties.class);

    final var emptyValue = assertThrows(
        IllegalStateException.class,
        () -> new Camunda8CockpitProducer().businessCockpitCamunda8Settings(overlay, config, platform))
        .getMessage();

    assertTrue(emptyValue.contains("'vanillabp.adapters.c8.eu.cockpit.suspension-check-interval' is empty."),
        emptyValue);

  }

  @Test
  @DisplayName("A key which is not set keeps the default of one hour")
  public void aKeyWhichIsNotSetKeepsTheDefault() {

    assertEquals(
        Camunda8SuspensionCheckInterval.DEFAULT,
        settingsOf(new PropertiesConfigSource(Map.of("quarkus.application.name", "suspension"), "test"))
            .suspensionCheckInterval("c8"));
    assertEquals(Camunda8SuspensionCheckInterval.DEFAULT, settingsOf().suspensionCheckInterval("c8"));

  }

}
