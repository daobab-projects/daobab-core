package io.daobab.target.buffer;

import io.daobab.target.buffer.single.EntityList;
import io.daobab.test.dao.SakilaTables;
import io.daobab.test.dao.table.Film;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A delete of a buffer is run as a select of the rows to remove: the select took the delete's having, which a delete
 * has not, and threw a NullPointerException.
 */
class TestBufferDelete implements SakilaTables {

    @Test
    void aDeleteRemovesTheMatchingRows() {
        List<Film> list = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            list.add(new Film().setFilmId(i).setTitle("film " + i));
        }
        EntityList<Film> films = new EntityList<>(list, Film.class);

        int deleted = films.delete(tabFilm).whereLess(tabFilm.colFilmId(), 3).execute();

        assertEquals(2, deleted);
        assertEquals(List.of(3, 4, 5), films.select(tabFilm.colFilmId()).orderAscBy(tabFilm.colFilmId()).findMany());
    }
}
