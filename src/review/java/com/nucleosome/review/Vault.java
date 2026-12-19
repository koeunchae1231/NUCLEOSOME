package com.nucleosome.review;

import java.sql.*;
import java.util.*;
import java.nio.ByteBuffer;
import java.security.MessageDigest;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import static java.nio.charset.StandardCharsets.UTF_8;
import static com.nucleosome.review.Crypto.*;

final class Vault implements AutoCloseable {
    private final Connection db;
    final Jobs jobs;
    private final byte[] master;
    private final byte[] auditKey = random(32);
    private String checkpoint = "0";
    private long login = -1, activity, originalActivity;
    private int minutes = 10;
    private boolean unlocked;

    Vault(String url, byte[] root) throws Exception {
        master = root.clone();
        db = DriverManager.getConnection(url);
        try (Statement s = db.createStatement()) {
            s.execute("PRAGMA foreign_keys=ON");
            s.execute("PRAGMA journal_mode=WAL");
            s.execute("CREATE TABLE IF NOT EXISTS auth(id INTEGER PRIMARY KEY CHECK(id=1), wrong INTEGER NOT NULL DEFAULT 0, second INTEGER NOT NULL DEFAULT 0, recovery BLOB, last_step INTEGER DEFAULT -1)");
            s.execute("CREATE TABLE IF NOT EXISTS docs(id TEXT PRIMARY KEY, trash INTEGER NOT NULL CHECK(trash IN(0,1)))");
            s.execute("CREATE TABLE IF NOT EXISTS versions(doc TEXT REFERENCES docs(id) ON DELETE CASCADE, v INTEGER CHECK(v>0), wrapped BLOB NOT NULL, body BLOB NOT NULL, PRIMARY KEY(doc,v))");
            s.execute("CREATE TABLE IF NOT EXISTS audit(seq INTEGER PRIMARY KEY, job TEXT NOT NULL, event TEXT NOT NULL, chain TEXT NOT NULL)");
        }
        jobs=new Jobs(db);
    }
    private int update(String sql, Object... args) throws SQLException {
        try (PreparedStatement p = db.prepareStatement(sql)) {
            for (int i=0;i<args.length;i++) p.setObject(i+1,args[i]);
            return p.executeUpdate();
        }
    }
    void enroll(byte[] recovery) throws Exception {
        require(recovery.length==32);
        update("INSERT INTO auth(id,recovery) VALUES(1,?)",sha(recovery));
    }
    static String totp(byte[] secret,long step) throws Exception {
        Mac h = Mac.getInstance("HmacSHA1");
        h.init(new SecretKeySpec(secret,"HmacSHA1"));
        byte[] digest = h.doFinal(ByteBuffer.allocate(8).putLong(step).array());
        int offset = digest[digest.length-1] & 15;
        return String.format(Locale.ROOT,"%06d",(ByteBuffer.wrap(digest,offset,4).getInt() & 0x7fffffff)%1000000);
    }
    // Adapter supplies credential verification. Never accept these flags from IPC.
    synchronized String authenticate(boolean passwordVerified, byte[] seed, String otp,
                                     byte[] recovery, long now) throws Exception {
        lock();
        login=-1;
        try (Statement s=db.createStatement(); ResultSet r=s.executeQuery("SELECT * FROM auth WHERE id=1")) {
            require(r.next());
            if (r.getInt("second")>=5) return "HIGH_LOCK";
            if (r.getInt("wrong")>=5) {
                if (otp==null && recovery==null) return "FACTOR";
                long step=now/30;
                boolean good = recovery!=null
                    ? update("UPDATE auth SET recovery=NULL WHERE recovery=?",sha(recovery))==1
                    : step>r.getLong("last_step") && MessageDigest.isEqual(
                        totp(seed,step).getBytes(UTF_8),otp.getBytes(UTF_8))
                        && update("UPDATE auth SET last_step=? WHERE last_step<?",step,step)==1;
                if (!good) {
                    int failures=r.getInt("second")+1;
                    update("UPDATE auth SET second=second+1");
                    return failures>=5?"HIGH_LOCK":"FACTOR";
                }
            }
            if (!passwordVerified) {
                int failures=r.getInt("wrong")+1;
                update("UPDATE auth SET wrong=wrong+1");
                return failures>=5?"FACTOR":"PASSWORD";
            }
            update("UPDATE auth SET wrong=0,second=0");
            login=activity=originalActivity=now;
            unlocked=true;
            return "OPEN";
        }
    }
    synchronized void emergency(Recovery.Emergency emergency,java.nio.file.Path file,char[] password) throws Exception {
        emergency.verify(file,password);
        require(update("UPDATE auth SET second=0 WHERE second>=5")==1);
        login=-1;
        lock();
    }
    void lock() { unlocked=false; }
    void interval(int n) { require(Set.of(1,5,10,15,30,60).contains(n)); minutes=n; }
    boolean session(long now) {
        if (login<0 || now<activity || now-activity>=1800 || now-login>=43200) {
            login=-1;
            lock();
            return false;
        }
        if (now-originalActivity>=minutes*60L) lock();
        return true;
    }
    boolean active(long now) { return session(now) && unlocked; }
    void authorize(long now, boolean original) throws Exception {
        require(session(now) && (!original || unlocked));
        verify();
        activity=now;
        if (original) originalActivity=now;
    }
    int version(String doc) throws SQLException {
        try (PreparedStatement p=db.prepareStatement("SELECT coalesce(max(v),0) FROM versions WHERE doc=?")) {
            p.setString(1,doc);
            try(ResultSet r=p.executeQuery()){r.next(); return r.getInt(1);}
        }
    }
    synchronized int append(String doc, int expected, byte[] data, long now) throws Exception {
        authorize(now,true);
        require(doc.matches("[a-z0-9-]{1,64}") && data.length<=65536 && expected==version(doc));
        int v=expected+1;
        String aad=doc+"|"+v+"|text/plain";
        byte[] dek=random(32);
        db.setAutoCommit(false);
        try {
            if (v==1) update("INSERT INTO docs VALUES(?,0)",doc);
            require(update("INSERT INTO versions SELECT id,?,?,? FROM docs WHERE id=? AND trash=0",
                v,seal(master,"dek|"+aad,dek),seal(dek,aad,data),doc)==1);
            byte[] check=read(doc,v,now);
            try { require(MessageDigest.isEqual(data,check)); }
            finally { Arrays.fill(check,(byte)0); }
            db.commit();
            return v;
        } catch(Exception e) { db.rollback(); throw e; }
        finally { Arrays.fill(dek,(byte)0); db.setAutoCommit(true); }
    }
    byte[] read(String doc,int v,long now) throws Exception {
        authorize(now,true);
        try (PreparedStatement p=db.prepareStatement("SELECT wrapped,body FROM versions JOIN docs ON doc=id WHERE doc=? AND v=? AND trash=0")) {
            p.setString(1,doc); p.setInt(2,v);
            try(ResultSet r=p.executeQuery()) {
                require(r.next());
                String aad=doc+"|"+v+"|text/plain";
                byte[] dek=open(master,"dek|"+aad,r.getBytes(1));
                try { return open(dek,aad,r.getBytes(2)); }
                finally { Arrays.fill(dek,(byte)0); }
            }
        }
    }
    void trash(String doc, boolean move,long now) throws Exception {
        authorize(now,true);
        require(update("UPDATE docs SET trash=? WHERE id=? AND trash=?",move?1:0,doc,move?0:1)==1);
    }
    void audit(UUID job, String event) throws Exception {
        int seq=verify()+1;
        require(event.matches("[A-Z_]{1,32}"));
        String next=mac(auditKey,checkpoint+"|"+seq+"|"+job+"|"+event);
        update("INSERT INTO audit VALUES(?,?,?,?)",seq,job.toString(),event,next);
        checkpoint=next;
    }
    int verify() throws Exception {
        String head="0";
        int n=0;
        try(Statement s=db.createStatement();ResultSet r=s.executeQuery("SELECT * FROM audit ORDER BY seq")) {
            while(r.next()){
                require(++n==r.getInt(1));
                head=mac(auditKey,head+"|"+n+"|"+r.getString(2)+"|"+r.getString(3));
                require(head.equals(r.getString(4)));
            }
        }
        require(head.equals(checkpoint));
        return n;
    }
    public void close() throws SQLException {
        lock();
        Arrays.fill(master,(byte)0);
        Arrays.fill(auditKey,(byte)0);
        db.close();
    }
}
