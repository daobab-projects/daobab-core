package io.daobab.statement.base;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

public class IdentifierStorageTest {
    String ONE="one";
    String TWO="two";

    @Test
    public void testIdentifiers(){
        IdentifierStorage identifierStorage = new IdentifierStorage();
        String id1 = identifierStorage.getIdentifierFor(ONE);
        String id2 = identifierStorage.getIdentifierFor(TWO);
        Assertions.assertEquals(id1, IdentifierStorage.IDENTIFIER + "1");
        Assertions.assertEquals(id2, IdentifierStorage.IDENTIFIER + "2");

//        identifierStorage.getAllDao().forEach(System.out::println);
    }

    @Test
    public void aSharedStorageCollectsIntoTheOuterList() {
        IdentifierStorage outer = new IdentifierStorage();
        IdentifierStorage inner = new IdentifierStorage();
        outer.addBoundParameter("outer");

        outer.shareParametersWith(inner);
        inner.addBoundParameter("inner");

        Assertions.assertEquals(java.util.List.of("outer", "inner"), outer.getBoundParameters());
    }

    @Test
    public void aCopyForGenerationKeepsTheIdentifiersButNotTheParameters() {
        IdentifierStorage storage = new IdentifierStorage();
        String one = storage.getIdentifierFor(ONE);
        storage.addBoundParameter("value");

        IdentifierStorage copy = storage.copyForGeneration();
        String two = copy.getIdentifierFor(TWO);
        copy.addBoundParameter("copied");

        Assertions.assertEquals(one, copy.getIdentifierFor(ONE));
        Assertions.assertEquals(IdentifierStorage.IDENTIFIER + "2", two, "the copy goes on numbering where it was");
        Assertions.assertEquals(java.util.List.of("copied"), copy.getBoundParameters());
        Assertions.assertEquals(java.util.List.of("value"), storage.getBoundParameters(), "the original is untouched");
        Assertions.assertEquals(java.util.List.of(ONE), storage.getQueryEntities());
    }
}
