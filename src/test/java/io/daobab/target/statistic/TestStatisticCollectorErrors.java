package io.daobab.target.statistic;

import io.daobab.target.statistic.dictionary.CallStatus;
import org.junit.jupiter.api.Test;

import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * A failed procedure call has no response date: recording its error used to throw a NullPointerException, which
 * replaced the SQL error the caller of callProcedure should get.
 */
class TestStatisticCollectorErrors {

    @Test
    void aFailedProcedureCallIsRecordedAsAnError() {
        StatisticCollectorImpl collector = new StatisticCollectorImpl();
        String identifier = collector.sendProcedure("missing_procedure");

        assertDoesNotThrow(() -> collector.errorProcedure("missing_procedure", identifier, "call missing_procedure()",
                new SQLException("procedure not found")));

        assertEquals(CallStatus.ERROR, collector.get(identifier).getStatus());
        assertEquals("procedure not found", collector.get(identifier).getErrorDesc());
        assertNotNull(collector.get(identifier).getResponseDate());
        assertNotNull(collector.get(identifier).getExecutionTime());
    }

    @Test
    void aSuccessfulProcedureCallIsRecordedAsReceived() {
        //the record is immutable: the setters used to be called for their side effect, which they do not have
        StatisticCollectorImpl collector = new StatisticCollectorImpl();
        String identifier = collector.sendProcedure("some_procedure");

        collector.receivedProcedure("some_procedure", identifier, "call some_procedure()", 1);

        assertEquals(CallStatus.RECEIVED, collector.get(identifier).getStatus());
        assertEquals("some_procedure", collector.get(identifier).getProcedureName());
        assertEquals("call some_procedure()", collector.get(identifier).getSqlQuery());
        assertNotNull(collector.get(identifier).getResponseDate());
        assertNotNull(collector.get(identifier).getExecutionTime());
    }
}
