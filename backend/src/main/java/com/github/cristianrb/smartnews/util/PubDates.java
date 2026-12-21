package com.github.cristianrb.smartnews.util;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/**
 * contributions.pub_date is a varchar in "yyyy-MM-dd HH:mm" (UTC), as written by
 * the RSS handlers. Strings in this format sort chronologically, so range
 * filters compare formatted strings.
 */
public final class PubDates {

    public static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private PubDates() {}

    /** Current UTC time shifted by the given minutes, formatted as a pub_date. */
    public static String nowPlusMinutes(long minutes) {
        return LocalDateTime.now(ZoneOffset.UTC).plusMinutes(minutes).format(FORMAT);
    }

    public static LocalDateTime parse(String pubDate) {
        return LocalDateTime.parse(pubDate, FORMAT);
    }
}
