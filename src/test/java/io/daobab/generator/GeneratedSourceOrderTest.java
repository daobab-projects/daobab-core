package io.daobab.generator;

import io.daobab.generator.template.TemplateLanguage;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.Time;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The generated sources must not change between two runs over the same schema: the type imports came out of a
 * hash set of classes (hashed by identity, so in a different order on every run), and describing a table for the
 * {@code Tables} interface sorted the table's own column list, reordering the entity and the DTO record generated
 * after it.
 */
class GeneratedSourceOrderTest {

    @Test
    void theTypeImportsFollowTheClassName() {
        GenerateTable table = new GenerateTable();
        table.setTableName("EVENT");
        for (Class<?> type : List.of(UUID.class, Timestamp.class, String.class, ZonedDateTime.class, BigDecimal.class,
                LocalDateTime.class, byte[].class, Time.class, LocalDate.class, BigInteger.class)) {
            GenerateColumn column = new GenerateColumn();
            column.setFieldClass(type);
            table.getColumnList().add(column);
        }

        assertEquals(String.join("\n",
                        "import java.math.BigDecimal;",
                        "import java.math.BigInteger;",
                        "import java.sql.Time;",
                        "import java.sql.Timestamp;",
                        "import java.time.LocalDate;",
                        "import java.time.LocalDateTime;",
                        "import java.time.ZonedDateTime;",
                        "import java.util.UUID;"),
                table.getTypeImports(TemplateLanguage.JAVA));
    }

    @Test
    void describingATableKeepsItsDatabaseColumnOrder() {
        GenerateTable table = new GenerateTable();
        table.setTableName("FILM");
        table.getColumnList().add(column("FILM", "TITLE", "Title"));
        table.getColumnList().add(column("FILM", "FILM_ID", "FilmId"));
        table.getColumnList().add(column("FILM", "LENGTH", "Length"));

        String description = TableDescriptionGenerator.getTableDescription(table);

        //the Javadoc table is alphabetical...
        assertTrue(description.indexOf(" FilmId ") < description.indexOf(" Length "), description);
        assertTrue(description.indexOf(" Length ") < description.indexOf(" Title "), description);
        //...but the table keeps the order the entity and the DTO record are built in
        assertEquals(List.of("Title", "FilmId", "Length"),
                table.getColumnList().stream().map(GenerateColumn::getFinalFieldName).toList());
    }

    private static GenerateColumn column(String tableName, String columnName, String finalFieldName) {
        GenerateColumn column = new GenerateColumn();
        column.setColumnName(columnName);
        column.setFieldClass(String.class);
        column.setFinalFieldName(finalFieldName);
        column.addTableUsage(tableName, "VARCHAR");
        column.getColumnInTableOrCreate(tableName).setColumnSize(10).setNullable("1");
        return column;
    }
}
