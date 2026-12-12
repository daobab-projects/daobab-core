# CLAUDE.md — daobab-core

Guidance for Claude Code when working in this repository.

## What this project is

**Daobab** (`io.daobab:daobab-core`, http://www.daobab.io) is a **Java ORM** that lets you build SQL as
fully object-oriented Java code. The same query API runs against several *targets*:

- a **database** (JDBC),
- in-memory **collections**,
- **buffers**,
- **remotely**.

Query style (object-oriented, no strings):

```java
db.select(tabCustomer)
  .

where(and()
      .

equal(tabCustomer.colActive(), true)
        .

equal(tabCustomer.colLastName(), "WILSON"))
        .

orderAscBy(tabCustomer.colLastName())
        .

findMany();
```

- **Java 21**, Maven, Apache License 2.0. Single author: Klaudiusz Wojtkowiak (Elephant Software).
- Current working branch: `1.8.3-preview` (pom version `1.8.3`). Main branch: `main`.

## Core domain model (`io.daobab.model`)

- An **entity** is a class extending `Table<E>` (or `DtoTable<E, D>` when it has a DTO), annotated
  `@TableInformation(name = "...")`.
- Each **column** is a shared **interface** with `default` getter/setter/`col<Name>()` methods
  (`get<Name>()`, `set<Name>()`, `col<Name>()`). Entities `implements` the column interfaces they use,
  so the SAME column (same name + type) is one interface reused across many tables — that is the central
  Daobab idea. A `Column<E, F, C>` is the typed column handle; `PrimaryKey<E, F, C>` adds `getId()`/`colID()`.
- `DtoTable<E, D>` connects an entity to an immutable DTO via `toDto()` / `fromDto(dto)`.

## The generator + annotation processor (recent focus area)

Two independent ways to produce entities from a database schema. **They must stay behaviourally aligned.**

### 1. Runtime generator — `io.daobab.generator.*`

Reads JDBC metadata and writes Java/Kotlin/TypeScript sources directly.

- `DaobabGenerator` — entry point; `getUniqueColumn()` **deduplicates columns by name + Java type**
  (same name+type → one shared column; same name, different type → separate columns).
- `ColumnAnalysator.compileNames()` — resolves final field names; on a **name clash with different types**
  it disambiguates: `Name` → `NameTypeString` / `NameTypeInteger` (`byte[]` → `NameTypeByteArray`), then a
  numeric counter for any residual collisions.
- `GenerateColumn` — per-column model; `getTableTypeDescription()` renders the **HTML Javadoc table**
  (Table / Type / Size / Nullable) placed above `col<Name>()`.
- `GenerateDefinition` — "definitions-only" mode: emits annotated `XxxDef` interfaces (input for the processor).
- `Writer` + `generator/template/{JavaTemplates,KotlinTemplates,TypeScriptTemplates}` — templating via
  `Replacer` and `GenKeys` placeholders (e.g. `TABLES_AND_TYPE`, `COLUMN_METHODS`).

### 2. Annotation processor — `io.daobab.processor.DaobabEntityProcessor`

Pure JDK annotation-processing API (no third-party libs). Turns `@DaobabTable` definition interfaces into
entity + column interfaces + DTO **at compile time**. Registered via
`META-INF/services/javax.annotation.processing.Processor`.

- `process()` runs in **two phases**: `prepare()` (validate each definition → `EntityContext`), then a
  usage-collection pass building `columnUsage` (key `columnPackage|baseFieldName|fieldType`), then
  `writeSources()` (`ensureColumnInterface` → `writeDto` → `writeEntity`).
- `ensureColumnInterface()` mirrors the generator's disambiguation: on a type clash it appends
  `typeSuffix` (`Integer`→`TypeInteger`, `byte[]`→`TypeByteArray`) instead of failing. Difference vs the
  generator: the **first** occurrence keeps the plain name; only later ones get the suffix. `process()` walks the
  definitions sorted by their fully qualified name (`sortedByName`), so which one keeps the plain name is stable
  across builds (`RoundEnvironment` itself hands elements over in an unspecified order).
- `columnDoc()` renders the same HTML Javadoc table above `col<Name>()`, listing every table using the
  column (Table / Java Type / Size / Not-null). It's keyed by base name so shared interfaces list all tables.
  Caveat: usage is collected per compilation round.

### `@DaobabColumn(typeConverterClass = ...)` — a per-column type converter (processor-only)

`@DaobabColumn` takes an optional `typeConverterClass` (a `Class<? extends DatabaseTypeConverter>`, default the
raw `DatabaseTypeConverter` interface as a "none" sentinel). When set, the generated column interface's
`col<Name>()` calls `DaobabCache.getColumnWithConverter(...)` instead of `getColumn(...)`, passing the converter
class; that factory (→ `ColumnCreator.createColumn(..., converterClass)`) returns a `Column` overriding
`getColumnTypeConverter()`, which is exactly where `DatabaseConverterManager.getConverter()` looks first. So the
annotation is the compile-time equivalent of hand-overriding `Column.getColumnTypeConverter()`.

- **Validation** (`validateConverter` / `converterColumnType`): the converter's column type — the `T` of
  `DatabaseTypeConverter<F, T>`, resolved by walking `directSupertypes` (so an intermediate base like
  `TypeConverterIntegerBased<T>` is followed to `DatabaseTypeConverter<Integer, T>`) — must equal the annotated
  method's (boxed) return type, else compilation fails. An unresolvable `T` (bound to a type variable) is skipped.
- **Shared interfaces**: a column interface is shared by name+type, and it carries **one** converter
  (`generatedColumnConverters`); two definitions reusing the same interface with different converters is an error.
- **Read via `MirroredTypeException`** (single type), the counterpart of `tableMirrors()`'s `MirroredTypesException`.
- **Generator parity note**: this is processor-only — the runtime generator reverse-engineers JDBC metadata, which
  carries no converter info, so `GenerateDefinition` never emits `typeConverterClass` and the column templates are
  unchanged. The wiring (`DaobabCache.getColumnWithConverter`, `ColumnCreator.createColumn` overload) lives in core.

### `@DaobabDataBase` — the database interface (same processor)

`io.daobab.annotation.DaobabDataBase` (source retention, `@Target(TYPE)`) gathers a set of `@DaobabTable`
definitions into one **`Tables` interface** — the compile-time counterpart of the hand-written
`io.daobab.target.database.meta.MetaDataTables` and of the `Tables` interface the generator emits from JDBC
metadata (`GenerateTarget`). Attributes: `name()` (→ interface named `name + "Tables"`), `tables()`
(`Class<?>[]` of the `@DaobabTable` definition interfaces, optional), `tablesPackage()` (scan a whole package,
optional), `targetPackage()` (default: the annotated element's package). When **neither** `tables` nor
`tablesPackage` is set, the annotated element's own package is scanned by default and a `NOTE` is logged
(`note()` → `Diagnostic.Kind.NOTE`) — handy when the config sits next to its definitions.

- The **same** `DaobabEntityProcessor` handles it (added to `getSupportedAnnotationTypes()`). After the entity
  pass, `process()` calls `writeTablesInterface()` for each `@DaobabDataBase` element, passing a
  `Map<package, List<definition>>` index of the round's `@DaobabTable` elements it built in the first loop.
- `tables()` is read via **`MirroredTypesException`** (`tableMirrors()`) — the referenced defs are being
  compiled, so they aren't available as `Class` objects. Each must be an interface annotated `@DaobabTable`,
  else compilation fails.
- `tablesPackage()` (or the current-package default) picks up every `@DaobabTable` interface of that package
  **from the round index** (not from the classpath — source-retention means only same-compilation defs are
  visible), added after the explicit `tables()` and **sorted alphabetically** for a stable output; duplicates
  across the sources are deduplicated by FQN (`definitionsInPackage()` + `addNew()`). An **explicit** empty
  `tablesPackage` is an error; the current-package default finding nothing is also an error (distinct message).
- Emitted interface `extends QueryWhisperer` (generator parity) with one field per entity:
  `BookEntity tabBook = new BookEntity();`. Field name is `tab` + entity name **stripped of the `Entity`
  suffix** (`tabBook`, matching the `tabCustomer` ergonomics and `SakilaTables`/`MetaDataTables`).
- Each field is preceded by a **Javadoc `<pre>` schema table** (`tableDoc()`): Name (with `(PK)`) / Type /
  Size / DBName, columns sorted by field name and aligned with the generator's `pad()` rule — the same doc
  the generator's `TableDescriptionGenerator` renders above its `tab...` fields, minus DBType and remarks
  (a definition carries neither).
- `resolveEntityRef()` (shared with `prepare()`) computes each entity's package + name, so the field
  types and the entity generation always agree on where an entity lands.
- Constraint of the source retention: the referenced defs must be compiled **in the same compilation** as
  the `@DaobabDataBase` element (`@DaobabTable` is invisible on already-compiled classes).

### DTO generation (both paths)

Entities get an `Entity` suffix and extend `DtoTable<E, D>`; the Java DTO is generated as a **`record`** — one
component per column, **in column order**, so its canonical constructor lines up with a query's selected columns
and the DTO can be read straight through `DataBaseTargetLogic.readRecord`/`readRecordList` (deliberately **no
Lombok** — Daobab must not force the dependency). For backward compatibility the record still carries `getXxx()`
getters and a static `builder()` (the entity's `fromDto` uses the getters, `toDto` uses the builder), and keeps
equality on the **single** primary key (a composite key or none uses the record's default all-component equality,
so no `equals`/`hashCode` override is emitted — unless a component is an array, which the default would compare
by reference: then an all-components `equals`/`hashCode` using `java.util.Arrays` is emitted). Kotlin path emits
a `data class` DTO (its primary constructor is the all-args ctor) whose properties are **all nullable with a
`null` default** — `toDto()` runs on half-filled entities (before an insert assigns the key), so a non-null
parameter threw an NPE; the Kotlin column setter takes `F?` for the same reason. TypeScript path unchanged.
Reference pattern: `ModelItemEntity`/`ModelItem` in the sibling project `E:\IdeaProjects\item-collector`.

- A DTO named like a type the entity uses (`Map`, `List`, `Objects`, `Column`, … —
  `JavaPackageResolver.isTypeNameUsedByEntities`) is referenced **fully qualified** in the entity instead of
  imported, in both paths; the DTO/PK templates themselves always qualify `java.util.Objects`.

- Generator side: `GenerateDto` fills `JavaTemplates.DTO_CLASS_TEMP` (now a `record` shape) — note the template
  is a compile-time constant inlined into `TemplateProvider`, so after editing it **`mvn clean`** is needed
  (incremental builds keep the old inlined value). Processor side: `DaobabEntityProcessor.writeDto` emits the
  same record shape directly.

### Composite primary keys (both paths)

Several `primaryKey = true` columns (or a multi-column JDBC PK) produce, in **both** the generator and the
processor, an extra **`XxxKey` interface** next to the entity: it extends every key column interface plus the
`Composite<E>` marker, bounds its type parameter (`<E extends Entity & ColA<E> & ColB<E>>`) and groups the key
columns in `default CompositeColumns<XxxKey<E>> compositeXxxKey()`. The entity then implements
`XxxKey<Entity>` (first in the list) and `PrimaryCompositeKey<Entity, XxxKey<Entity>>` instead of
`PrimaryKey`, overriding `colCompositeId()` to return that group. Key naming: base name + `Key`, numeric
counter on a clash (`Writer.createCompositeKeyName` / processor `compositeKeyName()`). The entity's own
`equals`/`hashCode` compare the **key columns** (`GenerateTable.getCompositeKeyEquality`, matching the processor).
The DTO of a composite-key table bases equality on **all fields** (no single id). `GenerateDefinition` marks every key
column with `primaryKey = true`, so the definitions-only mode round-trips through the processor.

### Reserved column names (both paths)

`JavaPackageResolver.isForbiddenColumnName` is the one rule both paths apply to a column's field name
(case-insensitive); a hit gets the `Column` suffix (`id` → `IdColumn`), in `ColumnAnalysator.fixColumnName` and in
the processor's `prepare()`. It covers Java keywords, Daobab keywords (`id` would clash with `PrimaryKey.getId()`,
`entity`, …), Windows-reserved file names (`con`, `nul`, …), the `Object` methods a record component cannot be
named after (`hashCode`, `notify`, … — JLS 8.10.1), `builder` (the DTO's builder) and the names whose column
interface would shadow a type the generated sources import (`column`, `table`, `map`, `list`, `objects`, `arrays`).
Its counterpart for DTO names is `isTypeNameUsedByEntities` (see the DTO section). When the generated sources start
importing another type, add its name to both lists.

## In-memory queries (`io.daobab.target.buffer`, `io.daobab.result`)

The heap `EntityList`, the `PlateBuffer` and the off-heap `NonHeapEntities`/`NonHeapPlates` answer a WHERE with
**one predicate builder**: `GeneralWhereAnd<R>`/`GeneralWhereOr<R>`, which reads a row's values through `RowValues<R>`
(an entity, a plate, an off-heap row position) and tests each condition with `ValuePredicates.of(operator, value)`.
`TestBufferConditions` runs every case on all of them (and on an indexed heap); `TestNonHeapMatchesHeap` compares
random clauses off and on the heap.

- **One order**: `OrderComparator.compareAscending` is both the ORDER BY order and the GT/GTEQ/LT/LTEQ rule
  (`MatchOrdered`, for every type): texts case-insensitively, numbers by value across their types, date/time types by
  their own `compareTo`, enums and UUIDs by their text. EQ stays case-sensitive for texts and compares numbers by value
  and dates by their time (`NumberMatchEQ`, `DateMatchEQ` - no time-zone shift); an IN list compares numbers by value
  (`InValues`).
- **Nulls** match only IS NULL - NOT EQ and NOT IN included, as in SQL.
- `RowOrdering.orderAndLimit` is the shared ORDER BY + LIMIT: keys read once, stable (ties keep the buffer order), a
  bounded heap for a small limit; it returns a new list. A `findOne` passes `maxRows = 1`, so an unordered scan stops
  at its row.
- `not()` is `NOT a AND NOT b`: each condition by its complementary operator (`Operator.negated()`, so a null matches
  neither side, as in SQL), an inner clause under a NOT negated as a whole. The heap indexes (`calculateIndexes()`)
  are not used for a NOT clause. `SqlProducer.whereToExpression` renders it the same way: `not (a) and not (b)`.

### Off heap (`io.daobab.target.buffer.nonheap`)

- `RowStore`: fixed-width row slots (a null bitmap, then one field per column) in direct `ByteBuffer` pages
  (`memory.RowPages`, doubling up to 64 MiB, so growing never copies rows); variable-width values (texts as UTF-8,
  decimals with their scale, `byte[]`, ...) live outside the row in `memory.ValuePages`, the row keeping address +
  length, and are compacted when removed rows' bytes outweigh the live ones. Only absolute `ByteBuffer` access
  (no `position()`), behind the `memory.Memory` interface - the seam for a future `MemorySegment` backend.
- `codec`: sealed `ColumnCodec<T>` = `FixedWidthCodec` | `VariableWidthCodec`; built-ins in `Codecs`, looked up by
  exact class in `CodecRegistry` (enums by ordinal automatically; `register(type, codec)` for anything else). Nulls
  never reach a codec. The registry replaces the former `BitFieldRegistry`/`BitField*`/`BitArray*`/`BitIndex*`.
- `ColumnIndex`: built lazily on the first query whose condition on the column it answers (`answers()` - an ordered
  type, an operator other than LIKE, a value of the column's kind), dropped by any add/remove. It is a permutation of
  the row positions sorted by `compareAscending` (no copy of the values) and answers with **exactly** the rows
  `ValuePredicates` matches: a range is a slice, EQ/IN a binary search plus the predicate on the equal-order run.
- `NonHeapBuffer.candidates()` combines the answers into `Candidates(rows, exact)`: AND intersects, OR needs every
  condition answered, NOT takes complements (of an inner clause only when that one is exact). An exact answer is not
  tested again; otherwise the whole WHERE runs on the candidate rows, visited in row order.
- Thread-safe: queries hold a read lock and return materialized rows; `add`/`remove` take the write lock.
- Functions (aggregates) see every row matching the WHERE; the query's ORDER BY/LIMIT apply to their result.

## Build & test

```bash
mvn test                                   # full test suite
mvn -Dtest=TestDaobabEntityProcessor test  # processor tests (compile Defs with a real JavaCompiler)
mvn -Dtest="io.daobab.generator.*Test" test
```

Main compile uses `-proc:none` (Daobab ships its own processor, so it must not self-apply during its own build).

### Key tests

- `io.daobab.processor.TestDaobabEntityProcessor` — drives the processor via the JDK `JavaCompiler` API and
  loads the generated classes reflectively (disambiguation, shared interfaces, doc tables, DTO round-trip,
  and the `@DaobabDataBase` `Tables` interface).
- `io.daobab.generator.{JavaTableAndDtoGenerationTest, KotlinTableAndDtoGenerationTest,
  JavaDefinitionGenerationTest}` — Java tests compile the generated code; Kotlin test asserts on content
  (no Kotlin compiler in deps).

### JMH benchmarks

Behind the `benchmark` Maven profile (`src/benchmark/java`, not compiled in normal builds):

```bash
mvn -Pbenchmark clean test-compile exec:exec   # subset: -Dbenchmark.include=regex
mvn clean                                       # REQUIRED afterwards — leftover JMH classes break JUnit discovery
```

Uses the sakila test entities (`io.daobab.test.dao`) and `MockDataBase`. `exec` runs `${java.home}/bin/java`
(plain `java` on PATH may be an old JRE).

## Conventions

- Match the surrounding style: tabs in generated-source string builders, existing Javadoc density, author tag
  `@author Klaudiusz Wojtkowiak, (C) Elephant Software`.
- **When you change entity generation, change it in both the generator and the processor** and keep the
  emitted output consistent; add/adjust tests in both `TestDaobabEntityProcessor` and the generator tests.
- Keep the generated output **deterministic**: never emit in the iteration order of a hash set/map (a `Class` hashes
  by identity, so the order changes from run to run) — `GenerateTable.getColumnTypes()` sorts the type imports by
  class name, and anything that needs another order (the `tabXxx` Javadoc table) sorts a copy, never the table's
  column list, which keeps the database order the entity and the DTO record follow.
- Windows dev machine; shell is PowerShell (Bash tool also available).
