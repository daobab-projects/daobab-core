package io.daobab.target.buffer.single;

import io.daobab.error.DaobabException;
import io.daobab.model.Column;
import io.daobab.statement.condition.SetFields;
import io.daobab.target.buffer.multi.MultiEntityTarget;
import io.daobab.test.dao.SakilaTables;
import io.daobab.test.dao.table.Actor;
import io.daobab.test.dao.table.Category;
import io.daobab.test.dao.table.Film;
import io.daobab.test.dao.table.Language;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * The insert and update queries of an {@link EntityList}: they threw TargetDoesNotSupport.
 */
class TestEntityListModifications implements SakilaTables {

    /** Films 1..10: rating "G" for the odd ones, "R" for the even ones, length 100 + id. */
    private static EntityList<Film> tenFilms() {
        List<Film> films = new ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            films.add(new Film().setFilmId(i).setTitle("film " + i).setRating(i % 2 == 1 ? "G" : "R").setLength(100 + i));
        }
        return new EntityList<>(films, Film.class);
    }

    @Test
    void anInsertAddsTheEntity() {
        EntityList<Film> films = tenFilms();

        Film inserted = films.insert(new Film().setFilmId(11).setTitle("eleven")).execute();

        assertEquals(11, inserted.getFilmId());
        assertEquals(11, films.size());
        assertEquals("eleven", films.select(tabFilm.colTitle()).whereEqual(tabFilm.colFilmId(), 11).findOne());
    }

    @Test
    void anInsertGivesTheNextKeyOfASequence() {
        EntityList<Category> categories = new EntityList<>(new ArrayList<>(List.of(
                new Category().setCategoryId(4).setName("Drama"),
                new Category().setCategoryId(9).setName("Horror"))), Category.class);

        Category inserted = categories.insert(new Category().setName("Comedy")).execute();
        categories.insertAll(List.of(new Category().setName("Family"), new Category().setName("Music")));

        assertEquals(10, inserted.getCategoryId());
        assertEquals(List.of(4, 9, 10, 11, 12), categories.select(tabCategory.colCategoryId()).findMany());
        assertEquals(1, new EntityList<>(Category.class).insert(new Category().setName("Action")).execute().getCategoryId());
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    @Test
    void insertAllAddsEveryEntityOrNone() {
        EntityList<Film> films = tenFilms();

        //insertAll used a transaction the list has not: TargetDoesNotSupport
        films.insertAll(List.of(new Film().setFilmId(11), new Film().setFilmId(12)));
        assertEquals(12, films.size());

        List mixed = List.of(new Film().setFilmId(13), new Language().setLanguageId(1));
        assertThrows(DaobabException.class, () -> films.insertAll(mixed));
        assertEquals(12, films.size());
    }

    @Test
    void anUpdateReplacesTheEntitiesOfItsWhere() {
        EntityList<Film> films = tenFilms();
        Film before = films.get(9);

        int updated = films.update(new SetFields()
                        .setValue(tabFilm.colTitle(), "a long film")
                        .setValue(tabFilm.colLength(), 300))
                .whereGreater(tabFilm.colFilmId(), 8)
                .execute();

        assertEquals(2, updated);
        //at their positions, the other entities and columns as they were
        assertEquals(List.of(9, 10), films.select(tabFilm.colFilmId()).whereEqual(tabFilm.colLength(), 300).findMany());
        assertEquals("a long film", films.get(9).getTitle());
        assertEquals("R", films.get(9).getRating());
        assertEquals("film 8", films.get(7).getTitle());
        //an entity is immutable: the one read before is not changed
        assertEquals("film 10", before.getTitle());
    }

    @Test
    void anUpdateOfTheFirstEntitiesOfAnOrder() {
        EntityList<Film> films = tenFilms();

        films.update(tabFilm.colRating(), "PG").orderDescBy(tabFilm.colLength()).limitBy(2).execute();

        assertEquals(List.of(9, 10), films.select(tabFilm.colFilmId()).whereEqual(tabFilm.colRating(), "PG").findMany());
    }

    @Test
    void anUpdateOfAWholeEntity() {
        EntityList<Film> films = tenFilms();

        assertEquals(1, (int) films.update(films.get(2).setTitle("THREE").setLength(33)).execute());

        Film read = films.select(tabFilm).whereEqual(tabFilm.colFilmId(), 3).findOne();
        assertEquals("THREE", read.getTitle());
        assertEquals(33, read.getLength());
    }

    @Test
    void theIndexesSeeTheChanges() {
        EntityList<Film> films = tenFilms();
        films.calculateIndexes();

        films.update(tabFilm.colRating(), "G").whereEqual(tabFilm.colFilmId(), 10).execute();
        films.insert(new Film().setFilmId(11).setRating("G")).execute();
        films.delete(tabFilm).whereLess(tabFilm.colFilmId(), 5).execute();

        assertEquals(List.of(5, 7, 9, 10, 11), films.select(tabFilm.colFilmId()).whereEqual(tabFilm.colRating(), "G").findMany());
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    @Test
    void aValueOfAnotherTypeOrAColumnOfAnotherTableIsRefused() {
        EntityList<Film> films = tenFilms();

        SetFields wrongType = new SetFields().setValue(tabFilm.colTitle(), "changed").setValue((Column) tabFilm.colLength(), "long");
        SetFields otherTable = new SetFields().setValue(tabActor.colLastName(), "SMITH");

        assertThrows(DaobabException.class, () -> films.update(wrongType).execute());
        assertThrows(DaobabException.class, () -> films.update(otherTable).execute());
        assertEquals("film 1", films.get(0).getTitle());
    }

    @Test
    void aDeleteRemovesTheEntitiesItSelects() {
        //two films equal by their key: the delete removed the first equal one, not the one it selected
        EntityList<Film> films = new EntityList<>(new ArrayList<>(List.of(
                new Film().setFilmId(1).setTitle("kept"),
                new Film().setFilmId(1).setTitle("removed"))), Film.class);

        assertEquals(1, films.delete(tabFilm).whereEqual(tabFilm.colTitle(), "removed").execute());

        assertEquals(List.of("kept"), films.select(tabFilm.colTitle()).findMany());
    }

    @Test
    void aMultiEntityTargetChangesItsEntities() {
        EntityList<Actor> actors = new EntityList<>(new ArrayList<>(List.of(new Actor().setActorId(1).setLastName("ONE"))), Actor.class);
        MultiEntityTarget target = new MultiEntityTarget(actors, tenFilms());

        //execute() runs with a propagation: the target threw TargetDoesNotSupport
        target.insert(new Actor().setActorId(2).setLastName("TWO")).execute();
        target.update(tabActor.colLastName(), "UNO").whereEqual(tabActor.colActorId(), 1).execute();
        target.delete(tabFilm).whereGreater(tabFilm.colFilmId(), 5).execute();

        assertEquals(List.of("UNO", "TWO"), target.select(tabActor.colLastName()).findMany());
        assertEquals(5, target.select(tabFilm.colFilmId()).findMany().size());
        assertSame(actors, target.getEntities(tabActor));
    }
}
