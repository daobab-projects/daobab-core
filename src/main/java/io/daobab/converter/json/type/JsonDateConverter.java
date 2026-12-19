package io.daobab.converter.json.type;

import io.daobab.converter.json.JsonConverter;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Date;

/**
 * JSON converter for {@link java.util.Date}: rendered as a {@link java.time.LocalDateTime} in the
 * system default zone (millisecond precision) and read back into that zone.
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public class JsonDateConverter extends JsonConverter<Date> {

    private final JsonLocalDateTimeConverter jsonLocalDateTimeConverter = new JsonLocalDateTimeConverter();


    // not obj.toInstant(): a java.util.Date column read from the database holds a java.sql.Date (or Time), whose
    // toInstant() throws UnsupportedOperationException
    @Override
    public void toJson(StringBuilder sb, Date obj) {
        jsonLocalDateTimeConverter.toJson(sb, LocalDateTime.ofInstant(Instant.ofEpochMilli(obj.getTime()), ZoneId.systemDefault()));
    }

    @Override
    public Date fromJson(String json) {
        LocalDateTime ldt = jsonLocalDateTimeConverter.fromJson(json);
        return Date.from(ldt.atZone(ZoneId.systemDefault()).toInstant());
    }
}
