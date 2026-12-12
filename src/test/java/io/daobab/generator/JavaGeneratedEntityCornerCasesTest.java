package io.daobab.generator;

import io.daobab.generator.template.TemplateLanguage;
import io.daobab.model.Column;
import io.daobab.model.Entity;
import io.daobab.model.PrimaryKey;
import org.junit.jupiter.api.Test;

import javax.tools.*;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Generates and compiles the Java sources of tables whose names or columns used to produce code that did not
 * compile or misbehaved: a table named like its key column, a DTO named like a type the entity uses, an array
 * column in a DTO without a single key, a composite key entity's equality and the not-null marker.
 */
class JavaGeneratedEntityCornerCasesTest {

    private static final String BASE_PACKAGE = "gentest";

    /**
     * CURRENCY.CURRENCY gave {@code return colgentest.column.Currency();}, and ORDER_STATUS.ORDER_STATUS a
     * {@code colID()} typed with the DTO {@code OrderStatus} instead of the column interface.
     */
    @Test
    void aTableNamedLikeItsKeyColumnCompiles() throws Exception {
        List<GenerateColumn> all = new ArrayList<>();
        GenerateTable currency = table("CURRENCY", all, List.of(column(all, "CURRENCY", "CURRENCY", String.class, "0")));
        GenerateTable orderStatus = table("ORDER_STATUS", all, List.of(column(all, "ORDER_STATUS", "ORDER_STATUS", Integer.class, "0")),
                column(all, "ORDER_STATUS", "LABEL", String.class, "1"));

        Path outDir = generate(all, currency, orderStatus);

        try (URLClassLoader loader = load(outDir)) {
            Object entity = loader.loadClass("gentest.table.CurrencyEntity").getConstructor().newInstance();
            assertEquals("CURRENCY", ((PrimaryKey<?, ?, ?>) entity).colID().getColumnName());

            Object status = loader.loadClass("gentest.table.OrderStatusEntity").getConstructor().newInstance();
            assertEquals("ORDER_STATUS", ((PrimaryKey<?, ?, ?>) status).colID().getColumnName());
        }
    }

    /**
     * A DTO named {@code Map} or {@code Objects}, imported into its entity, shadowed {@code java.util.Map} of the
     * entity's constructor and {@code java.util.Objects} of its equality.
     */
    @Test
    void aDtoNamedLikeATypeTheEntityUsesStaysQualified() throws Exception {
        List<GenerateColumn> all = new ArrayList<>();
        GenerateTable map = table("MAP", all, List.of(column(all, "MAP", "MAP_ID", Integer.class, "0")),
                column(all, "MAP", "LABEL", String.class, "1"));
        GenerateTable objects = table("OBJECTS", all, List.of(column(all, "OBJECTS", "OBJECTS_ID", Integer.class, "0")));

        Path outDir = generate(all, map, objects);

        String entitySource = Files.readString(outDir.resolve(BASE_PACKAGE).resolve("table/MapEntity.java"));
        assertFalse(entitySource.contains("import gentest.dto.Map;"), entitySource);
        assertTrue(entitySource.contains("DtoTable<MapEntity, gentest.dto.Map>"), entitySource);

        try (URLClassLoader loader = load(outDir)) {
            Class<?> entityClass = loader.loadClass("gentest.table.MapEntity");
            Object entity = entityClass.getConstructor().newInstance();
            entity = entityClass.getMethod("setMapId", Integer.class).invoke(entity, 3);
            Object dto = entityClass.getMethod("toDto").invoke(entity);
            assertEquals("gentest.dto.Map", dto.getClass().getName());
            assertEquals(3, dto.getClass().getMethod("getMapId").invoke(dto));
        }
    }

    /**
     * A record compares an array component by reference, so two DTOs of the same row were not equal.
     */
    @Test
    void aDtoWithAnArrayAndNoSingleKeyComparesItByContent() throws Exception {
        List<GenerateColumn> all = new ArrayList<>();
        GenerateTable document = table("DOCUMENT", all, List.of(),
                column(all, "DOCUMENT", "DOC_NAME", String.class, "1"),
                column(all, "DOCUMENT", "PAYLOAD", byte[].class, "1"));

        Path outDir = generate(all, document);

        try (URLClassLoader loader = load(outDir)) {
            Class<?> dtoClass = loader.loadClass("gentest.dto.Document");
            Object first = dtoClass.getConstructors()[0].newInstance("a.pdf", new byte[]{1, 2, 3});
            Object second = dtoClass.getConstructors()[0].newInstance("a.pdf", new byte[]{1, 2, 3});
            Object other = dtoClass.getConstructors()[0].newInstance("a.pdf", new byte[]{1, 2, 4});

            assertEquals(first, second);
            assertEquals(first.hashCode(), second.hashCode());
            assertNotEquals(first, other);
        }
    }

