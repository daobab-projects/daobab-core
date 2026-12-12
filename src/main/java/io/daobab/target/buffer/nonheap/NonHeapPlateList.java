package io.daobab.target.buffer.nonheap;

import io.daobab.error.TargetDoesNotSupport;
import io.daobab.model.Plate;
import io.daobab.model.TableColumn;

import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.ListIterator;

/**
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
class NonHeapPlateList implements List<Plate> {

    private final NonHeapBuffer<?> buffer;
    private final List<Integer> pointerList;
    private final Collection<TableColumn> chosenColumns;

    public NonHeapPlateList(NonHeapBuffer<?> buffer, List<Integer> pointerList, Collection<TableColumn> chosenColumns) {
        this.buffer = buffer;
        this.pointerList = pointerList;
        this.chosenColumns = chosenColumns;
    }

    @Override
    public int size() {
        return pointerList.size();
    }

    @Override
    public boolean isEmpty() {
        return pointerList.isEmpty();
    }

    @Override
    public boolean contains(Object o) {
        return false;
    }

    @Override
    public Iterator<Plate> iterator() {
        return new Iterator<Plate>() {
            private final Iterator<Integer> iter = pointerList.iterator();

            @Override
            public boolean hasNext() {
                return iter.hasNext();
            }

            @Override
            public Plate next() {
                return buffer.getPlate(iter.next(), chosenColumns);
            }

            @Override
            public void remove() {
                throw new UnsupportedOperationException("no changes allowed");
            }
        };
    }


    @Override
    public Object[] toArray() {
        throw new TargetDoesNotSupport();
    }

    @Override
    public <T> T[] toArray(T[] ts) {
        throw new TargetDoesNotSupport();
    }

    @Override
    public boolean add(Plate e) {
        throw new TargetDoesNotSupport();
    }

    @Override
    public boolean remove(Object o) {
        throw new TargetDoesNotSupport();
    }

    @Override
    public boolean containsAll(Collection<?> collection) {
        throw new TargetDoesNotSupport();
    }

    @Override
    public boolean addAll(Collection<? extends Plate> collection) {
        throw new TargetDoesNotSupport();
    }

    @Override
    public boolean addAll(int i, Collection<? extends Plate> collection) {
        throw new TargetDoesNotSupport();
    }

    @Override
    public boolean removeAll(Collection<?> collection) {
        throw new TargetDoesNotSupport();
    }

    @Override
    public boolean retainAll(Collection<?> collection) {
        throw new TargetDoesNotSupport();
    }

    @Override
    public void clear() {
        throw new TargetDoesNotSupport();
    }

    @Override
    public Plate get(int i) {
        //the i-th row of the result, not the buffer's i-th row (getFirst() of a findOne returned the buffer's first row)
        return buffer.getPlate(pointerList.get(i), chosenColumns);
    }

    @Override
    public Plate set(int i, Plate e) {
        throw new TargetDoesNotSupport();
    }

    @Override
    public void add(int i, Plate e) {
        throw new TargetDoesNotSupport();
    }

    @Override
    public Plate remove(int i) {
        throw new TargetDoesNotSupport();
    }

    @Override
    public int indexOf(Object o) {
        throw new TargetDoesNotSupport();
    }

    @Override
    public int lastIndexOf(Object o) {
        throw new TargetDoesNotSupport();
    }

    @Override
    public ListIterator<Plate> listIterator() {
        throw new TargetDoesNotSupport();
    }

    @Override
    public ListIterator<Plate> listIterator(int i) {
        throw new TargetDoesNotSupport();
    }

    @Override
    public List<Plate> subList(int i, int i1) {
        throw new TargetDoesNotSupport();
    }


}
