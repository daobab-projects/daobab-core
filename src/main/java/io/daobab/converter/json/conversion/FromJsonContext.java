package io.daobab.converter.json.conversion;

import io.daobab.error.DaobabException;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Reads a JSON object into the raw {@code name -> value} pairs the field converters expect.
 * <p>
 * Shared by {@link EntityJsonConversion} and {@link PlateJsonConversion}, which used to carry a copy each of the
 * same hand written state machine. That one ended a string value at the first escaped quote it met - although
 * {@code toJson} escapes quotes, so a value containing one never survived the round trip - and could not hold a
 * nested object or array at all. The scanning rules here match
 * {@link io.daobab.converter.json.type.JsonCollectionBaseConverter}, which already had them right for arrays.
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
class FromJsonContext {

    /**
     * Splits a JSON object into its top level pairs.
     * <p>
     * The values keep the form the field converters read: a quoted string arrives without its surrounding quotes
     * but with its escape sequences intact (the converter unescapes them), while a number, a boolean, a nested
     * object and a nested array arrive verbatim. A bare {@code null} becomes a {@code null} value.
     *
     * @param json the JSON object, with or without surrounding whitespace
     * @return the pairs, in the order they appear
     * @throws DaobabException when the text is not a JSON object, or one of its pairs is malformed
     */
    protected Map<String, String> readJsonObject(String json) {
        if (json == null) {
            throw new DaobabException("Problem during json conversion. There is nothing to read");
        }
        String trimmed = json.trim();
        if (!trimmed.startsWith("{") || !trimmed.endsWith("}")) {
            throw new DaobabException("Cannot convert a JSON array");
        }
        String body = trimmed.substring(1, trimmed.length() - 1);

        Map<String, String> rv = new LinkedHashMap<>();
        int i = 0;
        while (i < body.length()) {
            i = skipSeparators(body, i);
            if (i == body.length()) {
                break;
            }
            if (body.charAt(i) != '"') {
                throw new DaobabException("Problem during json conversion. Cannot find a key");
            }
            StringBuilder key = new StringBuilder();
            i = readQuoted(body, i, key);
            if (key.length() == 0) {
                throw new DaobabException("Problem during json conversion. Cannot find a key");
            }
            i = skipWhitespace(body, i);
            if (i == body.length() || body.charAt(i) != ':') {
                throw new DaobabException("Problem during json conversion. Cannot find the value of %s", key);
            }
            i = skipWhitespace(body, i + 1);
            if (i == body.length()) {
                throw new DaobabException("Problem during json conversion. Cannot find the value of %s", key);
            }

            StringBuilder value = new StringBuilder();
            char first = body.charAt(i);
            String stored;
            if (first == '"') {
                i = readQuoted(body, i, value);
                stored = value.toString();
            } else if (first == '{' || first == '[') {
                i = readBalanced(body, i, value);
                stored = value.toString();
            } else {
                i = readBare(body, i, value);
                String bare = value.toString().trim();
                stored = bare.isEmpty() || "null".equals(bare) ? null : bare;
            }
            rv.put(key.toString(), stored);
        }
        return rv;
    }

    /** Skips the whitespace and the commas between two pairs. */
    private static int skipSeparators(String body, int from) {
        int i = from;
        while (i < body.length() && (Character.isWhitespace(body.charAt(i)) || body.charAt(i) == ',')) {
            i++;
        }
        return i;
    }

    private static int skipWhitespace(String body, int from) {
        int i = from;
        while (i < body.length() && Character.isWhitespace(body.charAt(i))) {
            i++;
        }
        return i;
    }

    /**
     * Reads the quoted string starting at {@code from} into {@code into}, without its quotes but with its escape
     * sequences kept verbatim - unescaping them is the value converter's job.
     *
     * @return the index just after the closing quote
     */
    private static int readQuoted(String body, int from, StringBuilder into) {
        int i = from + 1; //past the opening quote
        while (i < body.length()) {
            char c = body.charAt(i);
            if (c == '\\' && i + 1 < body.length()) {
                into.append(c).append(body.charAt(i + 1));
                i += 2;
                continue;
            }
            if (c == '"') {
                return i + 1;
            }
            into.append(c);
            i++;
        }
        throw new DaobabException("Problem during json conversion. A string is not closed");
    }

    /**
     * Reads the object or array starting at {@code from} into {@code into}, verbatim and whole - the braces and
     * brackets of the nested value included, so its own converter can parse it.
     *
     * @return the index just after the closing brace or bracket
     */
    private static int readBalanced(String body, int from, StringBuilder into) {
        int depth = 0;
        boolean inQuotes = false;
        int i = from;
        while (i < body.length()) {
            char c = body.charAt(i);
            into.append(c);
            if (inQuotes) {
                if (c == '\\' && i + 1 < body.length()) {
                    into.append(body.charAt(++i));
                } else if (c == '"') {
                    inQuotes = false;
                }
            } else if (c == '"') {
                inQuotes = true;
            } else if (c == '{' || c == '[') {
                depth++;
            } else if (c == '}' || c == ']') {
                depth--;
                if (depth == 0) {
                    return i + 1;
                }
            }
            i++;
        }
        throw new DaobabException("Problem during json conversion. An object or an array is not closed");
    }

    /** Reads an unquoted value (a number, a boolean, {@code null}) up to the comma ending it. */
    private static int readBare(String body, int from, StringBuilder into) {
        int i = from;
        while (i < body.length() && body.charAt(i) != ',') {
            into.append(body.charAt(i));
            i++;
        }
        return i;
    }
}
