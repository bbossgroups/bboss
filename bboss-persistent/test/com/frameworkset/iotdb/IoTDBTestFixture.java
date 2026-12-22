package com.frameworkset.iotdb;

import com.frameworkset.common.poolman.util.DatasourceConfig;
import com.frameworkset.common.poolman.util.JDBCPool;
import com.frameworkset.common.poolman.util.JDBCPoolMetaData;
import com.frameworkset.common.poolman.util.SQLManager;

import javax.sql.DataSource;
import java.io.PrintWriter;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Statement;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Logger;

/**
 * Test doubles for the parts of an IoTDB JDBC DataSource used by bboss.
 */
public final class IoTDBTestFixture {

    public static final String IOTDB_DRIVER = "org.apache.iotdb.jdbc.IoTDBDriver";
    public static final String IOTDB_URL =
            "jdbc:iotdb://127.0.0.1:6667/test?sql_dialect=table";

    private IoTDBTestFixture() {
    }

    public static JDBCPool createIoTDBPool(String dbname, DataSource dataSource) {
        JDBCPoolMetaData metadata = new JDBCPoolMetaData();
        metadata.setDbname(dbname);
        metadata.setDbtype("iotdb");
        metadata.setDriver(IOTDB_DRIVER);
        metadata.setURL(IOTDB_URL);
        metadata.setUserName("root");
        metadata.setPassword("root");
        metadata.setJNDIName("");
        metadata.setEnablejta(false);
        metadata.setLoadmetadata("false");

        DatasourceConfig datasourceConfig = new DatasourceConfig();
        datasourceConfig.setDataSource(dataSource);
        return SQLManager.getInstance().createPool(metadata, datasourceConfig);
    }

    public static void removePool(String dbname) {
        JDBCPool pool = SQLManager.getInstance().getPoolIfExist(dbname, true);
        if (pool != null) {
            try {
                pool.stopPool();
            } catch (Exception ignored) {
            }
        }
    }

