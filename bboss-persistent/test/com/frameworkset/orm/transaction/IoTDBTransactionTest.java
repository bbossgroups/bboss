package com.frameworkset.orm.transaction;

import com.frameworkset.common.poolman.util.SQLUtil;
import com.frameworkset.iotdb.IoTDBTestFixture;
import com.frameworkset.iotdb.IoTDBTestFixture.TrackingDataSource;
import com.frameworkset.orm.adapter.DBIoTDB;
import com.frameworkset.orm.adapter.DBNone;
import com.frameworkset.orm.annotation.TransactionType;
import org.junit.Test;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class IoTDBTransactionTest {

    @Test
    public void transactionReleasesConnectionWhenIoTDBAdapterRejectsTransaction() throws Exception {
        String dbname = "iotdb_transaction_release_test";
        TrackingDataSource dataSource = new TrackingDataSource();
        IoTDBTestFixture.createIoTDBPool(dbname, dataSource);
        dataSource.resetCounters();
        try {
            JDBCTransaction transaction = new JDBCTransaction(TransactionType.REQUIRED_TRANSACTION);
            try {
                transaction.getConnection(dbname);
                fail("IoTDB transactions must be rejected");
            } catch (TransactionException expected) {
                assertTrue(IoTDBTestFixture.hasCause(expected, SQLFeatureNotSupportedException.class));
            }
            assertEquals(1, dataSource.getConnectionCount());
            assertEquals(1, dataSource.getCloseCount());
        } finally {
            IoTDBTestFixture.removePool(dbname);
        }
    }

    @Test
    public void transactionDoesNotChangeAutoCommitWhenConnectionIsAlreadyManual() throws Exception {
        TrackingDataSource dataSource = new TrackingDataSource();
        dataSource.setDefaultAutoCommit(false);
        Connection connection = dataSource.getConnection();
        try {
            JDBCTransaction transaction = new JDBCTransaction(TransactionType.REQUIRED_TRANSACTION);
            transaction.new TransactionEntity(connection, "test", new DBNone());
            assertEquals(0, dataSource.getDirectSetAutoCommitCount());
        } finally {
            connection.close();
        }
    }

    @Test
    public void transactionStillRejectsIoTDBWhenAutoCommitIsAlreadyManual() throws Exception {
        TrackingDataSource dataSource = new TrackingDataSource();
        dataSource.setDefaultAutoCommit(false);
        Connection connection = dataSource.getConnection();
        try {
            JDBCTransaction transaction = new JDBCTransaction(TransactionType.REQUIRED_TRANSACTION);
            try {
                transaction.new TransactionEntity(connection, "test", new DBIoTDB());
                fail("IoTDB transactions must be rejected even with autoCommit=false");
            } catch (SQLFeatureNotSupportedException expected) {
            }
        } finally {
            connection.close();
        }
    }

    @Test
    public void externalDataSourceIoTDBTransactionIsRejectedAndClosed() throws Exception {
        TrackingDataSource dataSource = new TrackingDataSource();
        JDBCTransaction transaction = new JDBCTransaction(TransactionType.REQUIRED_TRANSACTION);
        try {
            transaction.getConnectionFromDS(dataSource);
            fail("IoTDB transactions through an external DataSource must be rejected");
        } catch (TransactionException expected) {
            assertTrue(IoTDBTestFixture.hasCause(expected, SQLFeatureNotSupportedException.class));
        }
        assertEquals(1, dataSource.getCloseCount());
    }

    @Test
    public void sqlUtilExternalDataSourceIoTDBTransactionIsRejectedAndClosed() throws Exception {
        TrackingDataSource dataSource = new TrackingDataSource();
        TransactionManager transactionManager = new TransactionManager();
        transactionManager.begin();
        try {
            try {
                SQLUtil.getConectionFromDatasource(dataSource);
                fail("SQLUtil must reject IoTDB transactions through an external DataSource");
            } catch (SQLException expected) {
                assertTrue(IoTDBTestFixture.hasCause(expected, SQLFeatureNotSupportedException.class));
            }
            assertEquals(1, dataSource.getCloseCount());
        } finally {
            transactionManager.release();
        }
        assertNull(TransactionManager.getTransaction());
    }
}
