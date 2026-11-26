package fr.migration;

import java.io.ByteArrayInputStream;
import java.io.StringReader;
import java.math.BigDecimal;
import java.sql.*;
import java.util.Locale;
import java.nio.charset.Charset;

public final class ValueBinder {
    private ValueBinder() {}

    /** Read one column into a detached value so an Oracle batch can be safely rebuilt after executeBatch fails. */
    public static Object readValue(ResultSet rs, ColumnMapping m) throws SQLException {
        String source = TypeMapper.normalize(m.sourceType());
        // Encoded non-LOB columns are projected as VARBINARY. Encoded Sybase TEXT is
        // fetched separately with TEXTPTR/READTEXT by MigrationService.
        if (m.hasEncoding()) return rs.getBytes(m.sourceColumn());
        if (source.equals("timestamp") || source.equals("image") || source.equals("binary") || source.equals("varbinary"))
            return rs.getBytes(m.sourceColumn());
        if (source.equals("text") || source.equals("unitext") || source.equals("ntext") || source.equals("varchar") || source.equals("char"))
            return rs.getString(m.sourceColumn());
        if (source.equals("datetime") || source.equals("smalldatetime")) return rs.getTimestamp(m.sourceColumn());
        if (source.equals("date")) return rs.getDate(m.sourceColumn());
        if (source.equals("time")) return rs.getTime(m.sourceColumn());
        if (source.equals("int") || source.equals("integer") || source.equals("smallint") || source.equals("tinyint") || source.equals("bigint") || source.equals("numeric") || source.equals("decimal"))
            return rs.getBigDecimal(m.sourceColumn());
        return rs.getObject(m.sourceColumn());
    }

    public static void bindValue(Object raw, PreparedStatement ps, int index, ColumnMapping m) throws SQLException {
        String source = TypeMapper.normalize(m.sourceType());
        String target = TypeMapper.normalize(m.targetType());
        if (raw == null) { ps.setNull(index, targetJdbcType(target)); return; }

        if (m.hasEncoding()) {
            if (!(raw instanceof byte[])) throw new SQLException("Expected raw Sybase bytes for encoded column " + m.sourceColumn());
            String value = new String((byte[]) raw, Charset.forName(m.encoding()));
            if (target.equals("clob") || target.equals("nclob")) {
                if (value.length() <= 4000) ps.setString(index, value);
                else ps.setCharacterStream(index, new StringReader(value), value.length());
            } else if (target.equals("varchar2") || target.equals("varchar") || target.equals("char")) {
                ps.setString(index, value);
            } else {
                throw new SQLException("Encoding is only supported for Oracle character targets: " + m.targetColumn() + " is " + m.targetType());
            }
            return;
        }

        if (source.equals("timestamp")) {
            byte[] bytes=(byte[])raw;
            if (bytes.length != 8) throw new SQLException("Sybase ASE timestamp must contain exactly 8 bytes. Column="+m.sourceColumn()+", length="+bytes.length);
            if (!target.equals("raw")) throw new SQLException("Sybase timestamp requires Oracle RAW target: "+m.targetColumn()+" is "+m.targetType());
            ps.setBytes(index, bytes); return;
        }
        if (source.equals("text") || source.equals("unitext") || source.equals("ntext")) {
            String value=(String)raw;
            if (target.equals("clob") || target.equals("nclob")) {
                if (value.length() <= 4000) ps.setString(index, value);
                else ps.setCharacterStream(index, new StringReader(value), value.length());
                return;
            }
            if (target.equals("varchar2") || target.equals("varchar") || target.equals("char")) { ps.setString(index,value); return; }
            throw new SQLException("Unsupported target for Sybase "+source+": "+m.targetType());
        }
        if (source.equals("image") || source.equals("binary") || source.equals("varbinary")) {
            byte[] value=(byte[])raw;
            if (target.equals("blob")) ps.setBinaryStream(index,new ByteArrayInputStream(value),value.length);
            else if (target.equals("raw")) ps.setBytes(index,value);
            else throw new SQLException("Unsupported target for binary source: "+m.targetType());
            return;
        }
        if (source.equals("varchar") || source.equals("char")) {
            String value=(String)raw;
            if (target.equals("clob")) {
                if (value.length() <= 4000) ps.setString(index,value);
                else ps.setCharacterStream(index,new StringReader(value),value.length());
            } else ps.setString(index,value);
            return;
        }
        if (source.equals("bit")) {
            boolean value = raw instanceof Boolean ? ((Boolean) raw).booleanValue() : Boolean.parseBoolean(raw.toString());
            if (target.equals("number") || target.equals("numeric") || target.equals("decimal")) ps.setInt(index,value?1:0);
            else if (target.equals("char") || target.equals("varchar2")) ps.setString(index,value?"1":"0");
            else ps.setObject(index,raw);
            return;
        }
        if (raw instanceof BigDecimal && (target.equals("number") || target.equals("numeric") || target.equals("decimal"))) { ps.setBigDecimal(index,(BigDecimal) raw); return; }
        if (raw instanceof Timestamp) {
            if (target.equals("timestamp")) ps.setTimestamp(index,(Timestamp) raw);
            else if (target.equals("date")) ps.setDate(index,new java.sql.Date(((Timestamp) raw).getTime()));
            else ps.setObject(index,raw);
            return;
        }
        if (raw instanceof java.sql.Date) {
            if (target.equals("date")) ps.setDate(index,(java.sql.Date) raw);
            else if (target.equals("timestamp")) ps.setTimestamp(index,new Timestamp(((java.sql.Date) raw).getTime()));
            else ps.setObject(index,raw);
            return;
        }
        if (raw instanceof Time && target.equals("timestamp")) { ps.setTimestamp(index,new Timestamp(((Time) raw).getTime())); return; }
        if (raw instanceof Number && (target.equals("number") || target.equals("numeric") || target.equals("decimal"))) { ps.setBigDecimal(index,new BigDecimal(raw.toString())); return; }
        ps.setObject(index,raw);
    }

    public static void bind(ResultSet rs, PreparedStatement ps, int targetIndex, ColumnMapping m) throws SQLException {
        bindValue(readValue(rs,m),ps,targetIndex,m);
    }

    private static int targetJdbcType(String target) {
        String t = target.toLowerCase(Locale.ROOT);
        if (t.equals("number") || t.equals("numeric") || t.equals("decimal")) return Types.NUMERIC;
        if (t.equals("varchar2") || t.equals("varchar") || t.equals("char")) return Types.VARCHAR;
        if (t.equals("date")) return Types.DATE;
        if (t.equals("timestamp")) return Types.TIMESTAMP;
        if (t.equals("raw")) return Types.BINARY;
        if (t.equals("blob")) return Types.BLOB;
        if (t.equals("clob") || t.equals("nclob")) return Types.CLOB;
        if (t.equals("binary_double")) return Types.DOUBLE;
        if (t.equals("binary_float")) return Types.FLOAT;
        return Types.OTHER;
    }
}
