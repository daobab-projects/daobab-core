package io.daobab.target.buffer.function.command.type;

import io.daobab.target.buffer.function.FunctionWhispererBuffer;
import io.daobab.target.buffer.function.command.Avg;
import io.daobab.target.buffer.function.command.Max;
import io.daobab.target.buffer.function.command.Min;
import io.daobab.target.buffer.function.command.Sum;
import io.daobab.target.buffer.single.EntityList;
import io.daobab.target.buffer.single.PlateBuffer;
import io.daobab.target.buffer.single.Plates;
import io.daobab.target.buffer.single.function.aggregate.FunctionAvg;
import io.daobab.target.buffer.single.function.aggregate.FunctionMax;
import io.daobab.target.buffer.single.function.aggregate.FunctionMin;
import io.daobab.test.dao.SakilaTables;
import io.daobab.test.dao.table.Film;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * The buffer aggregates follow SQL: a null is neither counted nor compared, and without any value the result is
 * null - on the plates path, on the field list path and on the entities path alike.
 */
class TestAggregateNullsAndEmptyBuffers implements SakilaTables, FunctionWhispererBuffer {

    private static List<Film> films(Integer... lengths) {
        List<Film> rv = new ArrayList<>();
        for (int i = 0; i < lengths.length; i++) {
            rv.add(new Film().setFilmId(i + 1).setLength(lengths[i]));
        }
        return rv;
    }

    private static Plates plates(Integer... lengths) {
        return new PlateBuffer(new EntityList<>(films(lengths), Film.class));
    }

    private Object onPlates(Sum function, Plates plates) {
        return function.map.get(Integer.class).apply(plates, tabFilm.colLength());
    }

    @SuppressWarnings("unchecked")
    private static Object onFields(Sum function, Integer... values) {
        return function.mapField.get(Integer.class).apply(Arrays.asList(values));
    }

    @Test
    void theMaximumOfNegativeValuesIsNotZero() {
        assertEquals(-3, onPlates(new Max(), plates(-3, null, -7)));
        //it used to be the sum on a field list
        assertEquals(-3, onFields(new Max(), -3, null, -7));
        assertEquals("-3", new FunctionMax().applyFunction(new EntityList<>(films(-3, null, -7), Film.class), max(tabFilm.colLength())));
    }

    @Test
    void theMinimumOfPositiveValuesIsNotZero() {
        assertEquals(2, onPlates(new Min(), plates(5, null, 2)));
        assertEquals(2, onFields(new Min(), 5, null, 2));
        assertEquals("2", new FunctionMin().applyFunction(new EntityList<>(films(5, null, 2), Film.class), min(tabFilm.colLength())));
    }

    @Test
    void theAverageDoesNotCountTheNulls() {
        assertEquals(3, onPlates(new Avg(), plates(2, null, 4)));
        assertEquals(3, onFields(new Avg(), 2, null, 4));
        assertEquals("3", new FunctionAvg().applyFunction(new EntityList<>(films(2, null, 4), Film.class), avg(tabFilm.colLength())));
    }

    @Test
    void withoutAnyValueTheResultIsNull() {
        Plates onlyNulls = plates((Integer) null);
        assertNull(onPlates(new Max(), onlyNulls));
        assertNull(onPlates(new Min(), onlyNulls));
        assertNull(onPlates(new Avg(), onlyNulls));
        assertNull(onPlates(new Min(), new PlateBuffer()));
        assertNull(onFields(new Avg(), (Integer) null));

        EntityList<Film> noValue = new EntityList<>(films((Integer) null), Film.class);
        assertNull(new FunctionMax().applyFunction(noValue, max(tabFilm.colLength())));
        assertNull(new FunctionMin().applyFunction(noValue, min(tabFilm.colLength())));
        assertNull(new FunctionAvg().applyFunction(noValue, avg(tabFilm.colLength())));
    }
}
