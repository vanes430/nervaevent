package com.github.vanes430.eventcore.util;

import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

/**
 * Real-world time helper using {@code java.time}. Zone, pattern and locale
 * come from eventcore's {@code config.yml} ({@code time.zone},
 * {@code time.format}, {@code time.locale}).
 */
public final class TimeService {

    private final ZoneId zoneId;
    private final DateTimeFormatter formatter;

    public TimeService(final String zoneId, final String pattern, final String localeTag) {
        this.zoneId = ZoneId.of(zoneId);
        this.formatter = DateTimeFormatter.ofPattern(pattern, Locale.forLanguageTag(localeTag));
    }

    /** Current time in the configured zone, e.g. {@code "Sabtu, 14:05:09"}. */
    public String getCurrentTime() {
        return ZonedDateTime.now(zoneId).format(formatter);
    }
}
