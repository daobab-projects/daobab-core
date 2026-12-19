# Daobab

**Object-oriented SQL for Java 21.** Daobab is an ORM in which a query *is* Java code — no JPQL strings, no
`@Query`, no Criteria builders, no XML. The same query object runs against a JDBC database, an in-memory
collection, an off-heap buffer, or a remote target. One API, four back-ends, zero magic.

```java
List<Customer> wilsons = db.select(tabCustomer)
        .where(and()
                .equal(tabCustomer.colActive(), true)
                .equal(tabCustomer.colLastName(), "WILSON"))
        .orderAscBy(tabCustomer.colLastName())
        .limitBy(100)
        .findMany();
```

- **Java 21**, Maven, Apache License 2.0.
- **Essentially no runtime dependencies** — the only compile-scope dependency is `slf4j-api`. No Jakarta stack,
  no Hibernate transitive tree, no bytecode weaving agent.
- **No proxies, no field reflection, no lazy-loading surprises.** Entities are immutable, map-backed objects
  created through one cached constructor; column handles are cached once. What you write is what runs.
- Two code-generation paths (a pure-JDK annotation processor **and** a JDBC reverse-engineering generator that
  also emits Kotlin and TypeScript) that are kept behaviourally identical.

---

## Why another ORM?

If you have shipped enough JPA, you know the failure modes: queries hidden in strings that no refactor touches,
`LazyInitializationException`, first-level-cache aliasing, N+1 explosions from innocent getters, a Criteria API
so verbose nobody uses it, and a runtime that reflects and proxies everything. jOOQ fixes type safety but is
generated-code-heavy and database-only; MyBatis pushes you back into SQL-in-XML.

Daobab takes a different bet: **make the column the unit of reuse, and make the whole query an ordinary,
refactor-safe Java expression.** The result is a query language your IDE fully understands — autocomplete,
find-usages, rename, and *compile errors* when a column or type is wrong.

|                                                    | Daobab                          | JPA / Hibernate             | jOOQ      | MyBatis  |
|----------------------------------------------------|---------------------------------|-----------------------------|-----------|----------|
| Query is type-checked Java (no strings)            | ✅ whole query                   | ⚠️ Criteria only (verbose)  | ✅         | ❌        |
| Runs unchanged on DB **and** in-memory collections | ✅                               | ❌ DB only                   | ❌ DB only | ❌        |
| Runtime proxies / bytecode for entities            | ❌ none                          | ✅ heavy                     | ❌         | ⚠️       |
| Runtime dependencies                               | slf4j-api only                  | large                       | moderate  | moderate |
| Lazy-loading / N+1 by accident                     | impossible (joins are explicit) | common                      | n/a       | n/a      |
| Pre-compiled ("frozen") queries                    | ✅                               | ⚠️ prepared-statement cache | ❌         | ❌        |
| Generates Java **+ Kotlin + TypeScript**           | ✅                               | ❌                           | ⚠️ Java   | ❌        |
| Off-heap storage for millions of rows              | ✅                               | ❌                           | ❌         | ❌        |

---

## The core idea: a column is a shared interface

This is the design decision everything else follows from.

In JPA, a `firstName` field is redeclared inside every entity that has one; the mapping metadata is duplicated
and the two `firstName`s are unrelated. In Daobab a column is a **Java interface**, defined once, and every
entity that has that column simply `implements` it:

```java
public interface FirstName<E extends Entity> extends RelatedTo<E>, MapHandler<E> {

    default String getFirstName() {
        return readParam("FirstName");
    }

    default E setFirstName(String v) {
        return storeParam("FirstName", v);
    }

    default Column<E, String, FirstName> colFirstName() { /* cached column handle */ }
}
```

An entity is the intersection of the columns it carries plus a primary-key marker:

```java
@TableInformation(name = "ACTOR")
public class Actor extends Table<Actor> implements
        ActorId<Actor>, FirstName<Actor>, LastName<Actor>, LastUpdate<Actor>,
        PrimaryKey<Actor, Integer, ActorId> {
    // columns() lists the TableColumn metadata; generated for you
}
```

