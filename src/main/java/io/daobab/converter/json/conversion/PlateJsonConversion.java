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


    /**
     * The conversions, one per field and in the fields' order. A field shares its name with another field of the
     * plate when the plate joins two tables carrying the same column (the LastUpdate of a film and of an actor):
     * such a field is written under its entity-qualified name ({@code Film.LastUpdate}), so the keys stay unique.
     */
    @SuppressWarnings("rawtypes")
    private final List<FieldJsonConversion> fieldJsonConversions;

    @SuppressWarnings("rawtypes")
    private final List<Field> fields;

    private final JsonConverterManager jsonConverterManager;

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
        this.jsonConverterManager = jsonConverterManager;
        Map<String, Long> fieldsPerName = fields.stream().collect(Collectors.groupingBy(Field::getFieldName, Collectors.counting()));
        fieldJsonConversions = fields.stream()
                .map(field -> new FieldJsonConversion(field, jsonConverterManager, fieldsPerName.get(field.getFieldName()) > 1
                        ? field.entityClass().getSimpleName() + "." + field.getFieldName()
                        : field.getFieldName()))
                .collect(Collectors.toList());
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    public StringBuilder toJson(StringBuilder sb, Plate entity) {
        if (entity == null) return sb;
        int maxSizeMinus1 = fields.size() - 1;
        sb.append("{");
        for (int i = 0; i < fields.size(); i++) {
            fieldJsonConversions.get(i).toJson(sb, entity.getValue(fields.get(i)));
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

    /**
     * The conversions of a {@link io.daobab.model.FlatPlate}, keyed by field name: flattening a plate merges its
     * entities' values by field name, so the fields sharing a name share one key there (and one conversion).
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    public Map<String, FieldJsonConversion> toFlatJsonConversion() {
        Map<String, FieldJsonConversion> jsonConverters = new HashMap<>();
        if (fieldJsonConversions.size() < fields.size()) {
            throw new DaobabException("JSON converters don't match the number of fields");
        }
        for (int i = 0; i < fields.size(); i++) {
            Field field = fields.get(i);
            FieldJsonConversion conversion = fieldJsonConversions.get(i);
            jsonConverters.putIfAbsent(field.getFieldName(), conversion.getJsonName().equals(field.getFieldName())
                    ? conversion
                    : new FieldJsonConversion(field, jsonConverterManager));
        }
        return jsonConverters;
    }


    @SuppressWarnings("rawtypes")
    public Plate fromJsonMap(Map<String, String> mapString) {
        Map<Field, Object> map = new HashMap<>();
        for (FieldJsonConversion fieldJsonConversion : fieldJsonConversions) {
            map.put(fieldJsonConversion.getTargetField(), fieldJsonConversion.fromJson(mapString.get(fieldJsonConversion.getJsonName())));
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
