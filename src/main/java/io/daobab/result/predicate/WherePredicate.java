package io.daobab.result.predicate;

import java.util.function.Predicate;

/**
 * A test of a row, or of a row's value, by a WHERE clause or one of its conditions.
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public interface WherePredicate<O> extends Predicate<O> {
}
