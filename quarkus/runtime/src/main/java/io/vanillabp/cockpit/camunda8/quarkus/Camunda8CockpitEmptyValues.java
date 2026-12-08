package io.vanillabp.cockpit.camunda8.quarkus;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

import org.eclipse.microprofile.config.Config;

import io.vanillabp.cockpit.camunda8.Camunda8CockpitKeys;

/**
 * Finds the suspension check intervals which an application wrote with an empty value.
 * <p>
 * MicroProfile Config treats an empty value as a value which is not there, so the mapping
 * {@link Camunda8CockpitOverlayProperties} cannot tell <code>suspension-check-interval=</code>
 * from a key nobody wrote. Spring Boot hands the empty text over, and the core refuses it. To
 * refuse it on Quarkus as well, this class asks the configuration which keys exist and reads the
 * value each of them has before any conversion. See decision 43 in the repository's DECISIONS.md.
 */
final class Camunda8CockpitEmptyValues {

  /**
   * <code>vanillabp.adapters.&lt;adapter-id&gt;.cockpit.suspension-check-interval</code>. An adapter
   * id with a dot in it stands in quotes.
   */
  private static final Pattern THE_KEY = Pattern
      .compile("vanillabp\\.adapters\\.(\"[^\"]+\"|[^.\"]+)\\.cockpit\\."
          + Pattern.quote(Camunda8CockpitKeys.SUSPENSION_CHECK_INTERVAL));

  private Camunda8CockpitEmptyValues() {
  }

  /**
   * The suspension check intervals which stand in the configuration with an empty or blank value.
   *
   * @param config The configuration of the application
   * @return The value as written by adapter id, for every adapter id whose key is there but empty
   */
  static Map<String, String> emptySuspensionCheckIntervalsIn(
      final Config config) {

    final var emptyValues = new LinkedHashMap<String, String>();
    for (final var name : config.getPropertyNames()) {
      final var key = THE_KEY.matcher(name);
      if (!key.matches()) {
        continue;
      }
      final var written = config.getConfigValue(name).getRawValue();
      if ((written != null) && written.isBlank()) {
        emptyValues.put(withoutQuotes(key.group(1)), written);
      }
    }
    return emptyValues;

  }

  private static String withoutQuotes(
      final String adapterId) {

    return adapterId.startsWith("\"")
        ? adapterId.substring(1, adapterId.length() - 1)
        : adapterId;

  }

}