Because the *same* `FirstName` interface is shared by `Actor`, `Customer`, `Staff`, … you get:

- **one place** to define a column's name, Java type and accessors;
- **cross-entity, type-safe column references** — a method that takes `Column<?, String, FirstName>` accepts the
  first name of any table that has one;
- entities that are **structurally typed** by their columns, which is exactly what makes the generic query
  builder possible.

`Table<E>` is a map under the hood: a getter is a map lookup, and a setter returns a **new** immutable instance
(entities are safe to share between threads and caches). There are no proxies and no generated bytecode;
`DaobabCache` interns each `Column` handle once per entity class.

---

## Queries

### Filtering, ordering, paging

```java
db.select(tabFilm.colTitle(), tabFilm.colLength())
        .where(and()
                .greater(tabFilm.colLength(), 90)
                .in(tabFilm.colRating(), "PG", "PG-13"))
        .orderDescBy(tabFilm.colLength())
        .limitBy(25)
        .findMany();
```

Convenience shorthands exist for the common single-condition cases — every one of them binds parameters as `?`
placeholders in the produced SQL, so injection is not on the table:

```java
db.select(tabFilm.colTitle()).whereEqual(tabFilm.colTitle(), "MATRIX").findMany();
db.select(tabFilm.colTitle()).whereLike(tabFilm.colTitle(), "%MAT%").findFirst();
db.select(tabFilm.colTitle()).whereIn(tabFilm.colLength(), 90, 120, 150).findMany();
db.select(tabFilm.colTitle()).whereIsNull(tabFilm.colDescription()).findMany();
db.select(tabFilm.colTitle())
        .whereOr(or -> or
                .equal(tabFilm.colRating(), "PG")
                .equal(tabFilm.colRating(), "G"))
        .findMany();
```

An optional condition does not break the chain:

```java
db.select(tabFilm)
        .doIf(rating != null, q -> q.whereEqual(tabFilm.colRating(), rating))
        .findMany();
```

### Joins — always explicit, never accidental

There is no lazy proxy that fires a query when you call a getter. You state the join — or let Daobab infer it
from the key columns the tables share:

```java
// join on an explicit foreign-key column
db.select(tabRental)
        .join(tabInventory, tabRental.colInventoryId())
        .findMany();

// join straight onto the joined table's primary key
db.select(tabRental)
        .joinPk(tabInventory)
        .findMany();

// let Daobab find the join path between the tables the query uses
db.select(tabCustomer.colLastName(), tabFilm.colTitle())
        .smartJoins()
        .findMany();
```

### Aggregates, functions and subqueries

SQL functions come from the dialect's function interface — implement `FunctionWhispererMySql`,
`FunctionWhispererPostgreSql`, `FunctionWhispererH2`, `FunctionWhispererOracle` or `FunctionWhispererMicrosoftSql`
on your target (or wherever you build queries) and the dialect's functions are in scope:

```java
db.select(tabFilm.colRating(), count(tabFilm.colID()).as("cnt", Long.class))
        .groupBy(tabFilm.colRating())
        .findMany();

db.select(tabFilm.colLanguageId(), sum(tabFilm.colReplacementCost()).as("total"))
        .groupBy(tabFilm.colLanguageId())
        .findMany();

// subqueries are just queries used as columns
db.select(
        db.select(count(tabFilm)).as("films"),
        db.select(count(tabCustomer)).as("customers"))
        .findFirst();
```

### CRUD — the entity is its own repository

A `PrimaryKey` entity carries its own persistence methods, so you rarely need a DAO layer. Entities are
immutable, so keep the instance each call returns:

```java
Actor a = new Actor().setFirstName("NICK").setLastName("WAHLBERG")
        .insert(db);                         // INSERT - returns the entity with its generated id
a = a.setLastName("MARK").update(db);        // UPDATE by id
a.delete(db);                                // DELETE by id

Actor loaded = new Actor().findById(db, 5);
```

The same operations exist as queries on the target, for anything beyond a single row:

```java
db.update(tabFilm.colRentalRate(), new BigDecimal("2.99"))
        .whereEqual(tabFilm.colRating(), "G")
        .execute();                          // returns the number of updated rows

db.delete(tabRental)
        .whereLess(tabRental.colReturnDate(), cutOff)
        .execute();                          // an UPDATE or DELETE without a where clause is refused

db.insertAll(actors, 500);                   // batches of 500, one transaction each
db.deleteCollection(db, oldActors);          // by primary key, in one transaction

db.insert(actor).orUpdateRow().execute();    // MySQL upsert: ON DUPLICATE KEY UPDATE with the inserted values
```

### Transactions

```java
db.wrapTransaction(tx -> {                   // commits on return, rolls back on an exception
    Actor actor = new Actor().setFirstName("ED").setLastName("CHASE").insert(tx);
    tx.update(tabFilm.colLastUpdate(), now).whereEqual(tabFilm.colFilmId(), 7).execute();
    return actor;
});

db.delete(tabRental)
        .whereEqual(tabRental.colRentalId(), 42)
        .execute(Propagation.REQUIRED_NEW);  // Spring-like propagation levels, NESTED via savepoints
```

### Read the SQL any query would run

Every query can render its own SQL without executing it — priceless for logging, review, migration and debugging.
You build the statement object-orientedly and read out the string:

```java
String sql = db.select(tabFilm.colTitle())
        .whereEqual(tabFilm.colRating(), "PG")
        .toSqlQuery();
// select ihs1.TITLE from FILM ihs1 where ihs1.RATING = ?
```

The producer is dialect-aware, so the very same query renders correctly against MySQL, H2, PostgreSQL, Oracle,
SQL Server — you switch dialects by switching the target, not by editing SQL. `db.setShowSql(true)` logs every
statement; `.logQuery()` logs a single one.

---

## Projections with `Plate`

Not every read maps cleanly onto one entity. When you select a handful of columns — possibly across several
joined tables — Daobab returns **`Plates`**: lightweight, typed projection rows. A `Plate` is one result row keyed
by entity, so the *same* column name can coexist across joined tables without clashing.

```java
Plates rows = db.select(tabPayment.colAmount(), tabCustomer.colLastName())
        .join(tabCustomer, tabPayment.colCustomerId())
        .findMany();

for (Plate row : rows) {
    BigDecimal amount = row.getValue(tabPayment.colAmount());     // typed, no casting
    String name = row.getValue(tabCustomer.colLastName());
}
```

A `Plate` can also **rebuild whole entities** from its cells, or be projected straight into any entity type or
record — a clean way to load exactly the columns you need and still work with objects:

```java
Customer c = row.getEntity(Customer.class);                       // reconstruct an entity from the row

// project the selected columns straight into a (possibly different) entity type
List<Customer> slim = db.select(tabCustomer.colCustomerId(), tabCustomer.colLastName())
        .findManyAs(Customer.class);

// or into a record whose canonical constructor takes the selected columns in order
record NameRow(Integer id, String lastName) {}
List<NameRow> names = db.select(tabCustomer.colCustomerId(), tabCustomer.colLastName())
        .findManyRecords(NameRow.class);
```

Plates serialize to JSON out of the box and can be flattened (`toFlat()`), which makes them a natural fit for
REST responses without an extra mapping layer.

---

## Frozen queries — build the SQL once, run it forever

Building SQL from an object graph costs a little on every call. For your hottest statements, **freeze** them:
Daobab renders the SQL a single time, inlines the constant parts, and leaves typed placeholders
(`DaoParam.param(n)`) for the values you supply at run time. Executing a frozen query skips the whole
build/analyse pipeline — it is essentially a pre-baked prepared statement with a Daobab-typed API.

```java
// build once (e.g. at startup) — the SQL is rendered and cached on the query object
FrozenDataBaseQueryField<Film, String> topFilms = db.select(tabFilm.colTitle())
        .whereEqual(tabFilm.colRating(), "PG")
        .limitBy(DaoParam.param(1))
        .freezeQuery();

// run many times on the hot path — just inject the parameters, no SQL rebuilding
List<String> firstPage = topFilms.withParameters(25).findMany();
List<String> hugePage = topFilms.withParameters(1000).findMany();
```