    /**
     * The processor compares composite key entities by their key; the generator's ones used identity, so the same
     * schema behaved differently in sets and maps depending on the path it was generated with.
     */
    @Test
    void aCompositeKeyEntityComparesItsKeyAndNotNullIsMarked() throws Exception {
        List<GenerateColumn> all = new ArrayList<>();
        GenerateTable filmActor = table("FILM_ACTOR", all,
                List.of(column(all, "FILM_ACTOR", "FILM_ID", Integer.class, "0"), column(all, "FILM_ACTOR", "ACTOR_ID", Integer.class, "0")),
                column(all, "FILM_ACTOR", "NOTE", String.class, "1"));

        Path outDir = generate(all, filmActor);

        //JDBC NULLABLE "0" is a NOT NULL column (the generator used to look for "yes" and never marked one)
        String entitySource = Files.readString(outDir.resolve(BASE_PACKAGE).resolve("table/FilmActorEntity.java"));
        assertTrue(entitySource.contains("new TableColumn(colFilmId()).primaryKey().size(10).notNull()"), entitySource);
        assertTrue(entitySource.contains("new TableColumn(colNote()).size(10)\n") || entitySource.contains("new TableColumn(colNote()).size(10)\r\n"), entitySource);

        try (URLClassLoader loader = load(outDir)) {
            Class<?> entityClass = loader.loadClass("gentest.table.FilmActorEntity");
            Object first = filmActor(entityClass, 1, 2, "x");
            Object sameKey = filmActor(entityClass, 1, 2, "y");
            Object otherKey = filmActor(entityClass, 1, 3, "x");

            assertEquals(first, sameKey);
            assertEquals(first.hashCode(), sameKey.hashCode());
            assertNotEquals(first, otherKey);
        }
    }

    private static Object filmActor(Class<?> entityClass, int filmId, int actorId, String note) throws Exception {
        Object entity = entityClass.getConstructor().newInstance();
        entity = entityClass.getMethod("setFilmId", Integer.class).invoke(entity, filmId);
        entity = entityClass.getMethod("setActorId", Integer.class).invoke(entity, actorId);
        return entityClass.getMethod("setNote", String.class).invoke(entity, note);
    }

    private static GenerateTable table(String tableName, List<GenerateColumn> all, List<GenerateColumn> keys, GenerateColumn... others) {
        GenerateTable table = new GenerateTable();
        table.setTableName(tableName);
        table.setType("TABLE");
        table.getColumnList().addAll(keys);
        table.getColumnList().addAll(List.of(others));
        for (GenerateColumn key : keys) {
            table.addPrimaryKey(key);
            key.getColumnInTableOrCreate(tableName).setPk(true);
        }
        return table;
    }

    /** A column of one table; a column of the same name and type in several tables is shared. */
    private static GenerateColumn column(List<GenerateColumn> all, String tableName, String columnName, Class<?> fieldClass, String nullable) {
        GenerateColumn column = all.stream()
                .filter(c -> c.getColumnName().equals(columnName) && c.getFieldClass().equals(fieldClass))
                .findFirst()
                .orElseGet(() -> {
                    GenerateColumn created = new GenerateColumn();
                    created.setColumnName(columnName);
                    created.setFieldClass(fieldClass);
                    String interfaceName = GenerateFormatter.toCamelCase(columnName);
                    created.setFieldName(GenerateFormatter.decapitalize(interfaceName));
                    created.setInterfaceName(interfaceName);
                    created.setPackage(BASE_PACKAGE + ".column");
                    all.add(created);
                    return created;
                });
        column.addTableUsage(tableName, "VARCHAR");
        column.getColumnInTableOrCreate(tableName).setColumnSize(10).setNullable(nullable);
        return column;
    }

    private static Path generate(List<GenerateColumn> all, GenerateTable... tables) throws Exception {
        Path outDir = Files.createTempDirectory("daobab-gen-corner-test");
        Path packageDir = outDir.resolve(BASE_PACKAGE);
        ColumnAnalysator.compileNames(all);

        Writer writer = new Writer(TemplateLanguage.JAVA);
        for (GenerateTable table : tables) {
            writer.generateJavaTable(null, null, table, List.of(tables), BASE_PACKAGE, packageDir.toString(), true, false);
            if (table.getPrimaryKeys() != null && table.getPrimaryKeys().size() > 1) {
                writer.generateCompositeKey(TemplateLanguage.JAVA, table, packageDir.toString(), true);
            }
        }
        for (GenerateColumn column : all) {
            writer.generateJavaColumn(null, null, column, packageDir.toString(), true);
        }
        compile(outDir);
        return outDir;
    }

    private static URLClassLoader load(Path outDir) throws Exception {
        return new URLClassLoader(new URL[]{outDir.resolve("classes").toUri().toURL()}, Entity.class.getClassLoader());
    }

    private static void compile(Path sourcesRoot) throws Exception {
        List<Path> files;
        try (Stream<Path> walk = Files.walk(sourcesRoot)) {
            files = walk.filter(p -> p.toString().endsWith(".java")).collect(Collectors.toList());
        }
        Path classesDir = Files.createDirectories(sourcesRoot.resolve("classes"));
        String daobabClasses = Paths.get(Column.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();

        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager fileManager = compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8)) {
            List<String> options = List.of("-classpath", daobabClasses, "-d", classesDir.toString());
            boolean success = Boolean.TRUE.equals(compiler.getTask(null, fileManager, diagnostics, options, null,
                    fileManager.getJavaFileObjectsFromPaths(files)).call());
            String messages = diagnostics.getDiagnostics().stream()
                    .map(Diagnostic::toString)
                    .collect(Collectors.joining(System.lineSeparator()));
            assertTrue(success, "compilation of the generated sources failed: " + messages);
        }
    }
}
