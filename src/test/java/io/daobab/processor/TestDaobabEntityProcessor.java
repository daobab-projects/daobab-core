package io.daobab.processor;

import io.daobab.model.*;
import io.daobab.target.buffer.single.Entities;
import io.daobab.target.buffer.single.EntityList;
import io.daobab.target.database.MockDataBase;
import io.daobab.target.database.query.DataBaseQueryEntity;
import org.junit.jupiter.api.Test;

import javax.tools.*;
import java.io.IOException;
import java.lang.reflect.Method;
import java.lang.reflect.RecordComponent;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Compiles the entity definitions with the daobab annotation processor
 * and verifies the generated entities, using nothing but the JDK compiler API.
 */
class TestDaobabEntityProcessor {

    private static final String BOOK_DEFINITION = """
            package apttest;
            
            import io.daobab.annotation.DaobabColumn;
            import io.daobab.annotation.DaobabTable;
            import java.sql.Timestamp;
            
            @DaobabTable(tableName = "BOOK")
            public interface BookDef {
            
                @DaobabColumn(primaryKey = true)
                Integer bookId();
            
                @DaobabColumn(name = "TITLE", size = 256, notNull = true)
                String title();
            
                Timestamp printDate();
            
                int pages();
            }
            """;

    private static final String AUTHOR_DEFINITION = """
            package apttest;
            
            import io.daobab.annotation.DaobabColumn;
            import io.daobab.annotation.DaobabTable;
            
            @DaobabTable(tableName = "AUTHOR")
            public interface AuthorDef {
            
                @DaobabColumn(primaryKey = true)
                Integer authorId();
            
                String name();
            }
            """;

