package io.daobab.converter.json.conversion;

import io.daobab.converter.json.JsonConverter;
import io.daobab.converter.json.JsonConverterManager;
import io.daobab.error.DaobabException;
import io.daobab.model.Field;

import java.util.List;

public class FieldJsonConversion<F> {


    final Field<?, ?, ?> targetField;

    final String fieldName;
    final JsonConverter<F> jsonConverter;

    public FieldJsonConversion(Field<?, F, ?> field) {
        this(field, JsonConverterManager.INSTANCE);
    }

    public FieldJsonConversion(Field<?, F, ?> field, JsonConverterManager manager) {
        this(field, manager, field.getFieldName());
    }

    /**
     * @param jsonName the key the value is written under and read from: the field name, unless another field of
     *                 the same plate carries that name too
     */
    @SuppressWarnings("unchecked")
    public FieldJsonConversion(Field<?, F, ?> field, JsonConverterManager manager, String jsonName) {
        targetField = field;
        fieldName = jsonName;
        if (field.getJsonConverter() != null) {
            jsonConverter = field.getJsonConverter();
        } else {
            jsonConverter = (JsonConverter<F>) manager.getConverter(field).orElseThrow(() -> new DaobabException("Cannot find Json converter for %s", field.getFieldClass()));
        }
    }

    public StringBuilder toJson(StringBuilder sb, F value) {
        sb.append("\"").append(fieldName).append("\"").append(":");
        if (value == null) {
            sb.append("null");
        } else {
            jsonConverter.toJson(sb, value);
        }
        return sb;
    }

    public StringBuilder toJson(StringBuilder sb, List<F> values) {
        sb.append("\"").append(fieldName).append("\"").append(" : [");
        toJsonNoName(sb, values);
        sb.append("]");
        return sb;
    }

    private void toJsonNoName(StringBuilder sb, F value) {
        jsonConverter.toJson(sb, value);
    }

    private void toJsonNoName(StringBuilder sb, List<F> values) {
        int maxSizeMinus1 = values.size() - 1;
        for (int i = 0; i < values.size(); i++) {
            toJsonNoName(sb, values.get(i));
            if (i != maxSizeMinus1) {
                sb.append(",");
            }
        }
    }

    /**
     * Converts the raw value of the pair: {@code null} for a JSON {@code null} (the reader hands a bare null over as
     * {@code null}). A text value arrives verbatim, so an empty string, the string {@code "null"} and the leading or
     * trailing blanks survive the round trip; any other value is trimmed, and a blank one is taken for {@code null}.
     */
    public F fromJson(String jsonValue) {
        if (jsonValue == null) {
            return null;
        }
        if (isText()) {
            return jsonConverter.fromJson(jsonValue);
        }

        String trimmedJsonValue = jsonValue.trim();

        if (trimmedJsonValue.equals("null") || trimmedJsonValue.isEmpty()) {
            return null;
        }
        return jsonConverter.fromJson(trimmedJsonValue);
    }

    /** Whether the field holds text, which is read without trimming it. */
    private boolean isText() {
        Class<?> fieldClass = targetField.getFieldClass();
        return String.class.equals(fieldClass) || Character.class.equals(fieldClass) || char.class.equals(fieldClass);
    }

    /** The key the value is written under and read from. */
    public String getJsonName() {
        return fieldName;
    }

    public Field<?, ?, ?> getTargetField() {
        return targetField;
    }
}
