package io.daobab.benchmark;

import io.daobab.query.base.QueryWhisperer;
import io.daobab.target.buffer.nonheap.NonHeapEntities;
import io.daobab.test.dao.SakilaTables;
import io.daobab.test.dao.table.Film;
import org.openjdk.jmh.annotations.*;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.TimeUnit;

/**
 * The off-heap buffer over 100 000 films: building it, a lookup by the key, a range, a LIKE (no index answers it),
 * an ordered page and reading every row back.
 * <p>
 * Run: {@code mvn -Pbenchmark clean test-compile exec:exec "-Dbenchmark.include=io.daobab.benchmark.NonHeapBenchmark.*"}
 */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@State(Scope.Benchmark)
@Fork(1)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
public class NonHeapBenchmark implements SakilaTables, QueryWhisperer {

    private static final int ROWS = 100_000;

    private List<Film> films;
    private NonHeapEntities<Film> buffer;

    @Setup
    public void setup() {
        Random random = new Random(1);
        films = new ArrayList<>(ROWS);
        Timestamp now = Timestamp.valueOf("2026-01-01 10:00:00");
        for (int i = 1; i <= ROWS; i++) {
            films.add(new Film()
                    .setFilmId(i)
                    .setTitle("Title " + random.nextInt(1_000_000))
                    .setDescription("A description of the film number " + i + ", long enough to be a real one")
                    .setReleaseYear(LocalDateTime.of(1990 + random.nextInt(30), 1, 1, 0, 0))
                    .setLanguageId(1 + random.nextInt(6))
                    .setRentalDuration(3 + random.nextInt(5))
                    .setRentalRate(new BigDecimal("0.99").add(BigDecimal.valueOf(random.nextInt(4))))
                    .setLength(random.nextInt(500))
                    .setReplacementCost(new BigDecimal("19.99"))
                    .setRating(random.nextBoolean() ? "PG" : "R")
                    .setLastUpdate(now));
        }
        buffer = new NonHeapEntities<>(films);
        System.out.println("off-heap bytes: " + buffer.getBufferMemoryUsage());
    }

    @Benchmark
    public int build() {
        return new NonHeapEntities<>(films).size();
    }

    @Benchmark
    public Film findOneById() {
        return buffer.select(tabFilm).where(and().equal(tabFilm.colFilmId(), 50_000)).findOne();
    }

    @Benchmark
    public int rangeOfIds() {
        return buffer.select(tabFilm.colFilmId()).where(and().greater(tabFilm.colFilmId(), 99_000)).findMany().size();
    }

    @Benchmark
    public int likeOnTitle() {
        return buffer.select(tabFilm.colFilmId()).where(and().like(tabFilm.colTitle(), "%99%")).findMany().size();
    }

    @Benchmark
    public int orderByTitleLimit10() {
        return buffer.select(tabFilm).orderAscBy(tabFilm.colTitle()).limitBy(10).findMany().size();
    }

    @Benchmark
    public long readEveryRow() {
        //each row is read: a lazy result would otherwise only be counted
        long sum = 0;
        for (Film film : buffer.select(tabFilm).findMany()) {
            sum += film.getLength() + film.getTitle().length();
        }
        return sum;
    }
}
