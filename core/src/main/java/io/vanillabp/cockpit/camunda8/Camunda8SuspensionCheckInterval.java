package io.vanillabp.cockpit.camunda8;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Pattern;

import io.vanillabp.cockpit.extension.config.IsoDuration;

/**
 * Reads <code>vanillabp.adapters.&lt;id&gt;.cockpit.suspension-check-interval</code>, the one
 * configuration key of this extension. Both platform modules hand the raw text here, so a value
 * which is no ISO-8601 duration gets the same message on Spring Boot and on Quarkus.
 * <p>
 * The key takes an ISO-8601 duration only, such as <code>PT30M</code>, like every key of the
 * Business Cockpit which holds a time. Spring Boot reads a bare number as milliseconds and Quarkus
 * as seconds, so a bare number or a short form ends the start, and the message shows the ISO form
 * of what was probably meant. <code>PT0S</code> switches the check off. See decision 41 in the
 * repository's DECISIONS.md.
 * <p>
 * An empty or blank value ends the start as well. It does not mean "take the default": a key which
 * is not there at all keeps the default. See decision 43 in the repository's DECISIONS.md.
 * <p>
 * The key belongs to the section of a Camunda 8 adapter id, because the check runs once per
 * cluster. A <code>cockpit</code> section under an adapter id of another type is read by
 * nobody, and the start ends with a message which says so.
 */
public final class Camunda8SuspensionCheckInterval {

  /** How often a cluster is asked when the application says nothing. */
  public static final Duration DEFAULT = Duration.ofHours(1);

  /** <code>0</code>, the value which switched the check off before the key took ISO-8601 only. */
  private static final Pattern A_BARE_ZERO = Pattern.compile("[+-]?0+");

  private Camunda8SuspensionCheckInterval() {
  }

  /**
   * The key of one adapter id.
   *
   * @param adapterId The configured adapter id
   * @return The full key, for messages
   */
  public static String keyOf(
      final String adapterId) {

    return "vanillabp.adapters.%s.cockpit.%s".formatted(adapterId, Camunda8CockpitKeys.SUSPENSION_CHECK_INTERVAL);

  }

  /**
   * The settings of this extension, read from what the application configured. Both platform
   * modules bind the key and hand the raw text here.
   *
   * @param configured The raw value by adapter id, for every adapter id which carries the key. An
   *          empty or blank value ends the start, so a platform module hands it over as written
   * @param camunda8AdapterIds The configured adapter ids of type <code>camunda8</code>
   * @return How often each cluster is asked, {@link #DEFAULT} where nothing is configured
   * @throws IllegalStateException Where a value is empty, is no ISO-8601 duration, is negative or
   *           shorter than one millisecond, or stands at an adapter id which is no Camunda 8
   *           adapter
   */
  public static Camunda8CockpitSettings settingsOf(
      final Map<String, String> configured,
      final Collection<String> camunda8AdapterIds) {

    final var intervals = intervalsOf(configured, camunda8AdapterIds);
    return adapterId -> intervals.getOrDefault(adapterId, DEFAULT);

  }

  /**
   * Reads the intervals an application configured.
   *
   * @param configured The raw value by adapter id, for every adapter id which carries the key
   * @param camunda8AdapterIds The configured adapter ids of type <code>camunda8</code>
   * @return The interval by adapter id, for those which carry the key.
   *         {@link Duration#ZERO} means switched off
   * @throws IllegalStateException Where a value is empty, is no ISO-8601 duration, is negative or
   *           shorter than one millisecond, or stands at an adapter id which is no Camunda 8
   *           adapter. The message names every such key
   */
  public static Map<String, Duration> intervalsOf(
      final Map<String, String> configured,
      final Collection<String> camunda8AdapterIds) {

    final var intervals = new LinkedHashMap<String, Duration>();
    final var defects = new ArrayList<String>();
    new TreeMap<>(configured)
        .forEach((
            adapterId,
            value) -> {
          if (value == null) {
            return;
          }
          if (!camunda8AdapterIds.contains(adapterId)) {
            defects
                .add(
                    """
                          - '%s' stands at an adapter id which is no Camunda 8 adapter, and nobody reads it \
                        there. The Business Cockpit asks only a Camunda 8 cluster about suspended workflows. \
                        Move it to one of: %s."""
                        .formatted(keyOf(adapterId), String.join(", ", camunda8AdapterIds.stream().sorted().toList())));
            return;
          }
          final var defect = whatIsWrongWith(keyOf(adapterId), value.trim());
          if (defect.isPresent()) {
            defects.add("  - "
                + defect.get());
            return;
          }
          intervals.put(adapterId, IsoDuration.parse(value));
        });
    if (!defects.isEmpty()) {
      throw new IllegalStateException(
          """
              The Business Cockpit adapter for Camunda 8 cannot read how often it checks for suspended workflows:
              %s"""
              .formatted(String.join("\n", defects)));
    }
    return intervals;

  }

  /**
   * Says what is wrong with an interval. It takes the rule of every key of the Business Cockpit
   * which holds a time ({@link IsoDuration}): an ISO-8601 duration only, so a bare number or a
   * short form like <code>1h</code> gets a message with the ISO form. This key adds two things.
   * <code>PT0S</code> switches the check off, so a bare <code>0</code> gets a message which names
   * <code>PT0S</code>. And the check runs on a schedule which counts milliseconds, so a duration
   * above zero but below one millisecond would never run. The message about an empty value names
   * the {@link #DEFAULT}, which the key keeps when it is left out.
   */
  private static Optional<String> whatIsWrongWith(
      final String key,
      final String value) {

    if (A_BARE_ZERO.matcher(value).matches()) {
      return Optional
          .of("'%s' is %s, a number without a unit. Write it as an ISO-8601 duration: 'PT0S', which switches the check off."
              .formatted(key, value));
    }
    final var defect = IsoDuration.whatIsWrongWith(key, value, IsoDuration.Lowest.ZERO, DEFAULT);
    if (defect.isPresent()) {
      return defect;
    }
    final var interval = IsoDuration.parse(value);
    if (!interval.isZero() && (interval.toMillis() < 1)) {
      return Optional
          .of("'%s' is '%s', which is shorter than one millisecond. Write 'PT0S' to switch the check off, or one millisecond or longer, such as 'PT5S'."
              .formatted(key, value));
    }
    return Optional.empty();

  }

}
