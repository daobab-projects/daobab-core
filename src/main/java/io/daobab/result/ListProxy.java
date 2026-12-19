package io.daobab.result;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.ListIterator;

/**
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public class ListProxy<T> implements List<T> {

    protected Logger log = LoggerFactory.getLogger(this.getClass());

    List<T> entities;

    public ListProxy(List<T> entities) {
        this.entities = entities;
    }

    /**
     * Called after every change made through this list's own methods, for a subclass keeping something derived
     * from the elements (the indexes of {@link EntitiesBufferIndexed}). A change made through an iterator or a
     * sub list view does not call it.
     */
    protected void onModification() {
    }

    @Override
    public int size() {
        return entities.size();
    }

    @Override
    public boolean isEmpty() {
        return entities.isEmpty();
    }

    @Override
    public boolean contains(Object o) {
        return entities.contains(o);
    }

    @Override
    public Iterator<T> iterator() {
        return entities.iterator();
    }

    @Override
    public Object[] toArray() {
        return entities.toArray();
    }

    @Override
    public <T1> T1[] toArray(T1[] ts) {
        return entities.toArray(ts);
    }

    @Override
    public boolean add(T t) {
        boolean changed = entities.add(t);
        onModification();
        return changed;
    }


    @Override
    public boolean remove(Object o) {
        boolean changed = entities.remove(o);
        onModification();
        return changed;
    }

    @Override
    public boolean containsAll(Collection<?> collection) {
        return entities.containsAll(collection);
    }

    @Override
    public boolean addAll(Collection<? extends T> collection) {
        boolean changed = entities.addAll(collection);
        onModification();
        return changed;
    }


    @Override
    public boolean addAll(int i, Collection<? extends T> collection) {
        boolean changed = entities.addAll(i, collection);
        onModification();
        return changed;
    }

    @Override
    public boolean removeAll(Collection<?> collection) {
        //it used to call retainAll, keeping exactly the elements it was asked to remove
        boolean changed = entities.removeAll(collection);
        onModification();
        return changed;
    }

    @Override
    public boolean retainAll(Collection<?> collection) {
        boolean changed = entities.retainAll(collection);
        onModification();
        return changed;
    }

    @Override
    public void clear() {
        entities.clear();
        onModification();
    }

    @Override
    public T get(int i) {
        return entities.get(i);
    }


    @Override
    public T set(int i, T e) {
        T previous = entities.set(i, e);
        onModification();
        return previous;
    }

    @Override
    public void add(int i, T e) {
        entities.add(i, e);
        onModification();
    }

    @Override
    public T remove(int i) {
        T removed = entities.remove(i);
        onModification();
        return removed;
    }

    @Override
    public int indexOf(Object o) {
        return entities.indexOf(o);
    }

    @Override
    public int lastIndexOf(Object o) {
        return entities.lastIndexOf(o);
    }

    @Override
    public ListIterator<T> listIterator() {
        return entities.listIterator();
    }

    @Override
    public ListIterator<T> listIterator(int i) {
        return entities.listIterator(i);
    }

    @Override
    public List<T> subList(int fromIndex, int toIndex) {
        return entities.subList(fromIndex, toIndex);
    }
}
