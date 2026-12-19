package io.daobab.target.buffer.multi;

import io.daobab.target.buffer.single.EntityList;
import io.daobab.test.dao.SakilaTables;
import io.daobab.test.dao.table.Actor;
import io.daobab.test.dao.table.Film;
import io.daobab.test.dao.table.FilmActor;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A join of the entities of a multi-entity target, in memory.
 */
class TestMultiEntityJoin implements SakilaTables {

    private static EntityList<Actor> actors() {
        return new EntityList<>(List.of(
                new Actor().setActorId(1).setLastName("ONE"),
                new Actor().setActorId(2).setLastName("TWO"),
                new Actor().setActorId(3).setLastName("THREE")), Actor.class);
    }

    private static EntityList<FilmActor> filmActors() {
        //film 10: actors 1 and 3; film 20: actors 1 and 2
        return new EntityList<>(List.of(
                new FilmActor().setFilmId(10).setActorId(1),
                new FilmActor().setFilmId(10).setActorId(3),
                new FilmActor().setFilmId(20).setActorId(1),
                new FilmActor().setFilmId(20).setActorId(2)), FilmActor.class);
    }

    private static EntityList<Film> films() {
        return new EntityList<>(List.of(
                new Film().setFilmId(10).setTitle("TEN"),
                new Film().setFilmId(20).setTitle("TWENTY")), Film.class);
    }

    @Test
    void aJoinFiltersByTheJoinedTable() {
        var target = new MultiEntityTarget(actors(), filmActors());

        var names = target.select(tabActor.colLastName())
                .join(tabFilmActor, tabActor.colActorId())
                .whereEqual(tabFilmActor.colFilmId(), 10)
                .orderAscBy(tabActor.colLastName())
                .findMany();

        assertEquals(List.of("ONE", "THREE"), names);
    }

    @Test
    void aJoinGivesARowForEachMatch() {
        var target = films().joinEntities(filmActors());

        var plates = target.select(tabFilm.colTitle(), tabFilmActor.colActorId())
                .join(tabFilmActor, tabFilm.colFilmId())
                .whereEqual(tabFilm.colFilmId(), 20)
                .orderAscBy(tabFilmActor.colActorId())
                .findMany();

        assertEquals(List.of(1, 2), plates.stream().map(p -> p.getValue(tabFilmActor.colActorId())).toList());
        assertEquals(List.of("TWENTY", "TWENTY"), plates.stream().map(p -> p.getValue(tabFilm.colTitle())).toList());
    }

    @Test
    void joinsOfDifferentTablesOnOneTarget() {
        var target = new MultiEntityTarget(actors(), filmActors(), films());

        var names = target.select(tabActor.colLastName())
                .join(tabFilmActor, tabActor.colActorId())
                .whereEqual(tabFilmActor.colFilmId(), 20)
                .orderAscBy(tabActor.colLastName())
                .findMany();
        //the columns of a plate were cached by its class: this join looked for FILM_ID among the columns of the
        //actors (the plate of the join before), did not find it and was skipped
        var titles = target.select(tabFilm.colTitle())
                .join(tabFilmActor, tabFilm.colFilmId())
                .whereEqual(tabFilmActor.colActorId(), 3)
                .findMany();

        assertEquals(List.of("ONE", "TWO"), names);
        assertEquals(List.of("TEN"), titles);
    }
}
