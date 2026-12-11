package io.daobab.converter.json.conversion;

import io.daobab.converter.json.JsonConverterManager;
import io.daobab.creation.PlateCreator;
import io.daobab.error.DaobabException;
import io.daobab.model.Field;
import io.daobab.model.Plate;
import io.daobab.target.buffer.single.Plates;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

public class PlateJsonConversion extends FromJsonContext {


    @SuppressWarnings("rawtypes")
    private final Map<String, FieldJsonConversion> fieldJsonConversions;

    @SuppressWarnings("rawtypes")
    private final List<Field> fields;

    public PlateJsonConversion(List<Field> fields1) {
        this(fields1, JsonConverterManager.INSTANCE);
    }

    public PlateJsonConversion(Plate plate) {
        this(plate.fields(), JsonConverterManager.INSTANCE);
    }

    public PlateJsonConversion(Plate plate, JsonConverterManager jsonConverterManager) {
        this(plate.fields(), jsonConverterManager);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    public PlateJsonConversion(List<Field> fields, JsonConverterManager jsonConverterManager) {
        this.fields = fields;
        fieldJsonConversions = fields.stream().collect(Collectors.toMap(Field::getFieldName, c -> new FieldJsonConversion(c, jsonConverterManager)));
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    public StringBuilder toJson(StringBuilder sb, Plate entity) {
        if (entity == null) return sb;
        int maxSizeMinus1 = fields.size() - 1;
        sb.append("{");
        for (int i = 0; i < fields.size(); i++) {
            Field field = fields.get(i);
            FieldJsonConversion fieldJsonConversion = fieldJsonConversions.get(field.getFieldName());
            fieldJsonConversion.toJson(sb, entity.getValue(field));
            if (i != maxSizeMinus1) {
                sb.append(",");
            }
        }
        sb.append("}");
        return sb;
    }

    public StringBuilder toJson(StringBuilder sb, Plates entities) {
        int maxSizeMinus1 = entities.size() - 1;
        sb.append("[");
        for (int i = 0; i < entities.size(); i++) {
            toJson(sb, entities.get(i));
            if (i != maxSizeMinus1) {
                sb.append(",");
            }
        }
        sb.append("]");
        return sb;
    }

    @SuppressWarnings("rawtypes")
    public Map<String, FieldJsonConversion> toFlatJsonConversion() {
        Map<String, FieldJsonConversion> jsonConverters = new HashMap<>();
        if (fieldJsonConversions.size() < fields.size()) {
            throw new DaobabException("JSON converters don't match the number of fields");
        }
        for (int i = 0; i < fields.size(); i++) {
            String fieldName = fields.get(i).getFieldName();
            jsonConverters.put(fieldName, fieldJsonConversions.get(fieldName));
        }
        return jsonConverters;
    }


    @SuppressWarnings("rawtypes")
    public Plate fromJsonMap(Map<String, String> mapString) {
        Map<Field, Object> map = new HashMap<>();
        for (Map.Entry<String, FieldJsonConversion> fieldJsonConversion : fieldJsonConversions.entrySet()) {
            String fieldName = fieldJsonConversion.getKey();
            Field field = fieldJsonConversion.getValue().getTargetField();
            map.put(field, fieldJsonConversion.getValue().fromJson(mapString.get(fieldName)));
        }
        return PlateCreator.ofFieldMap(map);
    }


    /**
     * Rebuilds the plate from its JSON object form; every pair is handed to the converter of the field of the
     * same name (see {@link #fromJsonMap}).
     */
    public Plate fromJson(String json) {
        return fromJsonMap(readJsonObject(json));
    }


}
