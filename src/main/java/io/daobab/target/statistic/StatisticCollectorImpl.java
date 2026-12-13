package io.daobab.target.statistic;

import io.daobab.error.DaobabException;
import io.daobab.parser.ParserGeneral;
import io.daobab.query.base.Query;
import io.daobab.query.base.QueryType;
import io.daobab.query.base.StatisticQuery;
import io.daobab.target.buffer.single.Entities;
import io.daobab.target.buffer.single.EntityList;
import io.daobab.target.statistic.dictionary.CallStatus;
import io.daobab.target.statistic.table.StatisticRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public class StatisticCollectorImpl extends LinkedHashMap<String, StatisticRecord> implements StatisticCollector, ParserGeneral {

    private final String lineSep = System.getProperty("line.separator");
    private final boolean ignoreSuccessful = false;
    protected transient Logger log = LoggerFactory.getLogger(this.getClass().getName());
    private int bufferSize = 500;
    private long ignoreBelowMilliseconds = 0;

    // A StatisticRecord is an immutable Table: every setter returns a new record and leaves the one it was called
    // on untouched. The collector used to call the setters for their side effect only, so a record never got past
    // its first state (no status, response date nor execution time), and a procedure call failing on the database
    // got a NullPointerException out of the missing response date instead of its SQL error.

    @Override
    public void send(StatisticQuery query) {
        if (ignoreSuccessful) {
            return;
        }
        if (query.getIdentifier() == null) {
            query.setIdentifier(generateIdentifier());
        }
        StatisticRecord statisticRecord = new StatisticRecord(query.getIdentifier())
                .setId(query.getIdentifier())
                .setRequestDate(toCurrentTimestamp())
                .setRelatedEntity(query.getEntityName())
                .setRequestType(query.getQueryType())
                .setStatus(CallStatus.SEND);

        put(query.getIdentifier(), statisticRecord);
    }

    @Override
    public void received(StatisticQuery query, Integer result) {
        if (ignoreSuccessful) {
            return;
        }
        if (query.getIdentifier() == null) {
            query.setIdentifier(generateIdentifier());
        }
        StatisticRecord statisticRecord = recordOf(query.getIdentifier())
                .setResponseDate(toCurrentTimestamp())
                .setStatus(CallStatus.RECEIVED);
        if (query.getSentQuery() != null) {
            statisticRecord = statisticRecord.setSqlQuery(query.getSentQuery().replaceAll(lineSep, ""));
        }
        store(query.getIdentifier(), statisticRecord);
    }

    @Override
    public void error(StatisticQuery query, Throwable result) {
        if (query.getIdentifier() == null) {
            query.setIdentifier(generateIdentifier());
        }
        StatisticRecord statisticRecord = recordOf(query.getIdentifier())
                .setResponseDate(toCurrentTimestamp())
                .setStatus(CallStatus.ERROR)
                .setErrorDesc(causeOf(result));
        store(query.getIdentifier(), statisticRecord);
    }

    @Override
    public String sendProcedure(String procedureName) {
        if (ignoreSuccessful) {
            return "";
        }

        String identifier = generateIdentifier();
        StatisticRecord statisticRecord = new StatisticRecord(identifier)
                .setId(identifier)
                .setRequestDate(toCurrentTimestamp())
                .setProcedureName(procedureName)
                .setRequestType(QueryType.PROCEDURE)
                .setStatus(CallStatus.SEND);

        put(identifier, statisticRecord);

        return identifier;
    }

    @Override
    public void receivedProcedure(String procedureName, String identifier, String query, Integer result) {
        if (ignoreSuccessful) {
            return;
        }
        StatisticRecord statisticRecord = procedureRecordOf(procedureName, identifier)
                .setResponseDate(toCurrentTimestamp())
                .setStatus(CallStatus.RECEIVED);
        if (query != null) {
            statisticRecord = statisticRecord.setSqlQuery(query.replaceAll(lineSep, ""));
        }
        store(identifier, statisticRecord);
    }

    @Override
    public void errorProcedure(String procedureName, String identifier, String query, Throwable result) {
        StatisticRecord statisticRecord = procedureRecordOf(procedureName, identifier)
                .setResponseDate(toCurrentTimestamp())
                .setStatus(CallStatus.ERROR)
                .setErrorDesc(causeOf(result));
        if (query != null) {
            statisticRecord = statisticRecord.setSqlQuery(query.replaceAll(lineSep, ""));
        }
        store(identifier, statisticRecord);
    }

    /** The record sent under the identifier, or a new one when it is unknown (e.g. evicted from the buffer). */
    private StatisticRecord recordOf(String identifier) {
        StatisticRecord statisticRecord = get(identifier);
        return statisticRecord != null ? statisticRecord : new StatisticRecord(identifier).setId(identifier);
    }

    private StatisticRecord procedureRecordOf(String procedureName, String identifier) {
        StatisticRecord statisticRecord = get(identifier);
        if (statisticRecord != null) {
            return statisticRecord;
        }
        return new StatisticRecord(identifier)
                .setId(identifier)
                .setRequestDate(toCurrentTimestamp())
                .setProcedureName(procedureName)
                .setRequestType(QueryType.PROCEDURE);
    }

    /** Puts the updated record back, or drops it when the call was quicker than the configured threshold. */
    private void store(String identifier, StatisticRecord statisticRecord) {
        long executionTime = getExecutionTime(statisticRecord);
        if (executionTime < ignoreBelowMilliseconds) {
            remove(identifier);
            return;
        }
        put(identifier, statisticRecord.setExecutionTime(executionTime));
    }

    private static String causeOf(Throwable result) {
        if (result instanceof DaobabException daobabException) {
            return daobabException.getStatusDesc();
        }
        return result.getMessage();
    }

    private long getExecutionTime(StatisticRecord statisticRecord) {
        if (statisticRecord == null || statisticRecord.getResponseDate() == null || statisticRecord.getRequestDate() == null) {
            return 0;
        }
        return statisticRecord.getResponseDate().getTime() - statisticRecord.getRequestDate().getTime();
    }


    public Entities<StatisticRecord> getTarget() {
        EntityList<StatisticRecord> rv = new EntityList<>(new ArrayList<>(values()), StatisticRecord.class);
        rv.enableStatisticCollecting(false);
        return rv;
    }

    public String generateIdentifier() {
        return UUID.randomUUID().toString();
    }

    public int getBufferSize() {
        return bufferSize;
    }

    public void setBufferSize(int bufferSize) {
        this.bufferSize = bufferSize;
    }

    @Override
    public boolean ignoreSuccessful(boolean ignore) {
        return ignoreSuccessful;
    }

    @Override
    public void ignoreExecutionTimeBelow(long milliseconds) {
        ignoreBelowMilliseconds = milliseconds > 0 ? milliseconds : 0;
    }

    @Override
    protected boolean removeEldestEntry(Map.Entry<String, StatisticRecord> eldest) {
        return size() > bufferSize;
    }

    @Override
    public Logger getLog() {
        return log;
    }
}
