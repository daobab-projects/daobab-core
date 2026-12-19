package io.daobab.target.buffer.nonheap;

import io.daobab.creation.PlateCreator;
import io.daobab.model.Plate;
import io.daobab.target.buffer.single.EntityList;
import io.daobab.test.dao.SakilaTables;
import io.daobab.test.dao.table.Film;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The plates a query returns hold columns, not table columns: Plate.columns() returned none of them, so an off-heap
 * buffer of such plates could not be built ("An off-heap buffer needs the columns of its rows").
 */
class TestNonHeapPlatesOfAQuery implements SakilaTables {

    private static EntityList<Film> films() {
        return new EntityList<>(List.of(
                new Film().setFilmId(1).setTitle("ONE").setLength(90),
                new Film().setFilmId(2).setTitle("TWO").setLength(120),
                new Film().setFilmId(3).setTitle("THREE").setLength(150)), Film.class);
    }

    @Test
    void aPlateTellsTheColumnsOfItsFields() {
        //a plate as a query of the database gives it: the chosen columns only
        Plate plate = PlateCreator.ofColumnList(List.of(tabFilm.colTitle(), tabFilm.colLength()));

        assertEquals(List.of("Title", "Length"), plate.columns().stream().map(c -> c.getColumn().getFieldName()).toList());
    }

    @Test
    void platesOfAQueryGoOffTheHeap() {
        var plates = films().select(tabFilm.colTitle(), tabFilm.colLength()).findMany();

        NonHeapPlates offHeap = new NonHeapPlates(plates);

        assertEquals(3, offHeap.size());
        assertEquals(List.of("THREE", "TWO"),
                offHeap.select(tabFilm.colTitle()).whereGreater(tabFilm.colLength(), 100).orderDescBy(tabFilm.colLength()).findMany());
    }
}