Frozen queries can also **cache their own results** for a period — a per-query, opt-in read cache with none of the
surprises of a global first-level cache:

```java
FrozenDataBaseQueryEntity<Language> languages = db.select(tabLanguage)
        .freezeQuery()
        .cacheResultsForPeriod(Duration.ofMinutes(10));

Entities<Language> cached = languages.findMany();   // served from cache within the window
```

---

## DTOs and automatic conversion — without Lombok

Entities can be paired with an immutable DTO (`DtoTable<E, D>`). Daobab generates the DTO as a Java **`record`**
— one component per column, in column order, with `getXxx()` getters, a `builder()` and equality on the primary
key — **and** the two-way conversion bridge. Deliberately **without** Lombok, ModelMapper or MapStruct, because a
library should not force a dependency or a reflective mapper on you. Conversion is generated, straight-line code:

```java
Book dto = bookEntity.toDto();                  // entity  -> immutable DTO
BookEntity back = BookEntity.fromDto(dto);      // DTO     -> entity
Book built = Book.builder().title("Dune").pages(412).build();
```

Because the bridge is just methods, turning a query result into DTOs is a one-liner — no mapper configuration:

```java
List<Book> catalog = db.select(tabBook)
        .where(and().equal(tabBook.colActive(), true))
        .findMany()
        .stream().map(BookEntity::toDto).toList();
```

The Kotlin generator emits a `data class` DTO instead; the TypeScript generator emits an interface, so your
front-end and back-end can share one source of truth for the schema.

---

## Code generation — two aligned paths

You never hand-write the column interfaces or entities. Daobab produces them two ways, kept behaviourally
identical (change one, change the other — enforced by mirrored tests).

### 1. Compile-time annotation processor (pure JDK, zero third-party libs)

Describe a table as an annotated interface; the processor generates the entity, the shared column interfaces and
the DTO **during compilation**:

```java
@DaobabTable(tableName = "BOOK")
public interface BookDef {

    @DaobabColumn(primaryKey = true)
    Integer bookId();

    @DaobabColumn(name = "TITLE", size = 256, notNull = true)
    String title();

    Timestamp printDate();
    int pages();
}
```

Gather the tables of a schema into one initialized `Tables` interface — the ergonomic `tabBook` /
`tabCustomer` handles the queries above use:

```java
@DaobabDataBase(name = "Library", tablesPackage = "com.acme.library.dao")
public interface LibraryDataBase {
}
// generates LibraryTables with `BookEntity tabBook = new BookEntity();`, documented with the table schema
```

Highlights of the processor:

- **Shared column interfaces** are reused across tables; a name clash with a *different* type is disambiguated
  with a type suffix (`Title` → `TitleTypeInteger`) instead of failing.
- **Composite keys are first-class**: several `primaryKey = true` columns generate a `XxxKey` grouping interface
  plus `PrimaryCompositeKey` wiring on the entity.
- **Reserved names are handled**: a column named like a Java keyword or a Daobab method (`id`, `class`, …) gets
  a `Column` suffix instead of breaking the build.
- **Per-column type converters** — pin a `DatabaseTypeConverter` to a column and Daobab validates *at compile
  time* that the converter's type matches the field (an `Integer` converter on a `LocalDateTime` column will not
  compile):

  ```java
  @DaobabColumn(typeConverterClass = MoneyConverter.class)
  BigDecimal amount();
  ```

### 2. Runtime generator (JDBC reverse-engineering → Java / Kotlin / TypeScript)

Point it at a live `DataSource` and it reads the JDBC metadata and writes ready sources — including a rich
Javadoc schema table above every column and every table handle. Great for bootstrapping an existing database.
A "definitions-only" mode emits the `@DaobabTable` interfaces above, so you can start from JDBC and continue with
the compile-time processor.

---

## Getting started

### Maven

```xml
<dependency>
    <groupId>io.daobab</groupId>
    <artifactId>daobab-core</artifactId>
    <version>1.8.3</version>
</dependency>
```

