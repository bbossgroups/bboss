/*
 *  Copyright 2008 biaoping.yin
 *
 *  Licensed under the Apache License, Version 2.0 (the "License");
 *  you may not use this file except in compliance with the License.
 *  You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */
package com.frameworkset.orm.adapter;

import org.junit.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLFeatureNotSupportedException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.TimeZone;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class TestDBIoTDB {

    @Test
    public void testFactoryRegistration() throws Exception {
        DB byType = DBFactory.create(DBFactory.DBIoTDB);
        assertTrue(byType instanceof DBIoTDB);
        assertEquals("iotdb", byType.getDBTYPE());

        DB byDriver = DBFactory.create("org.apache.iotdb.jdbc.IoTDBDriver");
        assertTrue(byDriver instanceof DBIoTDB);
        assertEquals("iotdb", byDriver.getDBTYPE());
    }

    @Test
    public void testPaginationSql() {
        DBIoTDB db = new DBIoTDB();

        DB.PagineSql page = db.getDBPagineSql("select * from t order by time", 20L, 10, true);
        assertEquals("select * from t order by time offset ? limit ?", page.getSql());
        assertEquals(20L, page.getStart());
        assertEquals(10L, page.getEnd());
        assertEquals(20L, page.getOffset());
        assertEquals(10, page.getMaxsize());
        assertTrue(page.isPrepared());
        assertTrue(page.isRebuilded());

        page = db.getDBPagineSql("select * from t", 20L, 10, false);
        assertEquals("select * from t offset 20 limit 10", page.getSql());
        assertFalse(page.isPrepared());

        page = db.getDBPagineSql("select * from t", 20L, 10, true, "order by time");
        assertEquals("select * from t order by time offset ? limit ?", page.getSql());

        page = db.getDBPagineSql("select * from t", 20L, 10, false, "order by time");
        assertEquals("select * from t order by time offset 20 limit 10", page.getSql());

        assertEquals("select * from t offset ? limit ?", db.getStringPagineSql("select * from t"));
        assertEquals("select * from t order by time offset ? limit ?",
                db.getStringPagineSql("select * from t", "order by time"));
        assertEquals("SELECT time, device from   db.t order by time offset ? limit ?",
                db.getStringPagineSql("db", "t", "time", "time, device", "order by time"));
        assertEquals(DB.LIMIT_STYLE_POSTGRES, db.getLimitStyle());
        assertTrue(db.supportsNativeLimit());
        assertTrue(db.supportsNativeOffset());
    }

    @Test
    public void testResetPosition() throws Exception {
        final long[] values = new long[2];
        final int[] indexes = new int[2];
        final int[] count = new int[]{0};
        PreparedStatement statement = (PreparedStatement) Proxy.newProxyInstance(
                TestDBIoTDB.class.getClassLoader(),
                new Class[]{PreparedStatement.class},
                new InvocationHandler() {
                    @Override
                    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                        if ("setLong".equals(method.getName())) {
                            int i = count[0]++;
                            indexes[i] = ((Integer) args[0]).intValue();
                            values[i] = ((Long) args[1]).longValue();
                            return null;
                        }
                        if ("toString".equals(method.getName())) {
                            return "PreparedStatementStub";
                        }
                        if ("hashCode".equals(method.getName())) {
                            return System.identityHashCode(proxy);
                        }
                        if ("equals".equals(method.getName())) {
                            return proxy == args[0];
                        }
                        return null;
                    }
                });

        new DBIoTDB().resetPostion(statement, 3, 4, 20L, 10);

        assertEquals(2, count[0]);
        assertEquals(3, indexes[0]);
        assertEquals(4, indexes[1]);
        assertEquals(20L, values[0]);
        assertEquals(10L, values[1]);
    }

    @Test
    public void testDateLiteral() throws Exception {
        TimeZone original = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
            DBIoTDB db = new DBIoTDB();
            Date date = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS").parse("2024-01-02 03:04:05.678");

            assertEquals("'2024-01-02 03:04:05.678'", db.getDateString(date));
            assertEquals("'2024-01-02 03:04:05.678'", db.to_date(date));
            assertEquals("'2024-01-02'", db.to_date(date, "yyyy-MM-dd"));
            assertEquals("'2024-01-02 03:04:05'", db.to_date(date, "yyyy-MM-dd HH:mm:ss"));
            assertEquals("'2024-01-02 03:04:05.678'", db.getDateString("2024-01-02 03:04:05.678"));
            assertEquals("'2024-01-02 03:04:05.1'", db.getDateString("2024-01-02 03:04:05.1"));
            assertEquals("'2024-01-02 03:04:05.123456'", db.getDateString("2024-01-02 03:04:05.123456"));
            assertEquals("'2024-01-02 03:04:05.123456789'",
                    db.getDateString("2024-01-02 03:04:05.123456789"));
            assertEquals("'2024-01-02 03:04:05'", db.getDateString("2024-01-02 03:04:05"));
            assertEquals("'2024-01-02'", db.getDateString("2024-01-02"));
            assertEquals("'2024-01-02'", db.getDateString("2024-01-02", "yyyy-MM-dd"));
            assertEquals("'2024-01-02 03:04:05.1'",
                    db.getDateString("2024-01-02 03:04:05.1", "yyyy-MM-dd HH:mm:ss.SSS"));
            assertEquals("'2024-01-02T03:04:05Z'", db.getDateString("2024-01-02T03:04:05Z"));
            assertEquals("'2024-01-02T03:04:05+08:00'",
                    db.getDateString("2024-01-02T03:04:05+08:00"));
            assertEquals("'2024-01-02 03:04:05.678'", db.filedToDateFunction("2024-01-02 03:04:05.678"));
            assertInvalidDate(db, "literals");
            assertInvalidDate(db, "2024-02-30 03:04:05");
            assertInvalidDate(db, "2024-01-02 03:04:05.1234567890");
            assertInvalidDate(db, "2024-01-02 03:04:05 trailing");
            try {
                db.getDateString("2024-01-02 03:04:05.123456", "yyyy-MM-dd HH:mm:ss.SSS");
                fail("more than millisecond precision must not be silently accepted for an SSS format");
            } catch (IllegalArgumentException expected) {
            }
            assertNull(db.getDateString((Date) null));
            assertNull(db.getDateString((String) null));
        } finally {
            TimeZone.setDefault(original);
        }
    }

    private void assertInvalidDate(DBIoTDB db, String value) {
        try {
            db.to_date(value);
            fail("Expected an invalid date error for " + value);
        } catch (IllegalArgumentException expected) {
        }
    }

    @Test
    public void testPrepareStatementUsesSimpleOverload() throws Exception {
        final PreparedStatement prepared = (PreparedStatement) Proxy.newProxyInstance(
                TestDBIoTDB.class.getClassLoader(),
                new Class[]{PreparedStatement.class},
                new InvocationHandler() {
                    @Override
                    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                        if ("toString".equals(method.getName())) {
                            return "PreparedStatementStub";
                        }
                        if ("hashCode".equals(method.getName())) {
                            return System.identityHashCode(proxy);
                        }
                        if ("equals".equals(method.getName())) {
                            return proxy == args[0];
                        }
                        return null;
                    }
                });

        final int[] calls = new int[2];
        Connection connection = (Connection) Proxy.newProxyInstance(
                TestDBIoTDB.class.getClassLoader(),
                new Class[]{Connection.class},
                new InvocationHandler() {
                    @Override
                    public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
                        if ("prepareStatement".equals(method.getName())) {
                            if (args.length == 1) {
                                calls[0]++;
                                return prepared;
                            }
                            if (args.length == 3) {
                                calls[1]++;
                                throw new AssertionError("the scroll/cursor prepareStatement overload must not be used");
                            }
                        }
                        if ("toString".equals(method.getName())) {
                            return "ConnectionStub";
                        }
                        if ("hashCode".equals(method.getName())) {
                            return System.identityHashCode(proxy);
                        }
                        if ("equals".equals(method.getName())) {
                            return proxy == args[0];
                        }
                        return null;
                    }
                });

        PreparedStatement result = new DBIoTDB().prepareStatement(connection,
                "select time, device, value from device_data", ResultSet.TYPE_FORWARD_ONLY,
                ResultSet.CONCUR_READ_ONLY);

        assertSame(prepared, result);
        assertEquals(1, calls[0]);
        assertEquals(0, calls[1]);
    }

    @Test
    public void testDialectCharacteristics() throws Exception {
        DBIoTDB db = new DBIoTDB();

        assertEquals("abc", db.toUpperCase("abc"));
        assertEquals("abc", db.ignoreCase("abc"));
        assertEquals(IDMethod.NO_ID_METHOD, db.getIDMethodType());
        assertNull(db.getIDMethodSQL("t"));
        assertFalse(db.neadGetGenerateKeys());
        assertEquals("true", db.getBooleanString(Boolean.TRUE));
        assertEquals("false", db.getBooleanString(Boolean.FALSE));
        assertEquals("false", db.getBooleanString(null));
        assertEquals("now()", db.sysdate());
        assertEquals("concat(a, b)", db.concat("a", "b"));
        assertEquals("", db.concat());
        db.lockTable(null, "t");
        db.unlockTable(null, "t");
    }

    @Test
    public void testTransactionsUnsupported() throws Exception {
        DBIoTDB db = new DBIoTDB();
        assertFalse(db.supportsTransactions());
        try {
            db.setAutoCommit(null, false);
            fail("transactions must be rejected");
        } catch (SQLFeatureNotSupportedException expected) {
        }
        try {
            db.commit(null);
            fail("transactions must be rejected");
        } catch (SQLFeatureNotSupportedException expected) {
        }
        try {
            db.rollback(null);
            fail("transactions must be rejected");
        } catch (SQLFeatureNotSupportedException expected) {
        }
        try {
            db.rollback(null, null);
            fail("transactions must be rejected");
        } catch (SQLFeatureNotSupportedException expected) {
        }
    }
}
