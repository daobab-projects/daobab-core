package io.daobab.generator;

import io.daobab.generator.template.GenKeys;
import io.daobab.generator.template.TemplateLanguage;
import io.daobab.generator.template.TemplateProvider;
import io.daobab.model.CompositeColumns;
import io.daobab.model.PrimaryCompositeKey;
import io.daobab.model.PrimaryKey;

import java.util.List;
import java.util.Objects;

import static io.daobab.generator.SaveGenerated.saveGeneratedTo;
import static io.daobab.generator.template.TemplateLanguage.*;
import static io.daobab.generator.template.TemplateType.*;

/**
 * Renders each generated artifact - the entity, the shared column interface, the DTO, the composite key and the
 * target/tables classes (or the TypeScript tables) - by filling the language template with a {@link Replacer} and
 * writing it through {@link SaveGenerated}. It keeps per-run counts of everything it produced, which
 * {@link DaobabGenerator} accumulates.
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public class Writer {

    int generatedColumnsCount = 0;
    int generatedTablesCount = 0;
    int generatedCompositesCount = 0;
    int generatedTargetsCount = 0;
    int generatedDtosCount = 0;
    int generatedDefinitionsCount = 0;

    private TemplateLanguage language;
    private boolean generateDtos = true;

    /**
     * @param language the target language of the generated sources
     */
    public Writer(TemplateLanguage language) {
        this.language = language;
    }

    /** Whether the composite-key name (plus counter suffix) is not already taken by another table. */
    private static boolean isCompositeKeyNameWithSuffixFree(String tableNameWithSuffix, int counter, List<GenerateTable> allTables) {
        for (GenerateTable generateTable : allTables) {
            if (GenerateFormatter.toCamelCase(generateTable.getTableName()).equals(counter == 0 ? tableNameWithSuffix : tableNameWithSuffix + counter)) {
                return false;
            }
        }
        return true;
    }

    /** A free composite-key class name: {@code tableName + "Key"} plus a numeric suffix on a collision. */
    static String createCompositeKeyName(String tableName, List<GenerateTable> allTables) {
        String suffix = "Key";
        String tableNameWithKeySuffix = tableName + suffix;
        int counter = 0;
        while (!isCompositeKeyNameWithSuffixFree(tableNameWithKeySuffix, counter, allTables)) {
            counter++;
        }
        if (counter == 0) {
            return tableNameWithKeySuffix;
        }
        return tableNameWithKeySuffix + counter;
    }

    /**
     * Sets the target language.
     */
    public void setLanguage(TemplateLanguage language) {
        this.language = language;
    }

    /** Sets whether DTOs are generated. */
    public void setGenerateDtos(boolean generateDtos) {
        this.generateDtos = generateDtos;
    }

    /** Writes the composite-key type (Java only). */
    void generateCompositeKey(TemplateLanguage language, GenerateTable table, String path, boolean override) {
        if (Objects.requireNonNull(language) == TemplateLanguage.JAVA) {
            generateJavaCompositeKey(table, path, override);
        }
    }

    /** Renders and writes the composite-key type of the table. */
    void generateJavaCompositeKey(GenerateTable table, String path, boolean override) {

        String tableNameCamel = GenerateFormatter.toCamelCase(table.getTableName());
        String endImport = language == JAVA ? ";" : "";

        Replacer replacer = new Replacer();

        replacer.add(GenKeys.COLUMN_IMPORTS, table.getColumnImport(tableNameCamel, endImport))
                .add(GenKeys.TABLE_PACKAGE, table.getJavaPackage())
                .add(GenKeys.COMPOSITE_KEY_COLUMN_TYPE_INTERFACES, table.getCompositeKeyInterfaces(replacer, "E", language))
                .add(GenKeys.COMPOSITE_KEY_COLUMN_INTERFACES, table.getCompositeKeyInterfaces2(replacer, "E", language))
                .add(GenKeys.COMPOSITE_KEY_METHOD, table.getCompositeMethod(table.getCompositeKeyName(), language))
                .add(GenKeys.COMPOSITE_NAME, table.getCompositeKeyName());
        saveGeneratedTo(replacer.replaceAll(TemplateProvider.getTemplate(language, COMPOSITE_KEY_TEMP)), path, table.getCatalogName(), table.getSchemaName(), (table.isView() ? "view" : "table"), table.getCompositeKeyName(), language, override);
        generatedCompositesCount++;
    }

    /** Renders and writes the target class and (for Java) its {@code Tables} interface for the given tables. */
    void generateJavaTarget(String catalog, String schema, List<GenerateTable> tables, String javaPackageName, String path, boolean override) {
        GenerateTarget target = new GenerateTarget();
        target.setSchemaName(schema);
        target.setCatalogName(catalog);
        target.setTableList(tables);

        StringBuilder javaPackage = JavaPackageResolver.resolve(javaPackageName, catalog, schema);
        target.setJavaPackage(javaPackage.toString());

        Replacer replacer = new Replacer();

        replacer.add(GenKeys.TARGET_CLASS_NAME, target.getTargetClassName())
                .add(GenKeys.TAB_ARRAY, target.getTableArray())
                .add(GenKeys.TABLES_INITIATED, target.getTablesInitiation(language))
                .add(GenKeys.TARGET_TABLES_INTERFACE, target.getTargetTablesInterfaceName())
                .add(GenKeys.TARGET_PACKAGE, target.getJavaPackage() + ";");

        saveGeneratedTo(replacer.replaceAll(TemplateProvider.getTemplate(language, DATA_BASE_TARGET_CLASS)), path, catalog, schema, null, target.getTargetClassName(), language, override);
        generatedTargetsCount++;

        replacer.clear();

        replacer.add(GenKeys.TABLES_INTERFACE_NAME, target.getTargetTablesInterfaceName())
                .add(GenKeys.TAB_IMPORTS, target.getTableImports(language))
                .add(GenKeys.TABLES_INITIATED, target.getTablesInitiation(language))
                .add(GenKeys.TARGET_PACKAGE, target.getJavaPackage() + ";");

        if (language == KOTLIN) {
            //do not generate it for Kotlin
            return;
        }
        saveGeneratedTo(replacer.replaceAll(TemplateProvider.getTemplate(language, DATABASE_TABLES_INTERFACE)), path, catalog, schema, null, target.getTargetTablesInterfaceName(), language, override);
    }

    /** Renders and writes the TypeScript interface for each entity. */
    void createTypeScriptTables(String catalog, String schema, List<GenerateTable> entities, String path, boolean override) {
        if (entities == null) return;

        for (GenerateTable entity : entities) {
            StringBuilder sb = new StringBuilder();
            List<GenerateColumn> ecolumns = entity.getColumnList();

            for (GenerateColumn column : ecolumns) {
                sb.append(" ")
                        .append(column.getFinalFieldName()).append(": ")
                        .append(JDBCTypeConverter.convertToTS(column.getFieldClass()))
                        .append(";\n");
            }

            String str = "\n\n" + TemplateProvider.getTemplate(TYPE_SCRIPT, TABLE_CLASS).replaceAll(GenKeys.TABLE_CAMEL_NAME, GenerateFormatter.toCamelCase(entity.getTableName())).replaceAll(GenKeys.FIELDS, sb.toString()) + "\n\n";

            saveGeneratedTo(str, path, catalog, schema, "typescript", GenerateFormatter.toTypeScriptCase(entity.getTableName()), TYPE_SCRIPT, override);
        }
    }

    /** Renders and writes one shared column interface (with its usage doc table). */
    void generateJavaColumn(String catalog, String schema, GenerateColumn column, String path, boolean override) {

        Replacer replacer = new Replacer();
        replacer.add(GenKeys.CLASS_SIMPLE_NAME, column.getCorrectClassSimpleNameForLanguage(replacer, language))
                .add(GenKeys.COLUMN_NAME, column.getColumnName())
                .add(GenKeys.INTERFACE_NAME, column.getInterfaceName())
                .add(GenKeys.FIELD_NAME, column.getFinalFieldName())
                .add(GenKeys.TABLES_AND_TYPE, column.getTableTypeDescription())
                .add(GenKeys.DB_TYPE, JDBCTypeConverter.getDataBaseTypeName(column.getDataType()))
                .add(GenKeys.PACKAGE, column.getPackage());

        column.setAlreadyGenerated(true);

        saveGeneratedTo(replacer.replaceAll(TemplateProvider.getTemplate(language, COLUMN_INTERFACE)), path, catalog, schema, "column", column.getFinalFieldName(), language, override);
        generatedColumnsCount++;
    }


    /**
     * Generates the annotated definition interface only - the input for the daobab annotation processor,
     * which produces the entity, columns and DTO during the compilation. Always a Java source.
     */
    void generateJavaDefinition(String catalog, String schema, GenerateTable table, String javaackage, String path, boolean override, boolean schemaIntoTable) {
        String tableName = schemaIntoTable ? (schema + "." + table.getTableName()) : table.getTableName();
        String basePackage = JavaPackageResolver.resolve(javaackage, catalog, schema).toString();
        String definitionName = table.getCamelTableName() + "Def";

        String content = GenerateDefinition.getDefinitionContent(table, tableName,
                basePackage + ".definition", definitionName,
                basePackage + (table.isView() ? ".view" : ".table"),
                basePackage + ".column",
                basePackage + ".dto");

        saveGeneratedTo(content, path, catalog, schema, "definition", definitionName, JAVA, override);
        generatedDefinitionsCount++;
    }

    /** Renders and writes the entity class (and its DTO when enabled), wiring the primary-key/composite-key parts. */
    void generateJavaTable(String catalog, String schema, GenerateTable table, List<GenerateTable> allTables, String javaackage, String path, boolean override, boolean schemaIntoTable) {
        String tableName = table.getTableName();
        String tableNameCamel = GenerateFormatter.toCamelCase(table.getTableName());
        String entityName = table.getEntityCamelName(language);
        String dtoName = table.getDtoName();
        boolean generateDto = (language == JAVA || language == KOTLIN) && generateDtos;
        boolean pkExist = table.getPrimaryKeys() != null;
        String compositeKeyName = createCompositeKeyName(tableNameCamel, allTables);

        String basePackage = JavaPackageResolver.resolve(javaackage, catalog, schema).toString();
        String dtoPackage = basePackage + ".dto";
        //a DTO named like a type the entity refers to unqualified (a table MAP, LIST, OBJECTS, ...) would shadow it
        //once imported, so it stays fully qualified in the entity
        boolean dtoQualified = JavaPackageResolver.isTypeNameUsedByEntities(dtoName);
        String dtoRef = dtoQualified ? dtoPackage + "." + dtoName : dtoName;

        table.setJavaPackage(basePackage + (table.isView() ? ".view" : ".table"));

        Replacer replacer = new Replacer();
        String endImport = language == JAVA ? ";" : "";

        if (pkExist) {
            if (table.getPrimaryKeys().size() == 1) {
                replacer.add(GenKeys.PK_IMPORT, "import " + PrimaryKey.class.getName() + endImport)
                        .add(GenKeys.PK_TYPE_IMPORT, "import " + table.getPrimaryKeys().getFirst().getFieldClass().getName() + endImport + "\n");
            } else {
                replacer.add(GenKeys.PK_IMPORT, "import " + PrimaryCompositeKey.class.getName() + endImport + "\n" + "import " + CompositeColumns.class.getName() + endImport)
                        .add(GenKeys.PK_TYPE_IMPORT, "");
            }
        } else {
            replacer.add(GenKeys.PK_IMPORT, "")
                    .add(GenKeys.PK_TYPE_IMPORT, "");
        }

        replacer.add(GenKeys.COLUMN_IMPORTS, table.getColumnImport(tableNameCamel, endImport))
                .add(GenKeys.TYPE_IMPORTS, table.getTypeImports(language))
                .add(GenKeys.DTO_IMPORT, generateDto && !dtoQualified ? "import " + dtoPackage + "." + dtoName + endImport : "")
                .add(GenKeys.TABLE_SUPERCLASS, generateDto ? "DtoTable<" + entityName + ", " + dtoRef + ">" : "Table<" + entityName + ">")
                .add(GenKeys.DTO_METHODS, generateDto ? GenerateDto.getConversionMethods(table, entityName, dtoRef, language) : "")
                .add(GenKeys.COLUMN_INTERFACES, table.getColumnInterfaces(replacer, language, compositeKeyName, tableNameCamel, entityName))
                .add(GenKeys.TABLE_NAME, schemaIntoTable ? (schema + "." + tableName) : tableName)
                .add(GenKeys.TABLE_CAMEL_NAME, entityName)
                .add(GenKeys.COLUMN_METHODS, table.getColumnMethods(language))
                .add(GenKeys.TABLE_PACKAGE, table.getJavaPackage());
        if (pkExist) {
            if (table.getPrimaryKeys().size() == 1) {
                GenerateColumn pkCol = table.getPrimaryKeys().getFirst();
                GeneratedColumnInTable git = pkCol.getColumnInTableOrCreate(tableName);
                String pkColSimpleName = table.getPkTypeSimpleName(language, pkCol);
                if (language == KOTLIN) {
                    replacer.add(GenKeys.PK_INTERFACE, PrimaryKey.class.getSimpleName() + "<" + entityName + "," + pkColSimpleName + "," + pkCol.getFinalFieldNameShortOrLong(tableNameCamel) + "<*, " + pkCol.getCorrectClassSimpleNameForLanguage(replacer, language) + (git.isNullable() ? "?" : "") + ">>");
                    replacer.add(GenKeys.PK_ID_METHOD, table.getPkIdMethod(language));
                } else {
                    //Java
                    replacer.add(GenKeys.PK_INTERFACE, PrimaryKey.class.getSimpleName() + "<" + entityName + "," + pkColSimpleName + "," + table.getPrimaryKeys().getFirst().getFinalFieldNameShortOrLong(tableNameCamel) + ">");
                    replacer.add(GenKeys.PK_ID_METHOD, table.getPkIdMethod(language));
                }

            } else {
                replacer.add(GenKeys.PK_INTERFACE, PrimaryCompositeKey.class.getSimpleName() + "<" + entityName + "," + compositeKeyName + "<" + entityName + ">>");
                replacer.add(GenKeys.PK_ID_METHOD, table.getPkKeyMethod(compositeKeyName, language));

//                generateCompositeKey(compositeKeyName, table);
                table.setCompositeKeyName(compositeKeyName);
            }
        } else {
            replacer.add(GenKeys.PK_INTERFACE, "")
                    .add(GenKeys.PK_ID_METHOD, "");
        }

        saveGeneratedTo(replacer.replaceAll(TemplateProvider.getTemplate(language, TABLE_CLASS)), path, catalog, schema, (table.isView() ? "view" : "table"), entityName, language, override);
        generatedTablesCount++;

        if (generateDto) {
            saveGeneratedTo(GenerateDto.getDtoClassContent(table, dtoPackage, dtoName, language), path, catalog, schema, "dto", dtoName, language, override);
            generatedDtosCount++;
        }

    }

}
