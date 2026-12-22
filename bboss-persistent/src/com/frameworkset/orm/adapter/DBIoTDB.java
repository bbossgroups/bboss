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

import com.frameworkset.common.poolman.SQLExecutor;
import com.frameworkset.common.poolman.handle.NullRowHandler;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.sql.Savepoint;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.time.temporal.ChronoField;
import java.util.Date;

/**
 * Database adapter for Apache IoTDB JDBC.
 * <p>
 * For relational SQL against the IoTDB 2.x table model, configure the JDBC URL
 * with the table SQL dialect, for example
 * {@code jdbc:iotdb://127.0.0.1:6667/example?sql_dialect=table}.
 * <p>
 * IoTDB does not provide multi-statement transactions; transaction operations
 * throw {@link SQLFeatureNotSupportedException}.
 */
public class DBIoTDB extends DB {

    /**
     * Timestamp literal format accepted by IoTDB. Milliseconds are kept so
     * values written through non-prepared SQL keep the timestamp precision
     * available in {@link Date}.
     */
    private static final String TIMESTAMP_LITERAL_FORMAT = "yyyy-MM-dd HH:mm:ss.SSS";

    private static final DateTimeFormatter LOCAL_TIMESTAMP_FORMATTER =
            timestampFormatter("uuuu-MM-dd HH:mm:ss", false);
    private static final DateTimeFormatter LOCAL_ISO_TIMESTAMP_FORMATTER =
            timestampFormatter("uuuu-MM-dd'T'HH:mm:ss", false);
    private static final DateTimeFormatter OFFSET_TIMESTAMP_FORMATTER =
            timestampFormatter("uuuu-MM-dd HH:mm:ss", true);
    private static final DateTimeFormatter OFFSET_ISO_TIMESTAMP_FORMATTER =
            timestampFormatter("uuuu-MM-dd'T'HH:mm:ss", true);
    private static final DateTimeFormatter DATE_FORMATTER =
            DateTimeFormatter.ofPattern("uuuu-MM-dd").withResolverStyle(ResolverStyle.STRICT);

    public DBIoTDB() {
        super();
    }

    @Override
    public String sysdate() {
        return "now()";
    }

    @Override
    public String toUpperCase(String in) {
        return in;
    }

    @Override
    public String ignoreCase(String in) {
        return in;
    }

    @Override
    public String getIDMethodType() {
        return NO_ID_METHOD;
    }

    @Override
    public String getIDMethodSQL(Object obj) {
        return null;
    }

    @Override
    public void lockTable(Connection con, String table) throws SQLException {
    }

    @Override
    public void unlockTable(Connection con, String table) throws SQLException {
    }

    @Override
    public boolean supportsTransactions() {
        return false;
    }

    @Override
    public void setAutoCommit(Connection connection, boolean autoCommit) throws SQLException {
        if (!autoCommit) {
            throw new SQLFeatureNotSupportedException("IoTDB does not support transactions");
        }
        connection.setAutoCommit(true);
    }

    @Override
    public void commit(Connection con) throws SQLException {
        throw new SQLFeatureNotSupportedException("IoTDB does not support transactions");
    }

    @Override
    public void rollback(Connection con) throws SQLException {
        throw new SQLFeatureNotSupportedException("IoTDB does not support transactions");
    }

    @Override
    public void rollback(Connection con, Savepoint savepoint) throws SQLException {
        throw new SQLFeatureNotSupportedException("IoTDB does not support transactions");
    }

    @Override
    public boolean supportsNativeLimit() {
        return true;
    }

    @Override
    public boolean supportsNativeOffset() {
        return true;
    }

    @Override
    public int getLimitStyle() {
        return DB.LIMIT_STYLE_POSTGRES;
    }

    @Override
    public PagineSql getDBPagineSql(String sql, long offset, int maxsize, boolean prepared) {
        StringBuilder newsql = new StringBuilder().append(sql);
        if (prepared) {
            newsql.append(" offset ? limit ?");
        } else {
            newsql.append(" offset ").append(offset).append(" limit ").append(maxsize);
        }
        return new PagineSql(newsql.toString(), offset, (long) maxsize, offset, maxsize, prepared).setRebuilded(true);
    }

    @Override
    public String getStringPagineSql(String sql) {
        return new StringBuilder().append(sql).append(" offset ? limit ?").toString();
    }

    @Override
    public String getStringPagineSql(String schema, String tablename, String pkname, String columns) {
        return buildStringPagineSql(schema, tablename, columns, null);
    }

    @Override
    public PagineSql getDBPagineSql(String sql, long offset, int maxsize, boolean prepared, String orderBy) {
        StringBuilder newsql = new StringBuilder().append(sql).append(" ").append(orderBy);
        if (prepared) {
            newsql.append(" offset ? limit ?");
        } else {
            newsql.append(" offset ").append(offset).append(" limit ").append(maxsize);
        }
        return new PagineSql(newsql.toString(), offset, (long) maxsize, offset, maxsize, prepared).setRebuilded(true);
    }

    @Override
    public String getStringPagineSql(String sql, String orderBy) {
        return new StringBuilder().append(sql).append(" ").append(orderBy).append(" offset ? limit ?").toString();
    }

    @Override
    public String getStringPagineSql(String schema, String tablename, String pkname, String columns, String orderBy) {
        return buildStringPagineSql(schema, tablename, columns, orderBy);
    }

