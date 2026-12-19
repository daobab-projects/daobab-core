package io.daobab.converter.json.conversion;

import io.daobab.converter.json.type.JsonByteArrayConverter;
import io.daobab.converter.json.type.JsonIntegerConverter;
import io.daobab.converter.json.type.JsonListConverter;
import io.daobab.converter.json.type.JsonStringConverter;
import io.daobab.creation.PlateCreator;
import io.daobab.model.Column;
import io.daobab.model.Plate;
import io.daobab.test.dao.SakilaTables;
import io.daobab.test.dao.table.Actor;
import org.junit.jupiter.api.Test;

import java.sql.Timestamp;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * JSON values that used to be lost or mangled on the way out or back in.
 */
class TestJsonRoundTripCornerCases implements SakilaTables {

    /**
     * A text value used to be trimmed, and an empty string or the string "null" turned into a null.
     */
    @Test
    void aTextKeepsItsBlanksAndAnEmptyOrNullLookingValue() {
        EntityJsonConversion<Actor> conversion = new EntityJsonConversion<>(tabActor);
        Actor actor = new Actor().setActorId(1).setFirstName("").setLastName("null").setLastUpdate(null);
        Actor padded = new Actor().setActorId(2).setFirstName("  Ann ").setLastName(null);

        Actor back = conversion.fromJson(Actor.class, conversion.toJson(new StringBuilder(), actor).toString());
        Actor paddedBack = conversion.fromJson(Actor.class, conversion.toJson(new StringBuilder(), padded).toString());

        assertEquals("", back.getFirstName());
        assertEquals("null", back.getLastName());
        assertEquals("  Ann ", paddedBack.getFirstName());
        assertNull(paddedBack.getLastName());
    }

    /**
     * A null element threw on writing a list of texts, and could not be read back from a list of numbers.
     */
    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void aNullElementOfACollectionRoundTrips() {
        JsonListConverter texts = new JsonListConverter(new JsonStringConverter());
        JsonListConverter numbers = new JsonListConverter(new JsonIntegerConverter());

        StringBuilder textJson = new StringBuilder();
        texts.toJson(textJson, Arrays.asList("a", null, "null"));
        StringBuilder numberJson = new StringBuilder();
        numbers.toJson(numberJson, Arrays.asList(1, null, 3));

        assertEquals(Arrays.asList("a", null, "null"), texts.fromJson(textJson.toString()));
        assertEquals(Arrays.asList(1, null, 3), numbers.fromJson(numberJson.toString()));
    }

    /**
     * A plate joining two tables that share a column (LastUpdate of a film and of an actor) used to throw an
     * IllegalStateException (duplicate key) on its way to JSON.
     */
    @Test
    void aPlateJoiningTwoTablesWithTheSameColumnRoundTrips() {
        Timestamp filmUpdate = Timestamp.valueOf("2024-01-02 03:04:05");
        Timestamp actorUpdate = Timestamp.valueOf("2025-06-07 08:09:10");
        Map<Column, Object> values = new LinkedHashMap<>();
        values.put(tabFilm.colTitle(), "ALIEN");
        values.put(tabFilm.colLastUpdate(), filmUpdate);
        values.put(tabActor.colLastUpdate(), actorUpdate);
        Plate plate = PlateCreator.ofColumnMap(values);

        PlateJsonConversion conversion = new PlateJsonConversion(plate);
        String json = conversion.toJson(new StringBuilder(), plate).toString();

        assertTrue(json.contains("\"Film.LastUpdate\""), json);
        assertTrue(json.contains("\"Actor.LastUpdate\""), json);
        Plate back = conversion.fromJson(json);
        assertEquals("ALIEN", back.getValue(tabFilm.colTitle()));
        assertEquals(filmUpdate, back.getValue(tabFilm.colLastUpdate()));
        assertEquals(actorUpdate, back.getValue(tabActor.colLastUpdate()));
    }

    /**
     * A flat plate came out as {@code Title:"Title":"ALIEN"Length:"Length":10}.
     */
    @Test
    void aFlatPlateIsAJsonObject() {
        Map<Column, Object> values = new LinkedHashMap<>();
        values.put(tabFilm.colTitle(), "ALIEN");
        values.put(tabFilm.colLength(), 10);
        String json = PlateCreator.ofColumnMap(values).toFlat().toJson();

        assertTrue(json.startsWith("{") && json.endsWith("}"), json);
        assertTrue(json.contains("\"Title\":\"ALIEN\""), json);
        assertTrue(json.contains("\"Length\":10"), json);
        assertTrue(json.contains(","), json);
        assertEquals(1, json.split("\"Title\"", -1).length - 1, json);
    }

    /**
     * A byte array was written in the BAIS form before 1.8.3 and is written as Base64 now: both are read.
     */
    @Test
    @SuppressWarnings("removal")
    void aByteArrayWrittenByAnEarlierReleaseIsStillRead() {
        byte[] bytes = {0, (byte) 200, 'A', 'B', 'C', 1, 2, 3, (byte) 255};
        JsonByteArrayConverter converter = new JsonByteArrayConverter();

        assertArrayEquals(bytes, converter.fromJson(JsonByteArrayConverter.convert(bytes)));
        StringBuilder base64 = new StringBuilder();
        converter.toJson(base64, bytes);
        assertArrayEquals(bytes, converter.fromJson(base64.substring(1, base64.length() - 1)));
        //an ASCII-only legacy value which is no valid Base64
        assertArrayEquals("plain text".getBytes(), converter.fromJson(JsonByteArrayConverter.convert("plain text".getBytes())));
    }

}
