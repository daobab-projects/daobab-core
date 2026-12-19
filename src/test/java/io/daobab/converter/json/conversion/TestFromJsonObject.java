package io.daobab.converter.json.conversion;

import io.daobab.creation.PlateCreator;
import io.daobab.error.DaobabException;
import io.daobab.model.Column;
import io.daobab.model.Plate;
import io.daobab.test.dao.SakilaTables;
import io.daobab.test.dao.table.Actor;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The single JSON object reader now shared by {@link EntityJsonConversion} and {@link PlateJsonConversion}.
 * <p>
 * Each of them used to carry its own copy of a state machine that ended a string value at the first escaped
 * quote and had no notion of a nested object or array. Since {@code toJson} escapes quotes, a value holding one
 * never survived the round trip - the round-trip tests at the bottom are the ones that used to break.
 */
class TestFromJsonObject implements SakilaTables {

    // ---------------------------------------------------------------- the reader

    @Test
    void readsThePairsOfAnObject() {
        Map<String, String> pairs = read("{\"Name\":\"Ada\",\"Length\":120}");

        assertEquals("Ada", pairs.get("Name"));
        assertEquals("120", pairs.get("Length"));
        assertEquals(2, pairs.size());
    }

    @Test
    void keepsTheOrderOfThePairs() {
        Map<String, String> pairs = read("{\"c\":1,\"a\":2,\"b\":3}");

        assertEquals(List.of("c", "a", "b"), List.copyOf(pairs.keySet()));
    }

    @Test
    void keepsAnEscapedQuoteInsideAValue() {
        //the old reader ended the value at the escaped quote and mis-read everything after it
        Map<String, String> pairs = read("{\"Title\":\"he said \\\"hi\\\"\",\"Length\":7}");

        assertEquals("he said \\\"hi\\\"", pairs.get("Title"), "the escapes stay for the converter to undo");
        assertEquals("7", pairs.get("Length"), "and the pair after it is still found");
    }

    @Test
    void keepsACommaAndABraceInsideAValue() {
        Map<String, String> pairs = read("{\"Title\":\"lee? {,sdsd\",\"Length\":7}");

        assertEquals("lee? {,sdsd", pairs.get("Title"));
        assertEquals("7", pairs.get("Length"));
    }

    @Test
    void readsANestedObjectVerbatim() {
        Map<String, String> pairs = read("{\"Inner\":{\"x\":1,\"y\":\"z\"},\"Length\":7}");

        assertEquals("{\"x\":1,\"y\":\"z\"}", pairs.get("Inner"), "the nested object is left to its own converter");
        assertEquals("7", pairs.get("Length"));
    }

    @Test
    void readsANestedArrayVerbatim() {
        Map<String, String> pairs = read("{\"Tags\":[1,2,3],\"Title\":\"x\"}");

        assertEquals("[1,2,3]", pairs.get("Tags"));
        assertEquals("x", pairs.get("Title"));
    }

    @Test
    void readsANestedArrayOfObjects() {
        Map<String, String> pairs = read("{\"Rows\":[{\"x\":1},{\"x\":2}],\"Title\":\"x\"}");

        assertEquals("[{\"x\":1},{\"x\":2}]", pairs.get("Rows"));
        assertEquals("x", pairs.get("Title"));
    }

    @Test
    void mapsABareNullToNull() {
        Map<String, String> pairs = read("{\"Title\":null,\"Length\":1}");

        assertNull(pairs.get("Title"));
        assertTrue(pairs.containsKey("Title"), "the pair is still there, its value is just absent");
        assertEquals("1", pairs.get("Length"));
    }

    @Test
    void toleratesWhitespaceAroundThePairs() {
        Map<String, String> pairs = read("  { \"Name\" : \"Ada\" , \"Length\" : 120 }  ");

        assertEquals("Ada", pairs.get("Name"));
        assertEquals("120", pairs.get("Length"));
    }

    @Test
    void readsAnEmptyObject() {
        assertEquals(Map.of(), read("{}"));
    }

    // ---------------------------------------------------------------- rejections

    @Test
    void rejectsSomethingThatIsNotAnObject() {
        assertThrows(DaobabException.class, () -> read("[1,2]"));
        assertThrows(DaobabException.class, () -> read("null"));
        assertThrows(DaobabException.class, () -> read(null));
    }

    @Test
    void rejectsAPairWithoutAQuotedKey() {
        assertThrows(DaobabException.class, () -> read("{1:2}"));
    }

    @Test
    void rejectsAPairWithoutASeparator() {
        assertThrows(DaobabException.class, () -> read("{\"a\" 1}"));
    }

    @Test
    void rejectsAPairWithoutAValue() {
        assertThrows(DaobabException.class, () -> read("{\"a\":}"));
    }

    @Test
    void rejectsAnUnterminatedString() {
        assertThrows(DaobabException.class, () -> read("{\"a\":\"x}"));
    }

    @Test
    void rejectsAnUnbalancedNestedObject() {
        assertThrows(DaobabException.class, () -> read("{\"a\":{\"x\":1}"));
    }

    // ---------------------------------------------------------------- round trips through the conversions

    @Test
    void aPlateValueHoldingQuotesAndCommasRoundTrips() {
        String tricky = "he said \"hi\", then {left}";

        Map<Column, Object> values = new HashMap<>();
        values.put(tabFilm.colFilmId(), 7);
        values.put(tabFilm.colDescription(), tricky);
        Plate plate = PlateCreator.ofColumnMap(values);
        PlateJsonConversion conversion = new PlateJsonConversion(plate);

        Plate back = conversion.fromJson(conversion.toJson(new StringBuilder(), plate).toString());

        assertEquals(tricky, back.getValue(tabFilm.colDescription()));
        assertEquals(7, back.getValue(tabFilm.colFilmId()));
    }

    @Test
    void anEntityValueHoldingQuotesRoundTrips() {
        Actor actor = new Actor().setActorId(1).setFirstName("O'Neil \"Bud\"").setLastName("X");
        EntityJsonConversion<Actor> conversion = new EntityJsonConversion<>(new Actor());

        Actor back = conversion.fromJson(Actor.class, conversion.toJson(new StringBuilder(), actor).toString());

        assertEquals("O'Neil \"Bud\"", back.getFirstName());
        assertEquals("X", back.getLastName());
        assertEquals(1, back.getActorId());
        assertNull(back.getLastUpdate(), "a null column stays null");
    }

    // ---------------------------------------------------------------- fixture

    private static Map<String, String> read(String json) {
        return new Reader().read(json);
    }

    /** Exposes the package private reader shared by the two conversions. */
    private static final class Reader extends FromJsonContext {
        Map<String, String> read(String json) {
            return readJsonObject(json);
        }
    }
}
