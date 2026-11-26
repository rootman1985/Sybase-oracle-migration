package fr.migration;

import java.io.*; import java.nio.charset.StandardCharsets; import java.nio.file.*; import java.sql.*; import java.util.*; import java.util.concurrent.*; import java.util.stream.Collectors;

public final class MigrationService {
 private final Config cfg;
 public MigrationService(Config cfg){this.cfg=cfg;}
 private static String q(String s){if(!s.matches("[A-Za-z_][A-Za-z0-9_$#]*"))throw new IllegalArgumentException("Invalid SQL identifier: "+s);return s;}
 private static String csv(Object... values){StringBuilder b=new StringBuilder();for(int i=0;i<values.length;i++){if(i>0)b.append(',');b.append('"').append(String.valueOf(values[i]==null?"":values[i]).replace("\"","\"\"")).append('"');}return b.toString();}
 private static String elapsed(long n){return String.format(Locale.ROOT,"%.3f",(System.nanoTime()-n)/1e9);}
 public void check(List<TableConfig> tables){System.out.println("CHECK: "+tables.size()+" table(s).");for(TableConfig t:tables){System.out.println("CHECK "+t.sourceQualifiedName()+" -> "+t.targetQualifiedName()+" ("+t.columns().size()+" columns)");}}
 public void migrate(List<TableConfig> tables)throws Exception{
  Files.createDirectories(Paths.get("logs")); final long start=System.nanoTime();
  final List<Result> results=Collections.synchronizedList(new ArrayList<Result>());
  int n=Math.max(1,Math.min(cfg.parallelTables(),tables.size()));
  ExecutorService pool=Executors.newFixedThreadPool(n);
  System.out.println("PARALLEL MIGRATION: tables in parallel="+n+", total tables="+tables.size());
  List<Future<Result>> futures=new ArrayList<Future<Result>>();
  for(final TableConfig t:tables) futures.add(pool.submit(new Callable<Result>(){public Result call(){Result r=migrateOne(t);results.add(r);return r;}}));
  pool.shutdown();
  boolean failed=false;
  for(Future<Result> f:futures){try{Result r=f.get();if(!r.status.equals("SUCCESS"))failed=true;}catch(ExecutionException e){failed=true;System.err.println("Unexpected migration worker error: "+e.getCause());} }
  writeSummary(results);
  writeRowCounts(tables);
  long ok=0,bad=0,committed=0;for(Result r:results){if(r.status.equals("SUCCESS"))ok++;else bad++;committed+=r.committed;}
  System.out.println("RUN SUMMARY tables="+tables.size()+" success="+ok+" failed="+bad+" rows_committed="+committed+" duration_seconds="+elapsed(start));
  if(failed)throw new IllegalStateException("One or more tables failed. See logs/migration_detail.log and logs/migration-tables-summary.csv");
 }
 private Result migrateOne(TableConfig t){
  Result result=new Result(t);long started=System.nanoTime();Connection source=null,target=null;long nextProgress=10000;
  Connection textReader=null;
  try{
   source=Db.openSybase(cfg);source.setCatalog(t.sourceCatalog());target=RetryPolicy.openOracleWithRetry(cfg);target.setAutoCommit(false);
   result.sourceCount=count(source,q(t.sourceSchema())+"."+q(t.sourceTable()));
   System.out.println("START "+t.sourceQualifiedName()+" -> "+t.targetQualifiedName()+" | source_count="+result.sourceCount);
   for (ColumnMapping mapping : t.columns()) {
    if (mapping.hasEncoding()) System.out.println("ENCODING " + t.sourceQualifiedName() + "." + mapping.sourceColumn() + " -> " + mapping.encoding());
   }
   // Encoded Sybase TEXT values cannot be converted with CONVERT(VARBINARY,...).
   // Project TEXTPTR and DATALENGTH instead, then fetch their raw bytes with READTEXT
   // on a second Sybase connection while the main forward-only cursor remains open.
   boolean hasEncodedText = t.columns().stream().anyMatch(MigrationService::isEncodedText);
   textReader = hasEncodedText ? Db.openSybase(cfg) : null;
   if (textReader != null) textReader.setCatalog(t.sourceCatalog());
   List<String> projections = new ArrayList<String>();
   for (int i = 0; i < t.columns().size(); i++) {
    ColumnMapping m = t.columns().get(i);
    String col = q(m.sourceColumn());
    if (isEncodedText(m)) {
     projections.add("textptr(" + col + ") AS " + textPtrAlias(i));
     projections.add("datalength(" + col + ") AS " + textLenAlias(i));
    } else if (m.hasEncoding()) {
     projections.add("convert(varbinary(16384)," + col + ") AS " + col);
    } else {
     projections.add(col);
    }
   }
   String columns=String.join(",", projections);
   String targets=t.columns().stream().map(m->q(m.targetColumn())).collect(Collectors.joining(","));
   String marks=String.join(",",Collections.nCopies(t.columns().size(),"?"));
   String select="SELECT "+columns+" FROM "+q(t.sourceSchema())+"."+q(t.sourceTable());
   String insert="INSERT INTO "+q(t.targetSchema())+"."+q(t.targetTable())+" ("+targets+") VALUES ("+marks+")";
   try(PreparedStatement reader=source.prepareStatement(select,ResultSet.TYPE_FORWARD_ONLY,ResultSet.CONCUR_READ_ONLY)){
    reader.setFetchSize(Math.max(1,cfg.batchSize()));
    try(ResultSet rs=reader.executeQuery()){
     List<Object[]> pending=new ArrayList<Object[]>(Math.max(1,cfg.oracleJdbcBatchSize()));
     while(rs.next()){
      Object[] row=new Object[t.columns().size()];
      for(int i=0;i<row.length;i++){try{row[i]=isEncodedText(t.columns().get(i))
              ? readEncodedText(textReader, rs, t, t.columns().get(i), i)
              : ValueBinder.readValue(rs,t.columns().get(i));}catch(Exception ex){logConversionFailure(t,rs,row,i,ex);throw ex;}}
      pending.add(row);result.read++;
      if(pending.size()>=Math.max(1,cfg.oracleJdbcBatchSize())){target=insertBatch(target,insert,t,pending);target.commit();result.committed+=pending.size();pending.clear();if(result.committed>=nextProgress){System.out.println("PROGRESS "+t.sourceTable()+" | source_count="+result.sourceCount+" | read="+result.read+" | committed="+result.committed+" | remaining_estimate="+Math.max(0,result.sourceCount-result.committed)+" | elapsed="+elapsed(started)+"s");nextProgress=((result.committed/10000)+1)*10000;}}
     }
     if(!pending.isEmpty()){target=insertBatch(target,insert,t,pending);target.commit();result.committed+=pending.size();pending.clear();}
    }
   }
   if (textReader != null) { try { textReader.close(); } catch (SQLException closeError) { System.err.println("Close Sybase TEXT reader failed: " + closeError); } textReader = null; }
   result.status="SUCCESS";System.out.println("TABLE DONE "+t.sourceQualifiedName()+" | source_count="+result.sourceCount+" | read="+result.read+" | committed="+result.committed+" | remaining_estimate="+Math.max(0,result.sourceCount-result.committed)+" | elapsed="+elapsed(started)+"s");
  }catch(Exception e){result.status="FAILED";result.error=e.toString();System.err.println("TABLE FAILED "+t.sourceQualifiedName()+" -> "+t.targetQualifiedName()+" | source_count="+result.sourceCount+" | read="+result.read+" | committed="+result.committed+" | error="+e);e.printStackTrace(System.err);}
  finally{if(textReader!=null)try{textReader.close();}catch(Exception e){System.err.println("Close Sybase TEXT reader failed: "+e);}if(source!=null)try{source.close();}catch(Exception e){System.err.println("Close Sybase connection failed: "+e);}if(target!=null)try{target.close();}catch(Exception e){System.err.println("Close Oracle connection failed: "+e);}result.elapsed=elapsed(started);}
  return result;
 }
 private static boolean isEncodedText(ColumnMapping m) {
  String type=TypeMapper.normalize(m.sourceType());
  return m.hasEncoding() && (type.equals("text") || type.equals("unitext") || type.equals("ntext"));
 }
 private static String textPtrAlias(int index) { return "MIG_TEXT_PTR_" + index; }
 private static String textLenAlias(int index) { return "MIG_TEXT_LEN_" + index; }
 private byte[] readEncodedText(Connection textReader, ResultSet row, TableConfig table, ColumnMapping mapping, int index) throws SQLException {
  byte[] ptr=row.getBytes(textPtrAlias(index));
  if (ptr==null) return null;
  long total=row.getLong(textLenAlias(index));
  if (row.wasNull() || total==0) return new byte[0];
  if (total>Integer.MAX_VALUE) throw new SQLException("Sybase TEXT value exceeds Java byte-array limit: "+total+" bytes, column="+mapping.sourceColumn());
  StringBuilder pointer=new StringBuilder("0x");
  for(byte b:ptr) pointer.append(String.format(Locale.ROOT,"%02X",b & 0xff));
  ByteArrayOutputStream out=new ByteArrayOutputStream((int)total);
  final int chunkSize=32768;
  long offset=0;
  while(offset<total) {
   int size=(int)Math.min((long)chunkSize,total-offset);
   String sql="READTEXT "+q(table.sourceSchema())+"."+q(table.sourceTable())+" "+q(mapping.sourceColumn())+" "+pointer+" "+offset+" "+size;
   try(Statement st=textReader.createStatement(); ResultSet data=st.executeQuery(sql)) {
    if(!data.next()) throw new SQLException("READTEXT returned no data for "+table.sourceQualifiedName()+"."+mapping.sourceColumn()+" at offset "+offset);
    byte[] part=data.getBytes(1);
    if(part==null || part.length==0) throw new SQLException("READTEXT returned an empty chunk for "+table.sourceQualifiedName()+"."+mapping.sourceColumn()+" at offset "+offset);
    out.write(part,0,part.length);
    offset+=part.length;
    if(part.length<size && offset<total) throw new SQLException("READTEXT returned fewer bytes than requested for "+mapping.sourceColumn()+": got "+part.length+", requested "+size);
   }
  }
  byte[] bytes=out.toByteArray();
  if(bytes.length!=total) throw new SQLException("READTEXT length mismatch for "+mapping.sourceColumn()+": expected "+total+", got "+bytes.length);
  return bytes;
 }
 private Connection insertBatch(Connection target,String insert,TableConfig t,List<Object[]> rows)throws SQLException{
  SQLException last=null;
  for(int attempt=0;attempt<=RetryPolicy.MAX_RETRIES;attempt++){
   try(PreparedStatement ps=target.prepareStatement(insert)){
    for(Object[] row:rows){for(int i=0;i<row.length;i++)ValueBinder.bindValue(row[i],ps,i+1,t.columns().get(i));ps.addBatch();}
    ps.executeBatch();return target;
   }catch(SQLException e){last=e;if(!RetryPolicy.isConnectionFailure(e)||attempt==RetryPolicy.MAX_RETRIES)break;System.err.println("Oracle connection lost for "+t.sourceTable()+", retry "+(attempt+1)+"/"+RetryPolicy.MAX_RETRIES+" after 10 seconds");try{Thread.sleep(RetryPolicy.DELAY_MS);}catch(InterruptedException x){Thread.currentThread().interrupt();e.addSuppressed(x);throw new SQLException("Interrupted while waiting to retry",e);}try{target.close();}catch(Exception ignored){}target=RetryPolicy.openOracleWithRetry(cfg);target.setAutoCommit(false);}
  }
  logFailedRows(t,rows,last);throw new SQLException("Oracle batch failed for "+t.sourceQualifiedName(),last);
 }
 private long count(Connection c,String table)throws SQLException{try(Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT COUNT(*) FROM "+table)){if(!r.next())throw new SQLException("COUNT(*) returned no row for "+table);return r.getLong(1);}}
 private void logFailedRows(TableConfig t,List<Object[]> rows,SQLException e){synchronized(MigrationService.class){Path p=Paths.get("logs","failed-inserts.sql");try(BufferedWriter w=Files.newBufferedWriter(p,StandardCharsets.UTF_8,StandardOpenOption.CREATE,StandardOpenOption.APPEND)){w.write("-- TABLE "+t.sourceQualifiedName()+" -> "+t.targetQualifiedName()+" ERROR: "+String.valueOf(e)+"\n");for(Object[] row:rows){w.write("INSERT INTO "+q(t.targetSchema())+"."+q(t.targetTable())+" (");w.write(t.columns().stream().map(m->q(m.targetColumn())).collect(Collectors.joining(",")));w.write(") VALUES (");for(int i=0;i<row.length;i++){if(i>0)w.write(",");w.write(literal(row[i],t.columns().get(i)));}w.write(");\n");}w.write("\n");}catch(Exception x){System.err.println("Unable to write failed-inserts.sql: "+x);}}}
 private String literal(Object v,ColumnMapping m){if(v==null)return "NULL";if(v instanceof Number)return v.toString();if(v instanceof byte[]){byte[] b=(byte[])v;StringBuilder h=new StringBuilder();for(byte x:b)h.append(String.format("%02X",x));return "HEXTORAW('"+h+"')";}if(v instanceof Timestamp)return "TO_TIMESTAMP('"+v.toString()+"','YYYY-MM-DD HH24:MI:SS.FF')";String s=String.valueOf(v).replace("'","''");return "'"+s+"'";}
 private void logConversionFailure(TableConfig t,ResultSet rs,Object[] row,int idx,Exception e){System.err.println("CONVERSION FAILURE table="+t.sourceQualifiedName()+" column="+t.columns().get(idx).sourceColumn()+" error="+e);try{row[idx]=rs.getObject(t.columns().get(idx).sourceColumn());logFailedRows(t,Collections.singletonList(row),new SQLException("Source conversion failed at column "+t.columns().get(idx).sourceColumn()+": "+e));}catch(Exception x){System.err.println("Could not write conversion diagnostic: "+x);}}
 private void writeSummary(List<Result> rs){synchronized(MigrationService.class){Path p=Paths.get("logs","migration-tables-summary.csv");try(BufferedWriter w=Files.newBufferedWriter(p,StandardCharsets.UTF_8,StandardOpenOption.CREATE,StandardOpenOption.TRUNCATE_EXISTING)){w.write("source,source_count,rows_read,rows_committed,estimated_remaining,duration,status,error\n");for(Result r:rs)w.write(csv(r.table.sourceQualifiedName(),r.sourceCount,r.read,r.committed,r.sourceCount<0?"":Math.max(0,r.sourceCount-r.committed),r.elapsed,r.status,r.error)+"\n");}catch(Exception e){System.err.println("Cannot write summary: "+e);}}}
 private void writeRowCounts(List<TableConfig> tables){Path p=Paths.get("logs","migration-row-counts.csv");try(BufferedWriter w=Files.newBufferedWriter(p,StandardCharsets.UTF_8,StandardOpenOption.CREATE,StandardOpenOption.TRUNCATE_EXISTING)){w.write("source_table,source_count,target_table,target_count,source_minus_target,status,error\n");for(TableConfig t:tables){String sc="",tc="",status="OK",err="";Connection s=null,o=null;try{s=Db.openSybase(cfg);s.setCatalog(t.sourceCatalog());sc=String.valueOf(count(s,q(t.sourceSchema())+"."+q(t.sourceTable())));}catch(Exception e){status="SOURCE_COUNT_FAILED";err=e.toString();}finally{if(s!=null)try{s.close();}catch(Exception ignored){}}try{o=Db.openOracle(cfg);tc=String.valueOf(count(o,q(t.targetSchema())+"."+q(t.targetTable())));}catch(Exception e){status=status.equals("OK")?"TARGET_COUNT_FAILED":status+";TARGET_COUNT_FAILED";err+=(err.isEmpty()?"":" | ")+e;}finally{if(o!=null)try{o.close();}catch(Exception ignored){}}String diff="";if(!sc.isEmpty()&&!tc.isEmpty())try{diff=String.valueOf(Long.parseLong(sc)-Long.parseLong(tc));}catch(Exception ignored){}w.write(csv(t.sourceQualifiedName(),sc,t.targetQualifiedName(),tc,diff,status,err)+"\n");System.out.println("ROW COUNTS "+t.sourceQualifiedName()+"="+sc+" | "+t.targetQualifiedName()+"="+tc+" | diff="+diff+" | "+status);}}catch(Exception e){System.err.println("Cannot write row counts: "+e);}}
 private static final class Result{final TableConfig table;long sourceCount=-1,read=0,committed=0;String status="FAILED",error="",elapsed="";Result(TableConfig t){table=t;}}
}
