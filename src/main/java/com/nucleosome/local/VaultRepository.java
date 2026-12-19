package com.nucleosome.local;

import org.springframework.stereotype.Repository;
import org.springframework.beans.factory.annotation.Value;
import java.sql.*;
import java.nio.file.*;
import java.nio.channels.*;
import java.util.*;

@Repository
final class VaultRepository implements AutoCloseable {
    private final Connection db;
    private final FileChannel guard;
    private final FileLock lock;

    VaultRepository(@Value("${vault.home}") String home) throws Exception {
        Path root=Files.createDirectories(Path.of(home));
        guard=FileChannel.open(root.resolve("vault.lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE);
        lock=guard.tryLock();
        if(lock==null) throw new IllegalStateException("Vault already open");
        db=DriverManager.getConnection("jdbc:sqlite:"+root.resolve("vault.sqlite").toAbsolutePath());
        try(Statement s=db.createStatement()){
            s.execute("PRAGMA foreign_keys=ON");
            s.execute("PRAGMA secure_delete=ON");
            s.execute("PRAGMA synchronous=FULL");
            s.execute("PRAGMA busy_timeout=3000");
            s.execute("""
                CREATE TABLE IF NOT EXISTS account(
                    id INTEGER PRIMARY KEY CHECK(id=1), salt BLOB NOT NULL, envelope BLOB NOT NULL,
                    head TEXT NOT NULL, failures INTEGER NOT NULL DEFAULT 0)
                """);
            s.execute("""
                CREATE TABLE IF NOT EXISTS documents(
                    id TEXT PRIMARY KEY, metadata BLOB NOT NULL,
                    latest INTEGER NOT NULL CHECK(latest>0), trash INTEGER NOT NULL CHECK(trash IN(0,1)))
                """);
            s.execute("""
                CREATE TABLE IF NOT EXISTS versions(
                    doc TEXT NOT NULL REFERENCES documents(id) ON DELETE CASCADE,
                    version INTEGER NOT NULL CHECK(version>0), created INTEGER NOT NULL,
                    wrapped BLOB NOT NULL, body BLOB NOT NULL, PRIMARY KEY(doc,version))
                """);
            s.execute("""
                CREATE TABLE IF NOT EXISTS audit(
                    seq INTEGER PRIMARY KEY, time INTEGER NOT NULL, action TEXT NOT NULL,
                    target TEXT NOT NULL, chain TEXT NOT NULL)
                """);
        }
    }
    interface Work<T> { T run() throws Exception; }
    <T> T transaction(Work<T> work) throws Exception {
        db.setAutoCommit(false);
        try {
            T value=work.run();
            db.commit();
            return value;
        } catch(Exception e) { db.rollback(); throw e; }
        finally {db.setAutoCommit(true);}
    }
    private PreparedStatement prepare(String sql,Object... args) throws SQLException {
        var p=db.prepareStatement(sql);
        for(int i=0;i<args.length;i++)p.setObject(i+1,args[i]);
        return p;
    }
    void change(String sql,Object... args) throws SQLException {
        try(var p=prepare(sql,args)){
            if(p.executeUpdate()!=1)throw new IllegalStateException("Conflict");
        }
    }
    interface Mapper<T>{T read(ResultSet r)throws Exception;}
    <T> List<T> rows(String sql,Mapper<T> mapper,Object... args)throws Exception {
        try(var p=prepare(sql,args);var r=p.executeQuery()){
            var list=new ArrayList<T>();
            while(r.next())list.add(mapper.read(r));
            return list;
        }
    }
    record Account(byte[] salt,byte[] envelope,String head,int failures){}
    Account account()throws Exception {
        return rows("SELECT * FROM account",r->new Account(r.getBytes("salt"),r.getBytes("envelope"),
            r.getString("head"),r.getInt("failures"))).stream().findFirst().orElse(null);
    }
    record Doc(String id,byte[] metadata,int latest,boolean trash){}
    List<Doc> documents(String id)throws Exception {
        return rows("SELECT * FROM documents WHERE ? IS NULL OR id=? ORDER BY rowid DESC",
            r->new Doc(r.getString(1),r.getBytes(2),r.getInt(3),r.getBoolean(4)),id,id);
    }
    record Entry(long seq,long time,String action,String target,String chain){}
    List<Entry> events()throws Exception {
        return rows("SELECT * FROM audit ORDER BY seq",r->new Entry(r.getLong(1),r.getLong(2),
            r.getString(3),r.getString(4),r.getString(5)));
    }
    record Blob(long created,byte[] wrapped,byte[] body){}
    Blob version(String id,int v)throws Exception {
        return rows("SELECT created,wrapped,body FROM versions WHERE doc=? AND version=?",
            r->new Blob(r.getLong(1),r.getBytes(2),r.getBytes(3)),id,v).getFirst();
    }
    @Override public void close()throws Exception {
        try {db.close();} finally {lock.release();guard.close();}
    }
}
