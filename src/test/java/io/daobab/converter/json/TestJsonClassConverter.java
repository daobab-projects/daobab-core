package io.daobab.converter.json;

import io.daobab.converter.json.type.JsonClassConverter;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A meta data column holds a class (MetaColumn.FieldClass): there was no JSON converter for it, so meta data
 * entities could not be turned into JSON.
 */
class TestJsonClassConverter {

    @Test
    void aClassIsWrittenByItsNameAndReadBack() {
        JsonClassConverter converter = new JsonClassConverter();
        StringBuilder sb = new StringBuilder();
        converter.toJson(sb, BigDecimal.class);

        assertEquals("\"java.math.BigDecimal\"", sb.toString());
        assertEquals(BigDecimal.class, converter.fromJson("java.math.BigDecimal"));
        assertEquals(int.class, converter.fromJson("int"));
        assertEquals(byte[].class, converter.fromJson(byte[].class.getName()));
    }

    @Test
    void theClassConverterIsRegistered() {
        assertEquals(JsonClassConverter.class, JsonConverterManager.INSTANCE.getTypeConverter(Class.class).orElseThrow().getClass());
    }
}
