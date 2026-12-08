package io.vanillabp.cockpit.camunda8;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

import io.vanillabp.integration.test.utils.SuppressOutputExtension;

/**
 * What <code>vanillabp.adapters.&lt;id&gt;.cockpit.suspension-check-interval</code> accepts. Both
 * platform modules hand the raw text to {@link Camunda8SuspensionCheckInterval}, so every form is
 * tested here once. The platform modules test that the text arrives unchanged.
 */
@ExtendWith(SuppressOutputExtension.class)
public class Camunda8SuspensionCheckIntervalTest {

  private static final String KEY = "'vanillabp.adapters.c8.cockpit.suspension-check-interval'";

  private static Duration intervalOf(
      final String value) {

    return Camunda8SuspensionCheckInterval.intervalsOf(Map.of("c8", value), List.of("c8")).get("c8");

  }

  private static String refusalOf(
      final String value) {

    return assertThrows(IllegalStateException.class, () -> intervalOf(value)).getMessage();

  }

  @Test
  @DisplayName("An ISO-8601 duration is taken as written")
  public void anIsoDurationIsTaken() {

    assertEquals(Duration.ofMinutes(30), intervalOf("PT30M"));
    assertEquals(Duration.ofHours(1), intervalOf(" PT1H "));
    assertEquals(Duration.ofDays(1), intervalOf("P1D"));
    assertEquals(Duration.ofMillis(500), intervalOf("PT0.5S"));

  }

  @Test
  @DisplayName("PT0S switches the check off")
  public void zeroSecondsSwitchTheCheckOff() {

    assertEquals(Duration.ZERO, intervalOf("PT0S"));

  }

  @Test
  @DisplayName("An empty or blank value ends the start, and the message names the key")
  public void anEmptyValueIsRefused() {

    final var emptyValue = refusalOf("");
    final var blanksOnly = refusalOf("   ");

    final var expected = KEY
        + " is empty. Write an ISO-8601 duration such as 'PT5S', or remove the key to keep the default 'PT1H'.";
    assertTrue(emptyValue.contains(expected), emptyValue);
    assertTrue(blanksOnly.contains(expected), blanksOnly);

  }

  @Test
  @DisplayName("A key which is not set keeps the default")
  public void aKeyWhichIsNotSetKeepsTheDefault() {

    final var configured = new HashMap<String, String>();
    configured.put("c8", null);

    assertNull(Camunda8SuspensionCheckInterval.intervalsOf(configured, List.of("c8")).get("c8"));
    assertEquals(
        Camunda8SuspensionCheckInterval.DEFAULT,
        Camunda8SuspensionCheckInterval.settingsOf(Map.of(), List.of("c8")).suspensionCheckInterval("c8"));

  }

  @Test
  @DisplayName("A bare number ends the start, and the message shows the ISO form of that many milliseconds and seconds")
  public void aBareNumberIsRefused() {

    final var refusal = refusalOf("3600000");

    assertTrue(refusal.contains(KEY
        + " is 3600000, a number without a unit."), refusal);
    assertTrue(
        refusal.contains(
            "Write an ISO-8601 duration: 'PT1H' if you meant 3600000 milliseconds, or 'PT1000H' if you meant 3600000 seconds."),
        refusal);

  }

  @Test
  @DisplayName("A short form with a unit ends the start, and the message shows its ISO form")
  public void aShortFormIsRefused() {

    assertTrue(refusalOf("1h").contains(KEY
        + " is '1h'. Write it as an ISO-8601 duration: 'PT1H'."));
    assertTrue(refusalOf("30m").contains("Write it as an ISO-8601 duration: 'PT30M'."));
    assertTrue(refusalOf("90s").contains("Write it as an ISO-8601 duration: 'PT1M30S'."));
    assertTrue(refusalOf("1d").contains("Write it as an ISO-8601 duration: 'P1D'."));

  }

  @Test
  @DisplayName("A bare 0 ends the start, and the message names PT0S to switch the check off")
  public void aBareZeroIsRefused() {

    final var refusal = refusalOf("0");

    assertTrue(
        refusal.contains(
            KEY
                + " is 0, a number without a unit. Write it as an ISO-8601 duration: 'PT0S', which switches the check off."),
        refusal);

  }

  @Test
  @DisplayName("A negative value ends the start, in every form")
  public void aNegativeValueIsRefused() {

    assertTrue(refusalOf("-PT1H").contains(KEY
        + " is '-PT1H', which is negative. Write 'PT0S' or more."));
    assertTrue(refusalOf("-5").contains(KEY
        + " is -5, a negative number without a unit."));
    assertTrue(refusalOf("-1h").contains(KEY
        + " is '-1h', which is negative."));

  }

  @Test
  @DisplayName("A duration above zero but below one millisecond ends the start, because the schedule counts milliseconds")
  public void lessThanAMillisecondIsRefused() {

    assertTrue(
        refusalOf("PT0.0001S").contains(KEY
            + " is 'PT0.0001S', which is shorter than one millisecond. Write 'PT0S' to switch the check off, or one millisecond or longer, such as 'PT5S'."));

  }

  @Test
  @DisplayName("Text which is no duration ends the start with an example of the ISO form")
  public void textWhichIsNoDurationIsRefused() {

    assertTrue(refusalOf("soon").contains(KEY
        + " is 'soon', which is no ISO-8601 duration."));

  }

  @Test
  @DisplayName("Every wrong value, and one at an adapter of another type, are named in one message")
  public void everyWrongValueIsNamedAtOnce() {

    final var refusal = assertThrows(
        IllegalStateException.class, () -> Camunda8SuspensionCheckInterval
            .intervalsOf(Map.of("a", "soon", "b", "1h", "c7", "PT1H"), List.of("a", "b")))
        .getMessage();

    assertTrue(
        refusal.startsWith(
            "The Business Cockpit adapter for Camunda 8 cannot read how often it checks for suspended workflows:"),
        refusal);
    assertTrue(
        refusal.contains(
            "'vanillabp.adapters.a.cockpit.suspension-check-interval' is 'soon', which is no ISO-8601 duration"),
        refusal);
    assertTrue(
        refusal.contains(
            "'vanillabp.adapters.b.cockpit.suspension-check-interval' is '1h'. Write it as an ISO-8601 duration: 'PT1H'."),
        refusal);
    assertTrue(
        refusal.contains(
            "'vanillabp.adapters.c7.cockpit.suspension-check-interval' stands at an adapter id which is no Camunda 8 adapter"),
        refusal);
    assertTrue(refusal.contains("Move it to one of: a, b."), refusal);

  }

}
