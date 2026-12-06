package io.vanillabp.cockpit.camunda8.springboot.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import io.vanillabp.camunda8.deployment.Camunda8DeploymentService;
import io.vanillabp.cockpit.camunda8.Camunda8CockpitSettings;
import io.vanillabp.cockpit.camunda8.springboot.Camunda8CockpitAutoConfiguration;
import io.vanillabp.cockpit.camunda8.springboot.Camunda8CockpitOverlayProperties;
import io.vanillabp.integration.extension.spi.settings.VanillaBpSettings;
import io.vanillabp.integration.test.utils.SuppressOutputExtension;

/**
 * The suspension check interval as Spring Boot binds it. Spring Boot would read a bare number as
 * milliseconds and a short form like <code>1h</code> by itself. The key is bound as text, so the
 * core sees what the application wrote and refuses every form but ISO-8601. The settings bean is
 * the one the auto-configuration registers, without a cluster around it.
 */
@ExtendWith(SuppressOutputExtension.class)
public class SuspensionCheckIntervalOnSpringBootTest {

  private static final String KEY = "vanillabp.adapters.c8.cockpit.suspension-check-interval";

  private final ApplicationContextRunner application = new ApplicationContextRunner()
      .withUserConfiguration(SettingsOfTheExtension.class);

  /** The settings bean of the auto-configuration, and the configured Camunda 8 adapter id c8. */
  @Configuration(proxyBeanMethods = false)
  @EnableConfigurationProperties(Camunda8CockpitOverlayProperties.class)
  static class SettingsOfTheExtension {

    @Bean
    VanillaBpSettings platform() {

      final var platform = mock(VanillaBpSettings.class);
      when(platform.adapterIdsOfType(Camunda8DeploymentService.ADAPTER_TYPE)).thenReturn(List.of("c8"));
      return platform;

    }

    @Bean
    Camunda8CockpitSettings settings(
        final Camunda8CockpitOverlayProperties overlay,
        final VanillaBpSettings platform) {

      return new Camunda8CockpitAutoConfiguration().businessCockpitCamunda8Settings(overlay, platform);

    }

  }

  @Test
  @DisplayName("An ISO-8601 duration is taken, and PT0S switches the check off")
  public void anIsoDurationIsTaken() {

    application
        .withPropertyValues(KEY
            + "=PT30M")
        .run(context -> assertThat(context.getBean(Camunda8CockpitSettings.class).suspensionCheckInterval("c8"))
            .isEqualTo(Duration.ofMinutes(30)));
    application
        .withPropertyValues(KEY
            + "=PT0S")
        .run(context -> assertThat(context.getBean(Camunda8CockpitSettings.class).suspensionCheckInterval("c8"))
            .isEqualTo(Duration.ZERO));

  }

  @Test
  @DisplayName("A bare number, a short form, a bare 0 and a negative value end the start with the ISO form")
  public void everyOtherFormEndsTheStart() {

    assertThat(whyTheStartEnded("3600000")).contains("'PT1H' if you meant 3600000 milliseconds");
    assertThat(whyTheStartEnded("1h")).contains("'"
        + KEY
        + "' is '1h'. Write it as an ISO-8601 duration: 'PT1H'.");
    assertThat(whyTheStartEnded("0")).contains("Write 'PT0S' to switch the check off");
    assertThat(whyTheStartEnded("-PT1H")).contains("'"
        + KEY
        + "' is '-PT1H', which is negative.");

  }

  private String whyTheStartEnded(
      final String value) {

    final var why = new StringBuilder();
    application
        .withPropertyValues(KEY
            + "="
            + value)
        .run(context -> {
          assertThat(context).hasFailed();
          Throwable cause = context.getStartupFailure();
          while (cause.getCause() != null) {
            cause = cause.getCause();
          }
          why.append(cause.getMessage());
        });
    return why.toString();

  }

}
