package io.daobab.benchmark;

import io.daobab.query.base.QueryWhisperer;
import io.daobab.target.buffer.single.EntityList;
import io.daobab.test.dao.SakilaTables;
import io.daobab.test.dao.table.Film;
import org.openjdk.jmh.annotations.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.TimeUnit;

/**
 * Queries over a heap buffer of 100 000 films: a long IN list, the ordering (a full one, one by a text column, one
 * cut by a limit) and the single-row reads with and without an order.
 * <p>
 * Run: {@code mvn -Pbenchmark clean test-compile exec:exec "-Dbenchmark.include=io.daobab.benchmark.BufferQueryBenchmark.*"}
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@State(Scope.Benchmark)
@Fork(1)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
public class BufferQueryBenchmark implements SakilaTables, QueryWhisperer {

    private static final int ROWS = 100_000;

    private EntityList<Film> buffer;
    private List<Integer> fiveThousandIds;

    @Setup
    public void setup() {
        Random random = new Random(1);
        List<Film> films = new ArrayList<>(ROWS);
        for (int i = 1; i <= ROWS; i++) {
            films.add(new Film()
                    .setFilmId(i)
                    .setTitle("Title " + random.nextInt(1_000_000))
                    .setLength(random.nextInt(500)));
        }
        buffer = new EntityList<>(films, Film.class);
        fiveThousandIds = new ArrayList<>();
        for (int i = 0; i < 5_000; i++) {
            fiveThousandIds.add(i * 17);
        }
    }

    @Benchmark
    public int inFiveThousandValues() {
        return buffer.select(tabFilm).where(and().inFields(tabFilm.colFilmId(), fiveThousandIds)).findMany().size();
    }

    @Benchmark
    public int orderByInteger() {
        return buffer.select(tabFilm).orderAscBy(tabFilm.colLength()).findMany().size();
    }

    @Benchmark
    public int orderByString() {
        return buffer.select(tabFilm).orderAscBy(tabFilm.colTitle()).findMany().size();
    }

    @Benchmark
    public int orderByIntegerLimit10() {
        return buffer.select(tabFilm).orderDescBy(tabFilm.colLength()).limitBy(10).findMany().size();
    }

    @Benchmark
    public Film findOneOrdered() {
        return buffer.select(tabFilm).orderAscBy(tabFilm.colTitle()).findOne();
    }

    @Benchmark
    public Film findOneWithoutOrder() {
        return buffer.select(tabFilm).where(and().greater(tabFilm.colLength(), 10)).findOne();
    }
}