    private CompilationResult compile(List<String> fileNames, List<String> sources) throws IOException {
        Path workDir = Files.createTempDirectory("daobab-apt-test");
        Path srcDir = Files.createDirectories(workDir.resolve("src"));
        Path classesDir = Files.createDirectories(workDir.resolve("classes"));
        Path generatedDir = Files.createDirectories(workDir.resolve("generated"));

        List<Path> files = new ArrayList<>();
        for (int i = 0; i < fileNames.size(); i++) {
            Path file = srcDir.resolve(fileNames.get(i));
            Files.createDirectories(file.getParent());
            Files.writeString(file, sources.get(i), StandardCharsets.UTF_8);
            files.add(file);
        }

        String daobabClasses;
        try {
            daobabClasses = Paths.get(Entity.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
        } catch (Exception e) {
            throw new IllegalStateException("Cannot locate daobab classes", e);
        }

        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        DiagnosticCollector<JavaFileObject> diagnostics = new DiagnosticCollector<>();
        try (StandardJavaFileManager fileManager = compiler.getStandardFileManager(diagnostics, null, StandardCharsets.UTF_8)) {
            List<String> options = List.of(
                    "-classpath", daobabClasses,
                    "-d", classesDir.toString(),
                    "-s", generatedDir.toString(),
                    "-processor", DaobabEntityProcessor.class.getName());

            boolean success = Boolean.TRUE.equals(compiler.getTask(null, fileManager, diagnostics, options, null,
                    fileManager.getJavaFileObjectsFromPaths(files)).call());

            String messages = diagnostics.getDiagnostics().stream()
                    .map(Diagnostic::toString)
                    .collect(Collectors.joining(System.lineSeparator()));
            return new CompilationResult(success, classesDir, generatedDir, messages);
        }
    }

    /**
     * Column names the generated sources cannot use as they are get the generator's {@code Column} suffix: a
     * primary key {@code id()} used to clash with {@code PrimaryKey.getId()}, a {@code builder} record component
     * clashed with the DTO's static {@code builder()}, and a {@code Map} column interface shadowed {@code java.util.Map}. Quoted
     * identifiers (the usual way to map a reserved word) are escaped in the generated string literals.
     */
    @Test
    void reservedColumnNamesAndQuotedIdentifiersCompile() throws Exception {
        String definition = """
                package apttest;

                import io.daobab.annotation.DaobabColumn;
                import io.daobab.annotation.DaobabTable;

                @DaobabTable(tableName = "\\"ORDER\\"")
                public interface OrderDef {

                    @DaobabColumn(primaryKey = true)
                    Long id();

                    String builder();

                    String map();

                    @DaobabColumn(name = "\\"GROUP\\"")
                    String grp();
                }
                """;
        CompilationResult result = compile(List.of("apttest/OrderDef.java"), List.of(definition));

        assertTrue(result.success(), "compilation failed: " + result.diagnostics());
        assertTrue(Files.exists(result.sourcesDir().resolve("apttest/column/IdColumn.java")));
        assertTrue(Files.exists(result.sourcesDir().resolve("apttest/column/BuilderColumn.java")));
        assertTrue(Files.exists(result.sourcesDir().resolve("apttest/column/MapColumn.java")));

        try (URLClassLoader loader = new URLClassLoader(
                new URL[]{result.classesDir().toUri().toURL()}, Entity.class.getClassLoader())) {

            Class<?> orderClass = loader.loadClass("apttest.OrderEntity");
            assertEquals("\"ORDER\"", orderClass.getAnnotation(TableInformation.class).name());

            Object order = orderClass.getConstructor().newInstance();
            @SuppressWarnings({"rawtypes", "unchecked"})
            PrimaryKey pk = (PrimaryKey) ((PrimaryKey) order).setId(5L);
            assertEquals(5L, pk.getId());
            //the database column keeps its name, only the Java name changes
            assertEquals("ID", pk.colID().getColumnName());

            Column<?, ?, ?> group = (Column<?, ?, ?>) orderClass.getMethod("colGrp").invoke(order);
            assertEquals("\"GROUP\"", group.getColumnName());
        }
    }

    @Test
    void generatesWorkingEntity() throws Exception {
        CompilationResult result = compile(List.of("apttest/BookDef.java"), List.of(BOOK_DEFINITION));

        assertTrue(result.success(), "compilation failed: " + result.diagnostics());
        assertTrue(Files.exists(result.sourcesDir().resolve("apttest/BookEntity.java")));
        assertTrue(Files.exists(result.sourcesDir().resolve("apttest/Book.java")));
        assertTrue(Files.exists(result.sourcesDir().resolve("apttest/column/Title.java")));

        try (URLClassLoader loader = new URLClassLoader(
                new URL[]{result.classesDir().toUri().toURL()}, Entity.class.getClassLoader())) {

            Class<?> bookClass = loader.loadClass("apttest.BookEntity");
            Object book = bookClass.getConstructor().newInstance();

            //columns list: bookId, title, printDate, pages
            assertEquals(4, ((Entity) book).columns().size());

            //getter and setter delegate to the entity parameters map
            book = bookClass.getMethod("setTitle", String.class).invoke(book, "Dune");
            assertEquals("Dune", bookClass.getMethod("getTitle").invoke(book));

            //primitive definition method is boxed
            book = bookClass.getMethod("setPages", Integer.class).invoke(book, 412);
            assertEquals(412, bookClass.getMethod("getPages").invoke(book));

            //primary key support
            @SuppressWarnings({"rawtypes", "unchecked"})
            PrimaryKey pk = (PrimaryKey) book;
            pk = (PrimaryKey) pk.setId(7);
            assertEquals(7, pk.getId());

            //the generated entity works with the SQL generation end to end
            String sql = new MockDataBase().select((Entity) book).toSqlQuery();
            assertTrue(sql.contains("BOOK"), "unexpected sql: " + sql);
            assertTrue(sql.contains("BOOK_ID"), "unexpected sql: " + sql);
            assertTrue(sql.contains("PRINT_DATE"), "unexpected sql: " + sql);

            //the DTO round trip: entity -> dto -> entity (pk holds title, pages and the id)
            Class<?> dtoClass = loader.loadClass("apttest.Book");
            Object dto = bookClass.getMethod("toDto").invoke(pk);
            assertEquals(dtoClass, dto.getClass());
            assertEquals("Dune", dtoClass.getMethod("getTitle").invoke(dto));
            assertEquals(412, dtoClass.getMethod("getPages").invoke(dto));

            Object bookBack = bookClass.getMethod("fromDto", dtoClass).invoke(null, dto);
            assertEquals("Dune", bookClass.getMethod("getTitle").invoke(bookBack));
            assertEquals(7, bookClass.getMethod("getBookId").invoke(bookBack));

            //the DTO can also be built directly
            Object builder = dtoClass.getMethod("builder").invoke(null);
            builder.getClass().getMethod("title", String.class).invoke(builder, "Solaris");
            Object builtDto = builder.getClass().getMethod("build").invoke(builder);
            assertEquals("Solaris", dtoClass.getMethod("getTitle").invoke(builtDto));
        }
    }

    @Test
    void twoDefinitionsShareColumnInterface() throws Exception {
        String bookDef = BOOK_DEFINITION;
        String magazineDef = """
                package apttest;
                
                import io.daobab.annotation.DaobabTable;
                
                @DaobabTable
                public interface MagazineDef {
                    String title();
                    Integer issueNumber();
                }
                """;

        CompilationResult result = compile(
                List.of("apttest/BookDef.java", "apttest/MagazineDef.java"),
                List.of(bookDef, magazineDef));

        assertTrue(result.success(), "compilation failed: " + result.diagnostics());

        try (URLClassLoader loader = new URLClassLoader(
                new URL[]{result.classesDir().toUri().toURL()}, Entity.class.getClassLoader())) {

            Class<?> bookClass = loader.loadClass("apttest.BookEntity");
            Class<?> magazineClass = loader.loadClass("apttest.MagazineEntity");
            Class<?> titleColumn = loader.loadClass("apttest.column.Title");

            assertTrue(titleColumn.isAssignableFrom(bookClass));
            assertTrue(titleColumn.isAssignableFrom(magazineClass));
            //Magazine has no primary key column
            assertFalse(PrimaryKey.class.isAssignableFrom(magazineClass));
        }
    }

    @Test
    void generatesDatabaseTablesInterface() throws Exception {
        //@DaobabDataBase gathers the entities generated out of its table definitions into one interface
        String config = """
                package apttest;
                
                import io.daobab.annotation.DaobabDataBase;
                
                @DaobabDataBase(name = "Library", tables = {BookDef.class, AuthorDef.class})
                public interface LibraryConfig {
                }
                """;

        CompilationResult result = compile(
                List.of("apttest/BookDef.java", "apttest/AuthorDef.java", "apttest/LibraryConfig.java"),
                List.of(BOOK_DEFINITION, AUTHOR_DEFINITION, config));

        assertTrue(result.success(), "compilation failed: " + result.diagnostics());

        //the interface is named after the database with the 'Tables' suffix
        Path tablesSource = result.sourcesDir().resolve("apttest/LibraryTables.java");
        assertTrue(Files.exists(tablesSource), "no LibraryTables generated");

        String tables = Files.readString(tablesSource);
        assertTrue(tables.contains("extends QueryWhisperer"), "the tables interface must extend QueryWhisperer:\n" + tables);
        assertTrue(tables.contains("BookEntity tabBook = new BookEntity();"), "missing tabBook field:\n" + tables);
        assertTrue(tables.contains("AuthorEntity tabAuthor = new AuthorEntity();"), "missing tabAuthor field:\n" + tables);

        //each initialized field is documented with the table schema, above the field, like the generator
        assertTrue(tables.contains("Table <b>BOOK</b>:"), "missing BOOK doc header:\n" + tables);
        assertTrue(tables.contains("Table <b>AUTHOR</b>:"), "missing AUTHOR doc header:\n" + tables);
        assertTrue(tables.contains("<pre>"), "the doc must render a <pre> schema block:\n" + tables);
        assertTrue(tables.contains("BookId(PK)"), "the primary key column must be marked:\n" + tables);
        assertTrue(tables.contains("PRINT_DATE"), "the DB column name must be listed:\n" + tables);
        assertTrue(tables.contains("256"), "the column size must be listed:\n" + tables);
        assertTrue(tables.indexOf("Table <b>BOOK</b>") < tables.indexOf("tabBook"),
                "the doc must sit above the field:\n" + tables);

        try (URLClassLoader loader = new URLClassLoader(
                new URL[]{result.classesDir().toUri().toURL()}, Entity.class.getClassLoader())) {

            Class<?> tablesInterface = loader.loadClass("apttest.LibraryTables");
            assertTrue(tablesInterface.isInterface());

            //every field is initialized to a live entity instance ready for the queries
            Object book = tablesInterface.getField("tabBook").get(null);
            Object author = tablesInterface.getField("tabAuthor").get(null);
            assertEquals("apttest.BookEntity", book.getClass().getName());
            assertEquals("apttest.AuthorEntity", author.getClass().getName());
            assertTrue(book instanceof Entity);
            assertTrue(author instanceof Entity);
        }
    }

    @Test
    void databaseWithNonDaobabTableReferenceFails() throws Exception {
        //a table that is not a @DaobabTable definition is rejected
        String plainInterface = """
                package apttest;
                
                public interface NotATable {
                    String value();
                }
                """;
        String config = """
                package apttest;
                
                import io.daobab.annotation.DaobabDataBase;
                
                @DaobabDataBase(name = "Broken", tables = {NotATable.class})
                public interface BrokenConfig {
                }
                """;

        CompilationResult result = compile(
                List.of("apttest/NotATable.java", "apttest/BrokenConfig.java"),
                List.of(plainInterface, config));

        assertFalse(result.success());
        assertTrue(result.diagnostics().contains("not annotated with @DaobabTable"),
                "unexpected diagnostics: " + result.diagnostics());
    }

    @Test
    void generatesDatabaseFromPackageScan() throws Exception {
        //instead of listing the classes, a whole package is scanned for @DaobabTable definitions
        String bookDef = """
                package apttest.lib;
                
                import io.daobab.annotation.DaobabColumn;
                import io.daobab.annotation.DaobabTable;
                
                @DaobabTable(tableName = "BOOK")
                public interface BookDef {
                    @DaobabColumn(primaryKey = true)
                    Integer bookId();
                    String title();
                }
                """;
        String authorDef = """
                package apttest.lib;
                
                import io.daobab.annotation.DaobabColumn;
                import io.daobab.annotation.DaobabTable;
                
                @DaobabTable(tableName = "AUTHOR")
                public interface AuthorDef {
                    @DaobabColumn(primaryKey = true)
                    Integer authorId();
                    String name();
                }
                """;
        String config = """
                package apttest;
                
                import io.daobab.annotation.DaobabDataBase;
                
                @DaobabDataBase(name = "Library", tablesPackage = "apttest.lib")
                public interface LibraryConfig {
                }
                """;

        CompilationResult result = compile(
                List.of("apttest/lib/BookDef.java", "apttest/lib/AuthorDef.java", "apttest/LibraryConfig.java"),
                List.of(bookDef, authorDef, config));

        assertTrue(result.success(), "compilation failed: " + result.diagnostics());

        String tables = Files.readString(result.sourcesDir().resolve("apttest/LibraryTables.java"));

        //both definitions of the package are picked up, alphabetically (Author before Book)
        assertTrue(tables.contains("AuthorEntity tabAuthor = new AuthorEntity();"), tables);
        assertTrue(tables.contains("BookEntity tabBook = new BookEntity();"), tables);
        assertTrue(tables.indexOf("tabAuthor") < tables.indexOf("tabBook"), "package scan must be alphabetical:\n" + tables);
        //the entities live in the scanned package, so the interface (in apttest) imports them
        assertTrue(tables.contains("import apttest.lib.BookEntity;"), tables);
        assertTrue(tables.contains("import apttest.lib.AuthorEntity;"), tables);

        try (URLClassLoader loader = new URLClassLoader(
                new URL[]{result.classesDir().toUri().toURL()}, Entity.class.getClassLoader())) {

            Class<?> tablesInterface = loader.loadClass("apttest.LibraryTables");
            Object book = tablesInterface.getField("tabBook").get(null);
            assertEquals("apttest.lib.BookEntity", book.getClass().getName());
            assertTrue(book instanceof Entity);
        }
    }

    @Test
    void databaseWithEmptyPackageScanFails() throws Exception {
        //a package that holds no @DaobabTable definition is reported instead of silently generating nothing
        String config = """
                package apttest;
                
                import io.daobab.annotation.DaobabDataBase;
                
                @DaobabDataBase(name = "Empty", tablesPackage = "apttest.nothing")
                public interface EmptyConfig {
                }
                """;

        CompilationResult result = compile(List.of("apttest/EmptyConfig.java"), List.of(config));

        assertFalse(result.success());
        assertTrue(result.diagnostics().contains("holds no @DaobabTable"),
                "unexpected diagnostics: " + result.diagnostics());
    }

    @Test
    void databaseDefaultsToCurrentPackageAndLogsIt() throws Exception {
        //neither tables nor tablesPackage: the annotated element's own package is scanned, and it is logged
        String config = """
                package apttest;
                
                import io.daobab.annotation.DaobabDataBase;
                
                @DaobabDataBase(name = "Library")
                public interface LibraryConfig {
                }
                """;

        CompilationResult result = compile(
                List.of("apttest/BookDef.java", "apttest/AuthorDef.java", "apttest/LibraryConfig.java"),
                List.of(BOOK_DEFINITION, AUTHOR_DEFINITION, config));

        assertTrue(result.success(), "compilation failed: " + result.diagnostics());

        //the implicit default is recorded in the compiler notes
        assertTrue(result.diagnostics().contains("defaulting to the current package"),
                "expected a note about the default package: " + result.diagnostics());

        //both @DaobabTable definitions of the package are picked up
        String tables = Files.readString(result.sourcesDir().resolve("apttest/LibraryTables.java"));
        assertTrue(tables.contains("BookEntity tabBook = new BookEntity();"), tables);
        assertTrue(tables.contains("AuthorEntity tabAuthor = new AuthorEntity();"), tables);
    }

    private static Method titleGetter(Class<?> entity) {
        return Arrays.stream(entity.getMethods())
                .filter(m -> m.getName().startsWith("getTitle") && m.getParameterCount() == 0)
                .findFirst()
                .orElseThrow(() -> new AssertionError("no title getter on " + entity.getName()));
    }

    @Test
    void columnInterfaceDocumentsEveryUsingTable() throws Exception {
        //Book.title (VARCHAR 256) and Magazine.title (no size) share the Title column interface
        String magazineDef = """
                package apttest;
                
                import io.daobab.annotation.DaobabTable;
                
                @DaobabTable
                public interface MagazineDef {
                    String title();
                }
                """;

        CompilationResult result = compile(
                List.of("apttest/BookDef.java", "apttest/MagazineDef.java"),
                List.of(BOOK_DEFINITION, magazineDef));

        assertTrue(result.success(), "compilation failed: " + result.diagnostics());

        String title = Files.readString(result.sourcesDir().resolve("apttest/column/Title.java"));

        //the doc table sits above the col...() method
        int tableDoc = title.indexOf("<table>");
        int colMethod = title.indexOf("default Column");
        assertTrue(tableDoc >= 0, "no documentation table in:\n" + title);
        assertTrue(tableDoc < colMethod, "the documentation table must sit above colTitle()");

        //every table using the column is listed, with its size
        assertTrue(title.contains("<td>BOOK</td>"), "missing BOOK row in:\n" + title);
        assertTrue(title.contains("<td>MAGAZINE</td>"), "missing MAGAZINE row in:\n" + title);
        assertTrue(title.contains("<td>256</td>"), "missing BOOK size in:\n" + title);
    }

    @Test
    void conflictingColumnTypeIsDisambiguated() throws Exception {
        //Book.title is String, Magazine.title is Integer: instead of failing, the processor
        //disambiguates the colliding column with a type suffix, just like the generator.
        String magazineDef = """
                package apttest;

                import io.daobab.annotation.DaobabTable;
                
                @DaobabTable
                public interface MagazineDef {
                    Integer title();
                }
                """;

        CompilationResult result = compile(
                List.of("apttest/BookDef.java", "apttest/MagazineDef.java"),
                List.of(BOOK_DEFINITION, magazineDef));

        assertTrue(result.success(), "compilation should disambiguate, not fail: " + result.diagnostics());

        try (URLClassLoader loader = new URLClassLoader(
                new URL[]{result.classesDir().toUri().toURL()}, Entity.class.getClassLoader())) {

            Class<?> bookClass = loader.loadClass("apttest.BookEntity");
            Class<?> magazineClass = loader.loadClass("apttest.MagazineEntity");

            //the processing order decides which entity keeps the plain 'Title' interface and which
            //one gets the type-qualified variant, so assert on the resolved accessors, not on the names
            Method bookTitle = titleGetter(bookClass);
            Method magazineTitle = titleGetter(magazineClass);

            assertEquals(String.class, bookTitle.getReturnType());
            assertEquals(Integer.class, magazineTitle.getReturnType());
            //the two columns resolved to two distinct interfaces/accessors, no conflict
            assertNotEquals(bookTitle.getName(), magazineTitle.getName());
        }
    }

    @Test
    void compositePrimaryKeyGeneratesKeyInterface() throws Exception {
        //two primary key columns: a composite key interface is generated next to the entity,
        //grouping the key columns - the same shape the generator emits for a composite key
        String definition = """
                package apttest;

                import io.daobab.annotation.DaobabColumn;
                import io.daobab.annotation.DaobabTable;
                
                @DaobabTable(tableName = "ORDER_LINE")
                public interface OrderLineDef {
                    @DaobabColumn(primaryKey = true)
                    Integer orderId();

                    @DaobabColumn(primaryKey = true)
                    Integer lineNumber();
                
                    String product();
                }
                """;

        CompilationResult result = compile(List.of("apttest/OrderLineDef.java"), List.of(definition));

        assertTrue(result.success(), "compilation failed: " + result.diagnostics());
        Path keySource = result.sourcesDir().resolve("apttest/OrderLineKey.java");
        assertTrue(Files.exists(keySource), "no composite key interface generated");

        String key = Files.readString(keySource);
        assertTrue(key.contains("public interface OrderLineKey<E extends Entity & OrderId<E> & LineNumber<E>>"), key);
        assertTrue(key.contains("Composite<E>"), key);
        assertTrue(key.contains("default CompositeColumns<OrderLineKey<E>> compositeOrderLineKey()"), key);

        try (URLClassLoader loader = new URLClassLoader(
                new URL[]{result.classesDir().toUri().toURL()}, Entity.class.getClassLoader())) {

            Class<?> entityClass = loader.loadClass("apttest.OrderLineEntity");
            Class<?> keyInterface = loader.loadClass("apttest.OrderLineKey");

            //the entity carries the composite key the way the generator wires it
            assertTrue(PrimaryCompositeKey.class.isAssignableFrom(entityClass));
            assertTrue(Composite.class.isAssignableFrom(keyInterface));
            assertTrue(keyInterface.isAssignableFrom(entityClass));
            assertFalse(PrimaryKey.class.isAssignableFrom(entityClass));

            Object line = entityClass.getConstructor().newInstance();
            line = entityClass.getMethod("setOrderId", Integer.class).invoke(line, 7);
            line = entityClass.getMethod("setLineNumber", Integer.class).invoke(line, 2);
            line = entityClass.getMethod("setProduct", String.class).invoke(line, "daobab");

            //colCompositeId() groups both key columns, in the declaration order
            CompositeColumns<?> compositeId = (CompositeColumns<?>) entityClass.getMethod("colCompositeId").invoke(line);
            assertEquals(2, compositeId.size());
            assertEquals("ORDER_ID", compositeId.get(0).getColumn().getColumnName());
            assertEquals("LINE_NUMBER", compositeId.get(1).getColumn().getColumnName());

            //entity equality follows the whole composite key
            Object sameKey = entityClass.getConstructor().newInstance();
            sameKey = entityClass.getMethod("setOrderId", Integer.class).invoke(sameKey, 7);
            sameKey = entityClass.getMethod("setLineNumber", Integer.class).invoke(sameKey, 2);
            assertEquals(line, sameKey);
            Object otherKey = entityClass.getMethod("setLineNumber", Integer.class).invoke(sameKey, 3);
            assertNotEquals(line, otherKey);

            //the entity works with the SQL generation end to end
            String sql = new MockDataBase().select((Entity) line).toSqlQuery();
            assertTrue(sql.contains("ORDER_LINE"), "unexpected sql: " + sql);
            assertTrue(sql.contains("LINE_NUMBER"), "unexpected sql: " + sql);

            //the DTO of a composite key table bases its equality on all the fields, like the generator
            Class<?> dtoClass = loader.loadClass("apttest.OrderLine");
            Object dto = entityClass.getMethod("toDto").invoke(line);
            Object builder = dtoClass.getMethod("builder").invoke(null);
            builder.getClass().getMethod("orderId", Integer.class).invoke(builder, 7);
            builder.getClass().getMethod("lineNumber", Integer.class).invoke(builder, 2);
            builder.getClass().getMethod("product", String.class).invoke(builder, "daobab");
            assertEquals(dto, builder.getClass().getMethod("build").invoke(builder));
        }
    }

    @Test
    void definitionWithoutSuffixRequiresExplicitDtoName() throws Exception {
        String definition = """
                package apttest;

                import io.daobab.annotation.DaobabTable;

                @DaobabTable
                public interface Book {
                    String title();
                }
                """;

        //the generated DTO would collide with the definition itself
        CompilationResult result = compile(List.of("apttest/Book.java"), List.of(definition));

        assertFalse(result.success());
        assertTrue(result.diagnostics().contains("collide"), "unexpected diagnostics: " + result.diagnostics());

        //the same definition compiles once the DTO name is explicit
        String fixed = definition.replace("@DaobabTable", "@DaobabTable(dtoName = \"BookDto\")");
        CompilationResult fixedResult = compile(List.of("apttest/Book.java"), List.of(fixed));

        assertTrue(fixedResult.success(), "compilation failed: " + fixedResult.diagnostics());
        assertTrue(Files.exists(fixedResult.classesDir().resolve("apttest/BookEntity.class")));
        assertTrue(Files.exists(fixedResult.classesDir().resolve("apttest/BookDto.class")));

        //and also when the DTO generation is disabled
        String noDto = definition.replace("@DaobabTable", "@DaobabTable(generateDto = false)");
        CompilationResult noDtoResult = compile(List.of("apttest/Book.java"), List.of(noDto));

        assertTrue(noDtoResult.success(), "compilation failed: " + noDtoResult.diagnostics());
        assertTrue(Files.exists(noDtoResult.classesDir().resolve("apttest/BookEntity.class")));
        //no DTO source is generated
        assertFalse(Files.exists(noDtoResult.sourcesDir().resolve("apttest/Book.java")));
    }

    /**
     * A converter with the required no-argument constructor, converting an {@code Integer} column.
     */
    private static final String INT_CONVERTER = """
            package apttest;
            
            import io.daobab.target.database.converter.type.TypeConverterIntegerBased;
            
            public class DoublingIntConverter extends TypeConverterIntegerBased<Integer> {
                @Override
                public Integer convertReadingTarget(Integer from) {
                    return from;
                }
                @Override
                public String convertWritingTarget(Integer to) {
                    return to == null ? null : String.valueOf(to);
                }
            }
            """;

    @Test
    void columnConverterIsWiredIntoTheColumn() throws Exception {
        //a column declaring a typeConverterClass gets its converter pinned to the Column,
        //so DatabaseConverterManager reads it back from getColumnTypeConverter()
        String priceDef = """
                package apttest;
                
                import io.daobab.annotation.DaobabColumn;
                import io.daobab.annotation.DaobabTable;
                
                @DaobabTable(tableName = "PRICE")
                public interface PriceDef {
                    @DaobabColumn(primaryKey = true)
                    Integer priceId();
                
                    @DaobabColumn(typeConverterClass = DoublingIntConverter.class)
                    Integer amount();
                }
                """;

        CompilationResult result = compile(
                List.of("apttest/DoublingIntConverter.java", "apttest/PriceDef.java"),
                List.of(INT_CONVERTER, priceDef));

        assertTrue(result.success(), "compilation failed: " + result.diagnostics());

        //the generated column interface wires the converter through the converter-aware factory
        String amount = Files.readString(result.sourcesDir().resolve("apttest/column/Amount.java"));
        assertTrue(amount.contains("getColumnWithConverter"), "the col() must wire the converter:\n" + amount);
        assertTrue(amount.contains("apttest.DoublingIntConverter.class"), "the converter class must be referenced:\n" + amount);

        try (URLClassLoader loader = new URLClassLoader(
                new URL[]{result.classesDir().toUri().toURL()}, Entity.class.getClassLoader())) {

            Class<?> entityClass = loader.loadClass("apttest.PriceEntity");
            Class<?> converterClass = loader.loadClass("apttest.DoublingIntConverter");
            Object price = entityClass.getConstructor().newInstance();

            //the converter is reachable off the column, exactly where DatabaseConverterManager looks
            Column<?, ?, ?> amountColumn = (Column<?, ?, ?>) entityClass.getMethod("colAmount").invoke(price);
            assertEquals(converterClass, amountColumn.getColumnTypeConverter());

            //a plain column keeps the automatic resolution (null converter)
            Column<?, ?, ?> idColumn = (Column<?, ?, ?>) entityClass.getMethod("colPriceId").invoke(price);
            assertNull(idColumn.getColumnTypeConverter());
        }
    }

    @Test
    void columnConverterTypeMismatchFailsCompilation() throws Exception {
        //an Integer converter on a String column: the converter's column type does not match the field
        String priceDef = """
                package apttest;
                
                import io.daobab.annotation.DaobabColumn;
                import io.daobab.annotation.DaobabTable;
                
                @DaobabTable(tableName = "PRICE")
                public interface PriceDef {
                    @DaobabColumn(primaryKey = true)
                    Integer priceId();
                
                    @DaobabColumn(typeConverterClass = DoublingIntConverter.class)
                    String label();
                }
                """;

        CompilationResult result = compile(
                List.of("apttest/DoublingIntConverter.java", "apttest/PriceDef.java"),
                List.of(INT_CONVERTER, priceDef));

        assertFalse(result.success());
        assertTrue(result.diagnostics().contains("must match the annotated field type"),
                "unexpected diagnostics: " + result.diagnostics());
    }

    @Test
    void generatedDtoIsARecordReadableWithReadRecord() throws Exception {
        CompilationResult result = compile(List.of("apttest/BookDef.java"), List.of(BOOK_DEFINITION));
        assertTrue(result.success(), "compilation failed: " + result.diagnostics());

        try (URLClassLoader loader = new URLClassLoader(
                new URL[]{result.classesDir().toUri().toURL()}, Entity.class.getClassLoader())) {

            Class<?> bookClass = loader.loadClass("apttest.BookEntity");
            Class<?> dtoClass = loader.loadClass("apttest.Book");

            //the generated DTO is a record, and its components mirror the entity columns in order
            assertTrue(dtoClass.isRecord(), "the generated DTO must be a record");
            assertEquals(List.of("bookId", "title", "printDate", "pages"),
                    Arrays.stream(dtoClass.getRecordComponents()).map(RecordComponent::getName).toList());

            //a row read as an entity maps straight into the DTO record via readRecordList
            //(the map-backed entity is immutable, so each setter returns the entity to keep using)
            Entity tmp = (Entity) bookClass.getConstructor().newInstance();
            tmp = (Entity) bookClass.getMethod("setBookId", Integer.class).invoke(tmp, 7);
            tmp = (Entity) bookClass.getMethod("setTitle", String.class).invoke(tmp, "Dune");
            tmp = (Entity) bookClass.getMethod("setPages", Integer.class).invoke(tmp, 412);
            final Entity book = tmp;

            MockDataBase target = new MockDataBase() {
                @SuppressWarnings({"unchecked", "rawtypes"})
                @Override
                public <E extends Entity> Entities<E> readEntityList(DataBaseQueryEntity<E> query) {
                    return (Entities<E>) new EntityList<>(List.of(book), book);
                }
            };

            @SuppressWarnings({"unchecked", "rawtypes"})
            DataBaseQueryEntity<Entity> query = target.select(book);
            @SuppressWarnings({"unchecked", "rawtypes"})
            List<?> records = target.readRecordList(query, (Class) dtoClass);

            assertEquals(1, records.size());
            Object dto = records.get(0);
            assertEquals(dtoClass, dto.getClass());
            assertEquals(7, dtoClass.getMethod("getBookId").invoke(dto));
            assertEquals("Dune", dtoClass.getMethod("getTitle").invoke(dto));
            assertEquals(412, dtoClass.getMethod("getPages").invoke(dto));

            //the builder and the canonical constructor agree
            Object built = dtoClass.getMethod("builder").invoke(null);
            built.getClass().getMethod("bookId", Integer.class).invoke(built, 7);
            Object builtDto = built.getClass().getMethod("build").invoke(built);
            assertEquals(dto, builtDto); //DTO equality is on the primary key
        }
    }

    /**
     * A collection column used to compile and then fail at runtime, the column being created without its element
     * type ("Collections, Arrays and Optionals have to provide innerTypeClass").
     */
    @Test
    void aCollectionColumnIsCreatedWithItsElementType() throws Exception {
        String definition = """
                package apttest;

                import io.daobab.annotation.DaobabColumn;
                import io.daobab.annotation.DaobabTable;
                import java.util.List;

                @DaobabTable(tableName = "POST")
                public interface PostDef {

                    @DaobabColumn(primaryKey = true)
                    Integer postId();

                    List<String> tags();
                }
                """;
        CompilationResult result = compile(List.of("apttest/PostDef.java"), List.of(definition));
        assertTrue(result.success(), "compilation failed: " + result.diagnostics());

        try (URLClassLoader loader = new URLClassLoader(
                new URL[]{result.classesDir().toUri().toURL()}, Entity.class.getClassLoader())) {

            Object post = loader.loadClass("apttest.PostEntity").getConstructor().newInstance();
            Column<?, ?, ?> tags = (Column<?, ?, ?>) post.getClass().getMethod("colTags").invoke(post);
            assertEquals(List.class, tags.getFieldClass());
            assertEquals(2, ((Table<?>) post).columns().size());
        }
    }

    @Test
    void aCollectionColumnWithoutAnElementTypeFailsCompilation() throws Exception {
        String definition = """
                package apttest;

                import io.daobab.annotation.DaobabColumn;
                import io.daobab.annotation.DaobabTable;
                import java.util.List;

                @DaobabTable(tableName = "POST")
                public interface PostDef {

                    @DaobabColumn(primaryKey = true)
                    Integer postId();

                    List<?> tags();
                }
                """;
        CompilationResult result = compile(List.of("apttest/PostDef.java"), List.of(definition));

        assertFalse(result.success());
        assertTrue(result.diagnostics().contains("has to declare a concrete element type"),
                "unexpected diagnostics: " + result.diagnostics());
    }

    /**
     * The columns of a super interface (here a shared audit base) used to be left out without a word.
     */
    @Test
    void inheritedColumnsArePartOfTheEntity() throws Exception {
        String audit = """
                package apttest;

                import java.sql.Timestamp;

                public interface AuditDef {

                    Timestamp createdAt();
                }
                """;
        String invoice = """
                package apttest;

                import io.daobab.annotation.DaobabColumn;
                import io.daobab.annotation.DaobabTable;

                @DaobabTable(tableName = "INVOICE")
                public interface InvoiceDef extends AuditDef {

                    @DaobabColumn(primaryKey = true)
                    Integer invoiceId();
                }
                """;
        CompilationResult result = compile(List.of("apttest/AuditDef.java", "apttest/InvoiceDef.java"), List.of(audit, invoice));
        assertTrue(result.success(), "compilation failed: " + result.diagnostics());

        try (URLClassLoader loader = new URLClassLoader(
                new URL[]{result.classesDir().toUri().toURL()}, Entity.class.getClassLoader())) {

            Class<?> invoiceClass = loader.loadClass("apttest.InvoiceEntity");
            Object entity = invoiceClass.getConstructor().newInstance();
            Column<?, ?, ?> createdAt = (Column<?, ?, ?>) invoiceClass.getMethod("colCreatedAt").invoke(entity);
            assertEquals("CREATED_AT", createdAt.getColumnName());

            //the inherited columns come first, in the DTO as well
            assertEquals(List.of("createdAt", "invoiceId"),
                    Arrays.stream(loader.loadClass("apttest.Invoice").getRecordComponents()).map(RecordComponent::getName).toList());
        }
    }

    /**
     * An existing column interface is reused as it is, so a converter declared on the column cannot be wired in:
     * that is now reported instead of being dropped silently, and a second definition declaring the same converter
     * is no longer told the shared column was "generated with none".
     */
    @Test
    void aConverterOnAReusedExistingColumnIsReported() throws Exception {
        String existingColumn = """
                package apttest.column;

                import io.daobab.creation.DaobabCache;
                import io.daobab.model.*;

                public interface Amount<E extends Entity> extends RelatedTo<E>, MapHandler<E> {

                    default Integer getAmount() {
                        return readParam("Amount");
                    }

                    default E setAmount(Integer val) {
                        return storeParam("Amount", val);
                    }

                    @SuppressWarnings({"rawtypes", "unchecked"})
                    default Column<E, Integer, Amount> colAmount() {
                        return DaobabCache.getColumn("Amount", "AMOUNT", (Table<?>) this, Integer.class);
                    }
                }
                """;
        String priceDef = """
                package apttest;

                import io.daobab.annotation.DaobabColumn;
                import io.daobab.annotation.DaobabTable;

                @DaobabTable(tableName = "PRICE")
                public interface PriceDef {
                    @DaobabColumn(primaryKey = true)
                    Integer priceId();

                    @DaobabColumn(typeConverterClass = DoublingIntConverter.class)
                    Integer amount();
                }
                """;
        String taxDef = priceDef.replace("PRICE", "TAX").replace("PriceDef", "TaxDef").replace("priceId", "taxId");

        CompilationResult result = compile(
                List.of("apttest/column/Amount.java", "apttest/DoublingIntConverter.java", "apttest/PriceDef.java", "apttest/TaxDef.java"),
                List.of(existingColumn, INT_CONVERTER, priceDef, taxDef));

        assertTrue(result.success(), "compilation failed: " + result.diagnostics());
        assertTrue(result.diagnostics().contains("reuses the existing interface apttest.column.Amount"),
                "expected a warning: " + result.diagnostics());
        assertFalse(result.diagnostics().contains("generated with none"), result.diagnostics());
    }

    /**
     * Two entities of the same simple name used to give a Tables interface with an ambiguous import and a duplicate
     * field, which did not compile; now the clash is reported on the annotation.
     */
    @Test
    void aDatabaseGatheringTwoEntitiesNamedAlikeFails() throws Exception {
        String first = BOOK_DEFINITION.replace("package apttest;", "package apttest.a;");
        String second = BOOK_DEFINITION.replace("package apttest;", "package apttest.b;");
        String config = """
                package apttest;

                import io.daobab.annotation.DaobabDataBase;

                @DaobabDataBase(name = "Library", tables = {apttest.a.BookDef.class, apttest.b.BookDef.class})
                public interface LibraryConfig {
                }
                """;

        CompilationResult result = compile(
                List.of("apttest/a/BookDef.java", "apttest/b/BookDef.java", "apttest/LibraryConfig.java"),
                List.of(first, second, config));

        assertFalse(result.success());
        assertTrue(result.diagnostics().contains("gathers two entities named alike"),
                "unexpected diagnostics: " + result.diagnostics());
    }

    /**
     * A DTO named like a type its entity uses unqualified ({@code Map} of the entity's constructor) stays fully
     * qualified in the entity, as in the generator; a record comparing a {@code byte[]} component by reference made
     * two DTOs of the same row unequal.
     */
    @Test
    void aDtoNamedMapCompilesAndAnArrayIsComparedByContent() throws Exception {
        String definition = """
                package apttest;

                import io.daobab.annotation.DaobabTable;

                @DaobabTable(tableName = "MAP", dtoPackage = "apttest.dto")
                public interface MapDef {

                    String label();

                    byte[] payload();
                }
                """;
        CompilationResult result = compile(List.of("apttest/MapDef.java"), List.of(definition));
        assertTrue(result.success(), "compilation failed: " + result.diagnostics());

        try (URLClassLoader loader = new URLClassLoader(
                new URL[]{result.classesDir().toUri().toURL()}, Entity.class.getClassLoader())) {

            Class<?> dtoClass = loader.loadClass("apttest.dto.Map");
            Object first = dtoClass.getConstructors()[0].newInstance("a", new byte[]{1, 2});
            Object second = dtoClass.getConstructors()[0].newInstance("a", new byte[]{1, 2});
            assertEquals(first, second);
            assertEquals(first.hashCode(), second.hashCode());
            assertNotEquals(first, dtoClass.getConstructors()[0].newInstance("a", new byte[]{1, 3}));
        }
    }

    private record CompilationResult(boolean success, Path classesDir, Path sourcesDir, String diagnostics) {
    }
}