    private String buildStringPagineSql(String schema, String tablename, String columns, String orderBy) {
        StringBuilder sqlbuilder = new StringBuilder();
        sqlbuilder.append("SELECT ");
        if (columns != null && !columns.equals("")) {
            sqlbuilder.append(columns);
        } else {
            sqlbuilder.append("* ");
        }
        sqlbuilder.append(" from   ");
        if (schema != null && !schema.equals("")) {
            sqlbuilder.append(schema).append(".");
        }
        sqlbuilder.append(tablename);
        if (orderBy != null && !orderBy.equals("")) {
            sqlbuilder.append(" ").append(orderBy);
        }
        sqlbuilder.append(" offset ? limit ?");
        return sqlbuilder.toString();
    }

    @Override
    public void queryByNullRowHandler(NullRowHandler handler, String dbname, String pageinestatement,
                                      long offset, int pagesize) throws SQLException {
        SQLExecutor.queryWithDBNameByNullRowHandler(handler, dbname, pageinestatement, offset, pagesize);
    }

    @Override
    public void resetPostion(PreparedStatement statement, int startidx, int endidx, long offset, int maxsize)
            throws SQLException {
        statement.setLong(startidx, offset);
        statement.setLong(endidx, maxsize);
    }

    @Override
    public PreparedStatement prepareStatement(Connection con, String sql, int resultSetType,
                                              int resultSetConcurrency) throws SQLException {
        // IoTDB JDBC drivers do not implement the scroll/cursor prepareStatement overload.
        return con.prepareStatement(sql);
    }

    @Override
    public String getDateString(Date date) {
        return to_date(date);
    }

    @Override
    public String getDateString(Date date, String format) {
        return to_date(date, format);
    }

    @Override
    public String getDateString(String date) {
        return to_date(date);
    }

    @Override
    public String getDateString(String date, String format) {
        return to_date(date, format);
    }

    @Override
    public String to_date(Date date) {
        return to_date(date, TIMESTAMP_LITERAL_FORMAT);
    }

    @Override
    public String to_date(Date date, String format) {
        if (date == null) {
            return null;
        }
        String pattern = (format == null || format.trim().equals("")) ? TIMESTAMP_LITERAL_FORMAT : format;
        return quote(new SimpleDateFormat(pattern).format(date));
    }

    @Override
    public String to_date(String date) {
        if (date == null) {
            return null;
        }
        if (!isSupportedTimestamp(date)) {
            throw new IllegalArgumentException("Unsupported IoTDB timestamp literal: " + date);
        }
        return quote(date);
    }

    @Override
    public String to_date(String date, String format) {
        if (date == null) {
            return null;
        }
        if (format == null || format.trim().equals("")) {
            return to_date(date);
        }
        SimpleDateFormat dateFormat = new SimpleDateFormat(format);
        dateFormat.setLenient(false);
        ParsePosition position = new ParsePosition(0);
        dateFormat.parse(date, position);
        if (position.getErrorIndex() != -1 || position.getIndex() != date.length()) {
            throw new IllegalArgumentException(
                    "Invalid date string '" + date + "' for format '" + format + "'");
        }
        return quote(date);
    }

    private boolean isSupportedTimestamp(String value) {
        if (parseLocalTimestamp(value, LOCAL_TIMESTAMP_FORMATTER)
                || parseLocalTimestamp(value, LOCAL_ISO_TIMESTAMP_FORMATTER)) {
            return true;
        }
        if (parseOffsetTimestamp(value, OFFSET_TIMESTAMP_FORMATTER)
                || parseOffsetTimestamp(value, OFFSET_ISO_TIMESTAMP_FORMATTER)) {
            return true;
        }
        try {
            LocalDate.parse(value, DATE_FORMATTER);
            return true;
        } catch (DateTimeParseException ignored) {
            return false;
        }
    }

    private boolean parseLocalTimestamp(String value, DateTimeFormatter formatter) {
        try {
            LocalDateTime.parse(value, formatter);
            return true;
        } catch (DateTimeParseException ignored) {
            return false;
        }
    }

    private boolean parseOffsetTimestamp(String value, DateTimeFormatter formatter) {
        try {
            OffsetDateTime.parse(value, formatter);
            return true;
        } catch (DateTimeParseException ignored) {
            return false;
        }
    }

    private static DateTimeFormatter timestampFormatter(String pattern, boolean withOffset) {
        DateTimeFormatterBuilder builder = new DateTimeFormatterBuilder()
                .appendPattern(pattern)
                .optionalStart()
                .appendFraction(ChronoField.NANO_OF_SECOND, 1, 9, true)
                .optionalEnd();
        if (withOffset) {
            builder.appendOffsetId();
        }
        return builder.toFormatter().withResolverStyle(ResolverStyle.STRICT);
    }

    private String quote(String value) {
        char delimiter = getStringDelimiter();
        return new StringBuilder().append(delimiter)
                .append(value.replace("'", "''"))
                .append(delimiter)
                .toString();
    }

    @Override
    public String filedToDateFunction(String date) {
        return to_date(date);
    }

    @Override
    public String filedToDateFunction(String date, String format) {
        return to_date(date, format);
    }

    @Override
    public String getBooleanString(Boolean b) {
        return Boolean.TRUE.equals(b) ? "true" : "false";
    }

    @Override
    public String concat(String... concatString) {
        if (concatString == null || concatString.length == 0) {
            return "";
        }
        StringBuilder ret = new StringBuilder("concat(");
        for (int i = 0; i < concatString.length; i++) {
            if (i > 0) {
                ret.append(", ");
            }
            ret.append(concatString[i]);
        }
        ret.append(")");
        return ret.toString();
    }
}
