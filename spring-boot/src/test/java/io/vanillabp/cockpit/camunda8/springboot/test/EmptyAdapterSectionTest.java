package io.vanillabp.cockpit.camunda8.springboot.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.context.properties.ConfigurationPropertiesBindHandlerAdvisor;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.SimpleCommandLinePropertySource;
import org.springframework.core.io.ClassPathResource;

import io.vanillabp.camunda8.deployment.Camunda8DeploymentService;
import io.vanillabp.cockpit.camunda8.Camunda8CockpitSettings;
import io.vanillabp.cockpit.camunda8.springboot.Camunda8CockpitAutoConfiguration;
import io.vanillabp.cockpit.camunda8.springboot.Camunda8CockpitOverlayProperties;
import io.vanillabp.integration.extension.spi.settings.VanillaBpSettings;
import io.vanillabp.integration.processservice.SpringBootMigrationAdapterAutoConfiguration;
import io.vanillabp.integration.test.utils.SuppressOutputExtension;

/**
 * An adapter section written as <code>{}</code> in a YAML file keeps the cockpit keys which another
 * property source sets for the same adapter id. Spring Boot reads the empty map as an empty value at
 * the section's own name, and without help that value hides every key of the id when the overlay
 * {@link Camunda8CockpitOverlayProperties} is bound. The platform's advisor prevents this for every
 * class of VanillaBP bound below <code>vanillabp</code>, so this extension brings no advisor of its
 * own. These tests check that the overlay is one of the classes the advisor covers. None of them
 * needs a cluster.
 */
@ExtendWith(SuppressOutputExtension.class)
public class EmptyAdapterSectionTest {

  private static final String SECTIONS = "empty-adapter-section/sections.yaml";

  private static final String FROM_THE_COMMAND_LINE = "--vanillabp.adapters.c8.cockpit.suspension-check-interval=PT30M";

  /** The overlay, the settings bean of the auto-configuration, and the configured Camunda 8 adapter id c8. */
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

  /**
   * A context with the empty section from the YAML file and the cockpit key from the command line.
   * The whole auto-configuration of the platform would need an adapter bean to start.
   */
  private static ApplicationContextRunner contextWithoutTheAdvisor() {

    return new ApplicationContextRunner()
        .withInitializer(context -> {
          final var sources = context
              .getEnvironment()
              .getPropertySources();
          sources.addFirst(yamlDocument());
          sources.addFirst(new SimpleCommandLinePropertySource(FROM_THE_COMMAND_LINE));
        })
        .withUserConfiguration(SettingsOfTheExtension.class);

  }

  /**
   * The same context with the advisor bean of the platform's auto-configuration, which every booted
   * application has.
   */
  private static ApplicationContextRunner context() {

    return contextWithoutTheAdvisor().withBean(
        "vanillaBpEmptySectionsKeepTheirKeys",
        ConfigurationPropertiesBindHandlerAdvisor.class,
        SpringBootMigrationAdapterAutoConfiguration::vanillaBpEmptySectionsKeepTheirKeys);

  }

  private static EnumerablePropertySource<?> yamlDocument() {

    try {
      return (EnumerablePropertySource<?>) new YamlPropertySourceLoader()
          .load(SECTIONS, new ClassPathResource(SECTIONS))
          .getFirst();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }

  }

  @Test
  @DisplayName("Without the platform's advisor, the overlay loses the cockpit key of an empty section")
  public void withoutTheAdvisorTheKeyIsLost() {

    // the cause. If Spring Boot stops doing this, the platform's advisor is not needed any more
    assertThat(String.valueOf(yamlDocument().getProperty("vanillabp.adapters.c8"))).isEmpty();

    contextWithoutTheAdvisor().run(context -> {

      assertThat(context).hasNotFailed();
      assertThat(context
          .getBean(Camunda8CockpitOverlayProperties.class)
          .suspensionCheckIntervals()).isEmpty();

    });

  }

  @Test
  @DisplayName("The overlay keeps the cockpit key of an empty adapter section set in another source")
  public void theOverlayKeepsTheKey() {

    context().run(context -> {

      assertThat(context).hasNotFailed();
      assertThat(context
          .getBean(Camunda8CockpitOverlayProperties.class)
          .suspensionCheckIntervals()).containsEntry("c8", "PT30M");
      assertThat(context
          .getBean(Camunda8CockpitSettings.class)
          .suspensionCheckInterval("c8")).isEqualTo(Duration.ofMinutes(30));

    });

  }

}
