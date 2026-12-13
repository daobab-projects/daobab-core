package io.daobab.converter.json.type;

import io.daobab.converter.json.JsonConverter;
import io.daobab.error.DaobabException;

/**
 * JSON converter for {@link Class}: written as the quoted binary name of the class ({@link Class#getName()}) and
 * read back through the context class loader. Meta data columns (e.g. {@code MetaColumn.FieldClass}) hold a class,
 * so without it a meta data entity could not be turned into JSON at all.
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
@SuppressWarnings("rawtypes")
public class JsonClassConverter extends JsonConverter<Class> {

    @Override
    public void toJson(StringBuilder sb, Class obj) {
        sb.append(QUOTE).append(obj.getName()).append(QUOTE);
    }

    @Override
    public Class fromJson(String json) {
        switch (json) {
            case "boolean": return boolean.class;
            case "byte": return byte.class;
            case "short": return short.class;
            case "int": return int.class;
            case "long": return long.class;
            case "float": return float.class;
            case "double": return double.class;
            case "char": return char.class;
            case "void": return void.class;
            default:
                try {
                    ClassLoader loader = Thread.currentThread().getContextClassLoader();
                    return Class.forName(json, false, loader != null ? loader : JsonClassConverter.class.getClassLoader());
                } catch (ClassNotFoundException e) {
                    throw new DaobabException("Cannot read the class " + json + " out of JSON", e);
                }
        }
    }
}