    public static boolean hasCause(Throwable throwable, Class<? extends Throwable> type) {
        Throwable current = throwable;
        while (current != null) {
            if (type.isInstance(current)) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    /**
     * DataSource returning proxy connections that behave like the IoTDB JDBC
     * driver: direct setAutoCommit/commit/rollback calls are no-ops, while
     * close() returns a connection to the caller.
     */
    public static class TrackingDataSource implements DataSource {

        private final AtomicInteger connectionCount = new AtomicInteger();
        private final AtomicInteger closeCount = new AtomicInteger();
        private final AtomicInteger statementCount = new AtomicInteger();
        private final AtomicInteger prepareStatementCount = new AtomicInteger();
        private final AtomicInteger batchAddCount = new AtomicInteger();
        private final AtomicInteger batchExecutionCount = new AtomicInteger();
        private final AtomicInteger directSetAutoCommitCount = new AtomicInteger();
        private final AtomicInteger directCommitCount = new AtomicInteger();
        private final AtomicInteger directRollbackCount = new AtomicInteger();
        private volatile boolean defaultAutoCommit = true;

        public void setDefaultAutoCommit(boolean defaultAutoCommit) {
            this.defaultAutoCommit = defaultAutoCommit;
        }

        public void resetCounters() {
            connectionCount.set(0);
            closeCount.set(0);
            statementCount.set(0);
            prepareStatementCount.set(0);
            batchAddCount.set(0);
            batchExecutionCount.set(0);
            directSetAutoCommitCount.set(0);
            directCommitCount.set(0);
            directRollbackCount.set(0);
        }

        public int getConnectionCount() {
            return connectionCount.get();
        }

        public int getCloseCount() {
            return closeCount.get();
        }

        public int getStatementCount() {
            return statementCount.get();
        }

        public int getPrepareStatementCount() {
            return prepareStatementCount.get();
        }

        public int getBatchAddCount() {
            return batchAddCount.get();
        }

        public int getBatchExecutionCount() {
            return batchExecutionCount.get();
        }

        public int getDirectSetAutoCommitCount() {
            return directSetAutoCommitCount.get();
        }

        public int getDirectCommitCount() {
            return directCommitCount.get();
        }

        public int getDirectRollbackCount() {
            return directRollbackCount.get();
        }

        @Override
        public Connection getConnection() throws SQLException {
            connectionCount.incrementAndGet();
            return newConnection();
        }

        @Override
        public Connection getConnection(String username, String password) throws SQLException {
            return getConnection();
        }

        @Override
        public PrintWriter getLogWriter() throws SQLException {
            return null;
        }

        @Override
        public void setLogWriter(PrintWriter out) throws SQLException {
        }

        @Override
        public void setLoginTimeout(int seconds) throws SQLException {
        }

        @Override
        public int getLoginTimeout() throws SQLException {
            return 0;
        }

        @Override
        public Logger getParentLogger() throws SQLFeatureNotSupportedException {
            return Logger.getGlobal();
        }

        @Override
        public <T> T unwrap(Class<T> iface) throws SQLException {
            if (iface.isInstance(this)) {
                return iface.cast(this);
            }
            throw new SQLException("Not a wrapper for " + iface.getName());
        }

        @Override
        public boolean isWrapperFor(Class<?> iface) throws SQLException {
            return iface.isInstance(this);
        }

        private Connection newConnection() {
            final DatabaseMetaData metaData = newMetaData();
            final AtomicBoolean closed = new AtomicBoolean();
            final Connection[] connectionHolder = new Connection[1];

            InvocationHandler handler = new InvocationHandler() {
                @Override
                public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                    String name = method.getName();
                    if ("getAutoCommit".equals(name)) {
                        return defaultAutoCommit;
                    }
                    if ("setAutoCommit".equals(name)) {
                        directSetAutoCommitCount.incrementAndGet();
                        return null;
                    }
                    if ("commit".equals(name)) {
                        directCommitCount.incrementAndGet();
                        return null;
                    }
                    if ("rollback".equals(name)) {
                        directRollbackCount.incrementAndGet();
                        return null;
                    }
                    if ("close".equals(name)) {
                        if (closed.compareAndSet(false, true)) {
                            closeCount.incrementAndGet();
                        }
                        return null;
                    }
                    if ("isClosed".equals(name)) {
                        return closed.get();
                    }
                    if ("getMetaData".equals(name)) {
                        return metaData;
                    }
                    if ("createStatement".equals(name)) {
                        statementCount.incrementAndGet();
                        return newStatement(connectionHolder[0], false);
                    }
                    if ("prepareStatement".equals(name)) {
                        prepareStatementCount.incrementAndGet();
                        return (PreparedStatement) newStatement(connectionHolder[0], true);
                    }
                    if ("isValid".equals(name)) {
                        return true;
                    }
                    if ("getSchema".equals(name)) {
                        return "test";
                    }
                    if ("getCatalog".equals(name)) {
                        return "test";
                    }
                    if ("getTransactionIsolation".equals(name)) {
                        return Connection.TRANSACTION_NONE;
                    }
                    if ("getHoldability".equals(name)) {
                        return ResultSet.HOLD_CURSORS_OVER_COMMIT;
                    }
                    if ("getTypeMap".equals(name)) {
                        return java.util.Collections.emptyMap();
                    }
                    if ("getClientInfo".equals(name)) {
                        if (method.getReturnType() == java.util.Properties.class) {
                            return new java.util.Properties();
                        }
                        return null;
                    }
                    if ("nativeSQL".equals(name)) {
                        return args[0];
                    }
                    if ("toString".equals(name)) {
                        return "IoTDB test connection";
                    }
                    if ("hashCode".equals(name)) {
                        return System.identityHashCode(proxy);
                    }
                    if ("equals".equals(name)) {
                        return proxy == args[0];
                    }
                    return defaultValue(method.getReturnType());
                }
            };
            Connection connection = (Connection) Proxy.newProxyInstance(
                    IoTDBTestFixture.class.getClassLoader(),
                    new Class[]{Connection.class}, handler);
            connectionHolder[0] = connection;
            return connection;
        }

        private DatabaseMetaData newMetaData() {
            InvocationHandler handler = new InvocationHandler() {
                @Override
                public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                    String name = method.getName();
                    if ("getDriverName".equals(name)) {
                        return IOTDB_DRIVER;
                    }
                    if ("getURL".equals(name)) {
                        return IOTDB_URL;
                    }
                    if ("getDatabaseProductName".equals(name)) {
                        return "IoTDB";
                    }
                    if ("getDatabaseProductVersion".equals(name)) {
                        return "2.0.10";
                    }
                    if ("getDriverVersion".equals(name)) {
                        return "2.0.10";
                    }
                    if ("supportsTransactions".equals(name)) {
                        return false;
                    }
                    if ("supportsTransactionIsolationLevel".equals(name)) {
                        return false;
                    }
                    if ("toString".equals(name)) {
                        return "IoTDB test database metadata";
                    }
                    if ("hashCode".equals(name)) {
                        return System.identityHashCode(proxy);
                    }
                    if ("equals".equals(name)) {
                        return proxy == args[0];
                    }
                    return defaultValue(method.getReturnType());
                }
            };
            return (DatabaseMetaData) Proxy.newProxyInstance(
                    IoTDBTestFixture.class.getClassLoader(),
                    new Class[]{DatabaseMetaData.class}, handler);
        }

        private Statement newStatement(final Connection connection, final boolean prepared) {
            final AtomicInteger batchSize = new AtomicInteger();
            final AtomicBoolean closed = new AtomicBoolean();
            InvocationHandler handler = new InvocationHandler() {
                @Override
                public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                    String name = method.getName();
                    if ("addBatch".equals(name)) {
                        batchAddCount.incrementAndGet();
                        batchSize.incrementAndGet();
                        return null;
                    }
                    if ("executeBatch".equals(name)) {
                        batchExecutionCount.incrementAndGet();
                        int[] counts = new int[batchSize.get()];
                        for (int i = 0; i < counts.length; i++) {
                            counts[i] = 1;
                        }
                        return counts;
                    }
                    if ("getConnection".equals(name)) {
                        return connection;
                    }
                    if ("close".equals(name)) {
                        closed.set(true);
                        return null;
                    }
                    if ("isClosed".equals(name)) {
                        return closed.get();
                    }
                    if ("getUpdateCount".equals(name)) {
                        return -1;
                    }
                    if ("toString".equals(name)) {
                        return prepared ? "IoTDB test prepared statement" : "IoTDB test statement";
                    }
                    if ("hashCode".equals(name)) {
                        return System.identityHashCode(proxy);
                    }
                    if ("equals".equals(name)) {
                        return proxy == args[0];
                    }
                    return defaultValue(method.getReturnType());
                }
            };
            Class<?> statementType = prepared ? PreparedStatement.class : Statement.class;
            return (Statement) Proxy.newProxyInstance(
                    IoTDBTestFixture.class.getClassLoader(),
                    new Class[]{statementType}, handler);
        }

        private static Object defaultValue(Class<?> returnType) {
            if (!returnType.isPrimitive()) {
                return null;
            }
            if (returnType == boolean.class) {
                return false;
            }
            if (returnType == char.class) {
                return '\0';
            }
            if (returnType == byte.class) {
                return (byte) 0;
            }
            if (returnType == short.class) {
                return (short) 0;
            }
            if (returnType == int.class) {
                return 0;
            }
            if (returnType == long.class) {
                return 0L;
            }
            if (returnType == float.class) {
                return 0F;
            }
            if (returnType == double.class) {
                return 0D;
            }
            return null;
        }
    }
}
