package com.frameworkset.common.poolman;

import com.frameworkset.iotdb.IoTDBTestFixture;
import com.frameworkset.iotdb.IoTDBTestFixture.TrackingDataSource;
import org.junit.Test;

import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class IoTDBBatchTransactionTest {

    @Test
    public void executeBatchWithTransactionRejectsIoTDBBeforeExecutingSql() throws Exception {
        String dbname = "iotdb_batch_transaction_test";
        TrackingDataSource dataSource = new TrackingDataSource();
        IoTDBTestFixture.createIoTDBPool(dbname, dataSource);
        dataSource.resetCounters();
        try {
            DBUtil dbUtil = new DBUtil();
            dbUtil.addBatch("insert into readings(time, site, temperature) values(1, 'a', 20)");
            dbUtil.addBatch("insert into readings(time, site, temperature) values(2, 'a', 21)");
            try {
                dbUtil.executeBatch(dbname, true);
                fail("IoTDB batch transactions must be rejected");
            } catch (SQLException expected) {
                assertTrue(IoTDBTestFixture.hasCause(expected, SQLFeatureNotSupportedException.class));
            }
            assertEquals(0, dataSource.getBatchExecutionCount());
            assertEquals(0, dataSource.getDirectSetAutoCommitCount());
        } finally {
            IoTDBTestFixture.removePool(dbname);
        }
    }

    @Test
    public void executeBatchWithoutTransactionStillExecutesSql() throws Exception {
        String dbname = "iotdb_batch_no_transaction_test";
        TrackingDataSource dataSource = new TrackingDataSource();
        IoTDBTestFixture.createIoTDBPool(dbname, dataSource);
        dataSource.resetCounters();
        try {
            DBUtil dbUtil = new DBUtil();
            dbUtil.addBatch("insert into readings(time, site, temperature) values(1, 'a', 20)");
            dbUtil.addBatch("insert into readings(time, site, temperature) values(2, 'a', 21)");
            Object[] result = dbUtil.executeBatch(dbname, false);
            assertEquals(2, result.length);
            assertEquals(1, dataSource.getBatchExecutionCount());
            assertEquals(1, dataSource.getCloseCount());
            assertEquals(0, dataSource.getDirectSetAutoCommitCount());
            assertEquals(0, dataSource.getDirectCommitCount());
        } finally {
            IoTDBTestFixture.removePool(dbname);
        }
    }
}
