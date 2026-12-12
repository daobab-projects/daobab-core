package io.daobab.target.buffer.nonheap.index;


import io.daobab.statement.condition.Operator;


/**
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public interface BitBufferIndexBase<F> {

    Integer[] filter(Operator operator, F... keys);

    Integer[] filter(Operator operator, Object key);

    Integer[] filterNegative(Operator operator, Object key1);

    /**
     * Whether {@link #filter(Operator, Object)} answers the operator; a condition with any other operator is left to
     * the row predicates.
     */
    boolean supports(Operator operator);


    void addValue(F value, int pointer);

    boolean removeValue(F value, int pointer);

}
