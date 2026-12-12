package io.daobab.generator;

import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Builds the Java package of the generated sources from the base package plus the database catalog and schema:
 * it lower-cases them and appends a {@code _catalog} / {@code _schema} suffix when the name collides with a Java
 * keyword, a Daobab keyword or a Windows-reserved name. The {@code %} wildcard and blanks are ignored.
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public class JavaPackageResolver {

    //all lowercase
    static final List<String> forbiddenNames = Arrays.asList("abstract", "assert", "boolean", "break", "byte", "case",
            "catch", "char", "class", "const", "continue", "default",
            "double", "do", "else", "enum", "extends", "false",
            "final", "finally", "float", "for", "goto", "if",
            "implements", "import", "instanceof", "int", "interface", "long",
            "native", "new", "null", "package", "private", "protected",
            "public", "return", "short", "static", "strictfp", "super",
            "switch", "synchronized", "this", "throw", "throws", "transient",
            "true", "try", "void", "volatile", "while",

            //Daobab KeyWords
            "sequencename", "idgeneratortype", "sqlupdate", "entity",
            "id", "entityrelationmap", "entitymap", "object", "class", "field",
            //Windows forbidden
            "con", "nul", "aux", "lst", "prn", "eof", "inp", "out"

    );

    //all lowercase - the names a column field cannot take on top of forbiddenNames
    private static final List<String> forbiddenColumnOnlyNames = Arrays.asList(
            //a record DTO cannot declare a component named like a method of Object (JLS 8.10.1)
            "clone", "finalize", "getclass", "hashcode", "notify", "notifyall", "tostring", "wait",
            //the DTO's static builder() and its Builder class
            "builder",
            //a column interface of these names would shadow the type the generated sources import
            "column", "table", "map", "list", "objects", "arrays"
    );

    //the simple names the generated entities refer to without qualification: a DTO of such a name (a table MAP,
    //LIST, OBJECTS, ENTITY, ...) would shadow the type once imported into its entity
    private static final List<String> typeNamesUsedByEntities = Arrays.asList(
            "Arrays", "List", "Map", "Objects", "Object", "String", "Override", "SuppressWarnings", "Any",
            "Column", "CompositeColumns", "DaobabCache", "DtoTable", "Entity", "PrimaryCompositeKey", "PrimaryKey",
            "RelatedTo", "Table", "TableColumn", "TableInformation"
    );

    private JavaPackageResolver() {
    }

    /**
     * Whether a generated entity refers to a type of this simple name without qualification, so that a DTO of the
     * same name has to stay fully qualified in the entity instead of being imported (the generator and the
     * annotation processor alike).
     *
     * @param simpleName the DTO's simple name
     * @return true when importing a type of this name would shadow one the entity uses
     */
    public static boolean isTypeNameUsedByEntities(String simpleName) {
        return typeNamesUsedByEntities.contains(simpleName);
    }

    /**
     * Whether a column field name has to be changed (the generator and the annotation processor append
     * {@code Column}): a Java or Daobab keyword, a Windows-reserved name, a name a record component cannot have,
     * or a name that would shadow a type the generated sources use. Case-insensitive.
     *
     * @param fieldName the capitalized field name
     * @return true when the name cannot be used as it is
     */
    public static boolean isForbiddenColumnName(String fieldName) {
        if (fieldName == null) return false;
        String lower = fieldName.toLowerCase(Locale.ROOT);
        return forbiddenNames.contains(lower) || forbiddenColumnOnlyNames.contains(lower);
    }

    /**
     * The full package: {@code jpackage[.catalog][.schema]}.
     */
    public static StringBuilder resolve(String jpackage, String catalog, String schema) {

        StringBuilder sb = new StringBuilder();
        sb.append(jpackage);

        StringBuilder properCatalog = resolveCatalog(catalog);
        StringBuilder properSchema = resolveSchema(schema);

        if (!properCatalog.isEmpty()) {
            sb.append(".").append(properCatalog);
        }

        if (!properSchema.isEmpty()) {
            sb.append(".").append(properSchema);
        }


        return sb;
    }

    /** The catalog package segment (empty for a blank/wildcard catalog), suffixed on a reserved-name clash. */
    public static StringBuilder resolveCatalog(String catalog) {
        StringBuilder sb = new StringBuilder();
        if (catalog != null && !catalog.trim().isEmpty() && !"%".equals(catalog)) {
            boolean forbidden = forbiddenNames.contains(catalog.toLowerCase(Locale.ROOT));
            sb.append(catalog.toLowerCase(Locale.ROOT));
            if (forbidden) {
                sb.append("_catalog");
            }
        }

        return sb;
    }

    /** The schema package segment (empty for a blank/wildcard schema), suffixed on a reserved-name clash. */
    public static StringBuilder resolveSchema(String schema) {
        StringBuilder sb = new StringBuilder();
        if (schema != null && !schema.trim().isEmpty() && !"%".equals(schema)) {
            boolean forbidden = forbiddenNames.contains(schema.toLowerCase(Locale.ROOT));
            sb.append(schema.toLowerCase(Locale.ROOT));
            if (forbidden) {
                sb.append("_schema");
            }
        }

        return sb;
    }


}
