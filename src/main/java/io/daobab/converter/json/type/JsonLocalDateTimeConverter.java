package io.daobab.converter.json.type;

import io.daobab.converter.json.JsonConverter;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * JSON converter for {@link java.time.LocalDateTime}: written as a quoted
 * {@code yyyy-MM-dd'T'HH:mm:ss.SSS} value (millisecond precision) and parsed back with the same pattern.
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public class JsonLocalDateTimeConverter extends JsonConverter<LocalDateTime> {

    // uuuu (proleptic year), not yyyy (year of era): yyyy cannot parse the year 0 and the years BC back
    static final String dateTimeFormat = "uuuu-MM-dd'T'HH:mm:ss.SSS";

    @Override
    public void toJson(StringBuilder sb, LocalDateTime obj) {
        sb.append(QUOTE);
        appendDate(sb, obj.getYear(), obj.getMonthValue(), obj.getDayOfMonth());
        sb.append("T");
        appendTime(sb, obj.getHour(), obj.getMinute(), obj.getSecond(), obj.getNano());
        sb.append(QUOTE);
    }

    @Override
    public LocalDateTime fromJson(String json) {
        return LocalDateTime.parse(json, DateTimeFormatter.ofPattern(dateTimeFormat));
    }
}
