package io.daobab.target.buffer.nonheap;

import io.daobab.error.DaobabException;
import io.daobab.model.Column;
import io.daobab.model.Plate;
import io.daobab.statement.condition.SetFields;
import io.daobab.target.buffer.single.EntityList;
import io.daobab.test.dao.SakilaTables;
import io.daobab.test.dao.table.Category;
import io.daobab.test.dao.table.Film;
import io.daobab.test.dao.table.Language;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The insert, delete and update queries of an off-heap buffer: they did nothing and returned null or 0.
 */
class TestNonHeapModifications implements SakilaTables {

    /** Films 1..10: rating "G" for the odd ones, "R" for the even ones, length 100 + id. */
    private static NonHeapEntities<Film> tenFilms() {
        List<Film> films = new ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            films.add(new Film().setFilmId(i).setTitle("film " + i).setRating(i % 2 == 1 ? "G" : "R").setLength(100 + i));
        }
        return new NonHeapEntities<>(films);
    }

    private static List<Integer> ids(NonHeapEntities<Film> films) {
        return films.select(tabFilm.colFilmId()).findMany();
    }

    @Test
    void aDeleteRemovesTheRowsOfItsWhere() {
        NonHeapEntities<Film> films = tenFilms();

        int deleted = films.delete(tabFilm).whereEqual(tabFilm.colRating(), "R").execute();

        assertEquals(5, deleted);
        //the rows left keep their order
        assertEquals(List.of(1, 3, 5, 7, 9), ids(films));
        assertEquals("film 7", films.get(3).getTitle());
    }

    @Test
    void aDeleteOfTheFirstRowsOfAnOrder() {
        NonHeapEntities<Film> films = tenFilms();

        //the three longest films
        int deleted = films.delete(tabFilm).orderDescBy(tabFilm.colLength()).limitBy(3).execute();

        assertEquals(3, deleted);
        assertEquals(List.of(1, 2, 3, 4, 5, 6, 7), ids(films));
    }

    @Test
    void aDeleteOfEveryRowAndOfNone() {
        NonHeapEntities<Film> films = tenFilms();

        assertEquals(0, films.delete(tabFilm).whereGreater(tabFilm.colFilmId(), 100).execute());
        assertEquals(10, films.size());
        assertEquals(10, films.delete(tabFilm).execute());
        assertTrue(films.isEmpty());

        //the buffer is still usable
        films.add(new Film().setFilmId(1).setTitle("again"));
        assertEquals(List.of(1), ids(films));
    }

    @Test
    void theIndexesAreRebuiltAfterAChange() {
        NonHeapEntities<Film> films = tenFilms();
        //an equality builds the index of the column
        assertEquals(5, films.select(tabFilm.colFilmId()).whereEqual(tabFilm.colRating(), "G").findMany().size());

        films.delete(tabFilm).whereLess(tabFilm.colFilmId(), 5).execute();
        films.update(tabFilm.colRating(), "G").whereEqual(tabFilm.colFilmId(), 10).execute();

        assertEquals(List.of(5, 7, 9, 10), films.select(tabFilm.colFilmId()).whereEqual(tabFilm.colRating(), "G").findMany());
    }

    @Test
    void anUpdateSetsTheValuesOfItsWhere() {
        NonHeapEntities<Film> films = tenFilms();

        int updated = films.update(new SetFields()
                        .setValue(tabFilm.colTitle(), "a long film")
                        .setValue(tabFilm.colLength(), 300))
                .whereGreater(tabFilm.colFilmId(), 8)
                .execute();

        assertEquals(2, updated);
        assertEquals(List.of(9, 10), films.select(tabFilm.colFilmId()).whereEqual(tabFilm.colLength(), 300).findMany());
        assertEquals("a long film", films.get(9).getTitle());
        //the other rows and the other columns are as they were
        assertEquals("film 8", films.get(7).getTitle());
        assertEquals("R", films.get(9).getRating());
        assertEquals(10, films.size());
    }

    @Test
    void anUpdateToNull() {
        NonHeapEntities<Film> films = tenFilms();

        films.update(new SetFields().setNull(tabFilm.colTitle())).whereEqual(tabFilm.colFilmId(), 4).execute();

        assertNull(films.get(3).getTitle());
        assertEquals(104, films.get(3).getLength());
    }

    @Test
    void anUpdateOfAWholeEntity() {
        NonHeapEntities<Film> films = tenFilms();
        Film changed = films.get(2).setTitle("THREE").setLength(33);

        assertEquals(1, (int) films.update(changed).execute());

        Film read = films.select(tabFilm).whereEqual(tabFilm.colFilmId(), 3).findOne();
        assertEquals("THREE", read.getTitle());
        assertEquals(33, read.getLength());
    }

    @Test
    void textsRewrittenManyTimesStayRight() {
        //a rewritten text leaves its former bytes behind, reclaimed when they outweigh the live ones
        NonHeapEntities<Film> films = tenFilms();
        String text = "x".repeat(50_000);

        for (int i = 0; i < 60; i++) {
            films.update(tabFilm.colTitle(), text + i).execute();
        }

        assertEquals(10, films.select(tabFilm.colFilmId()).whereEqual(tabFilm.colTitle(), text + 59).findMany().size());
        assertEquals("R", films.get(9).getRating());
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    @Test
    void aValueOfAnotherTypeIsRefusedBeforeAnyChange() {
        NonHeapEntities<Film> films = tenFilms();

        SetFields set = new SetFields()
                .setValue(tabFilm.colTitle(), "changed")
                .setValue((Column) tabFilm.colLength(), "very long");

        assertThrows(DaobabException.class, () -> films.update(set).execute());
        assertEquals("film 1", films.get(0).getTitle());
    }

    @Test
    void platesAreDeletedAndUpdatedToo() {
        var plates = new EntityList<>(new ArrayList<>(tenFilms().findMany()), Film.class)
                .stream().map(f -> {
                    Plate plate = new Plate(List.of(tabFilm.colFilmId(), tabFilm.colLength()));
                    plate.setValue(tabFilm.colFilmId(), f.getFilmId());
                    plate.setValue(tabFilm.colLength(), f.getLength());
                    return plate;
                }).toList();
        NonHeapPlates buffer = new NonHeapPlates(plates);

        assertEquals(5, buffer.delete(tabFilm).whereLessOrEqual(tabFilm.colFilmId(), 5).execute());
        assertEquals(1, (int) buffer.update(tabFilm.colLength(), 0).whereEqual(tabFilm.colFilmId(), 6).execute());

        assertEquals(List.of(6), buffer.select(tabFilm.colFilmId()).whereEqual(tabFilm.colLength(), 0).findMany());
        assertEquals(5, buffer.size());
    }

    @Test
    void anInsertAddsTheEntity() {
        NonHeapEntities<Film> films = tenFilms();

        Film inserted = films.insert(new Film().setFilmId(11).setTitle("eleven").setLength(111)).execute();

        assertEquals(11, inserted.getFilmId());
        assertEquals(11, films.size());
        assertEquals("eleven", films.select(tabFilm.colTitle()).whereEqual(tabFilm.colFilmId(), 11).findOne());
    }

    @Test
    void anInsertGivesTheNextKeyOfASequence() {
        //CATEGORY_ID comes of a sequence: the buffer gives the greatest key plus one
        NonHeapEntities<Category> categories = new NonHeapEntities<>(List.of(
                new Category().setCategoryId(4).setName("Drama"),
                new Category().setCategoryId(9).setName("Horror")));

        Category inserted = categories.insert(new Category().setName("Comedy")).execute();
        categories.insertAll(List.of(new Category().setName("Family"), new Category().setName("Music")));
        //a key given is kept
        categories.insert(new Category().setCategoryId(100).setName("Sci-Fi")).execute();

        assertEquals(10, inserted.getCategoryId());
        assertEquals(List.of(4, 9, 10, 11, 12, 100), categories.select(tabCategory.colCategoryId()).findMany());
        assertEquals("Music", categories.select(tabCategory.colName()).whereEqual(tabCategory.colCategoryId(), 12).findOne());
    }

    @Test
    void theFirstKeyOfAnEmptyBuffer() {
        NonHeapEntities<Category> categories = new NonHeapEntities<>(Category.class);

        assertEquals(1, categories.insert(new Category().setName("Action")).execute().getCategoryId());
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    @Test
    void insertAllAddsEveryEntityOrNone() {
        NonHeapEntities<Film> films = tenFilms();

        //insertAll used a transaction the buffer has not: a NullPointerException
        films.insertAll(List.of(new Film().setFilmId(11), new Film().setFilmId(12)));
        assertEquals(12, films.size());

        //one entity the buffer cannot hold refuses them all
        List mixed = List.of(new Film().setFilmId(13), new Language().setLanguageId(1));
        assertThrows(DaobabException.class, () -> films.insertAll(mixed));
        assertEquals(12, films.size());
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    @Test
    void anEntityOfAnotherClassIsNotInserted() {
        NonHeapEntities films = tenFilms();

        assertThrows(DaobabException.class, () -> films.insert(new Language().setLanguageId(1)).execute());
        assertEquals(10, films.size());
    }

    @Test
    void anEntityInsertedIntoPlates() {
        Plate plate = new Plate(List.of(tabFilm.colFilmId(), tabFilm.colTitle()));
        plate.setValue(tabFilm.colFilmId(), 1);
        plate.setValue(tabFilm.colTitle(), "one");
        NonHeapPlates plates = new NonHeapPlates(List.of(plate));

        plates.insert(new Film().setFilmId(2).setTitle("two").setLength(90)).execute();

        assertEquals(List.of("one", "two"), plates.select(tabFilm.colTitle()).orderAscBy(tabFilm.colFilmId()).findMany());
        assertThrows(DaobabException.class, () -> plates.insert(new Language().setLanguageId(1)).execute());
    }
}