The annotation processor ships inside the same jar and registers itself via `META-INF/services`. (Under the
Spring Boot parent, which pins `annotationProcessorPaths`, declare `io.daobab:daobab-core` there explicitly.)

### Define a database target

A target binds the query engine to a `DataSource` and the set of entities it manages. Implementing the generated
`Tables` interface brings the `tabXxx` handles in, and a function interface brings the dialect's SQL functions:

```java
public class LibraryDb extends DataBaseTarget implements LibraryTables, FunctionWhispererMySql {

    private final DataSource dataSource;

    public LibraryDb(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    protected DataSource initDataSource() {
        return dataSource;
    }

    @Override
    protected List<Entity> initTables() {
        return List.of(tabBook, tabAuthor);
    }
}
```

Then query:

```java
LibraryDb db = new LibraryDb(myDataSource);
List<BookEntity> active = db.select(db.tabBook)
        .where(and().equal(db.tabBook.colActive(), true))
        .orderAscBy(db.tabBook.colTitle())
        .findMany();
```

(Or implement `LibraryTables` in the class that builds the queries and write `tabBook` directly, as in the
examples above.)

### Spring Boot

There is a companion **`spring-boot-starter-daobab`** that auto-configures a `DataBaseTarget` on top of the
Spring-managed `DataSource`, discovers your entities, and can even reverse-engineer an existing schema into
`@DaobabTable` definitions on first run.

---

## One query API, four targets

`db` above is any `Target`. The identical query object runs against every back-end because the database target
(`QueryTarget`) and the buffer target (`BufferQueryTarget`) expose the same `select / where / findMany` surface.

```java
// (1) a JDBC database
List<Film> fromDb = db.select(tabFilm).whereEqual(tabFilm.colRating(), "PG").findMany();

// (2) an in-memory collection — SAME query code, no SQL involved
EntityList<Film> films = new EntityList<>(loadFilms(), Film.class);   // an ordinary List<Film>, and a Target
List<Film> fromRam = films.select(tabFilm)
        .whereEqual(tabFilm.colRating(), "PG")
        .findMany();

// (3) off the Java heap
NonHeapEntities<Film> offHeap = db.select(tabFilm).toNonHeap();
List<Film> fromOffHeap = offHeap.select(tabFilm)
        .whereEqual(tabFilm.colRating(), "PG")
        .findMany();
```

- **Database** — JDBC, dialect-aware SQL producer, prepared statements, transactions with propagation.
- **Collections** — run the query engine over a `List<E>` in memory, inserts, updates and deletes included;
  ideal for tests and caches without a second query language. `calculateIndexes()` speeds up repeated queries.
- **Off-heap buffers** (`NonHeapEntities`, `NonHeapPlates`) — store millions of rows *outside* the JVM heap, in
  fixed-width row slots of direct memory pages (texts and other variable-width values kept alongside), so they
  never enter a GC cycle. Column indexes are built lazily for the conditions that use them; queries are
  thread-safe. Genuinely rare for an ORM, and a real option when a heap full of entities would be a problem.
- **Remote** — the same query executed against a remote target.

Switching where a query runs is a matter of which `Target` you hand it — the query is unchanged.

---

## Building from source

```bash
mvn install                                # build, test and install into the local repository
mvn test                                   # full suite
mvn -Dtest=TestDaobabEntityProcessor test  # the annotation processor (compiled with a real JavaCompiler)
mvn -Dtest="io.daobab.generator.*Test" test
```

Requires a Java 21+ JDK and nothing else — no GPG key or credentials: signing and publishing to Maven Central
live in the maintainer-only `release` profile. The main compile runs with `-proc:none` — Daobab ships its own
processor and must not apply it to itself.

JMH benchmarks live behind the `benchmark` profile: `mvn -Pbenchmark clean test-compile exec:exec`, then
`mvn clean` before a regular build.

---

## License & links

Apache License 2.0 — <http://www.apache.org/licenses/LICENSE-2.0>

- Website & full documentation: <http://www.daobab.io>
- Contact: contact@daobab.io
- Author: Klaudiusz Wojtkowiak, (C) Elephant Software
