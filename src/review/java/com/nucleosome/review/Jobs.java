package com.nucleosome.review;

import java.sql.*;
import java.util.UUID;
import static com.nucleosome.review.Crypto.require;

// One writer per service. A crash after a side effect requires reconciliation.
final class Jobs {
    enum State { WAITING, RUNNING, COMPLETE, FAILED, CANCELLED }
    record Attempt(UUID job,int number,String stage,String fingerprint) {}
    private final Connection db;
    Jobs(Connection connection) throws SQLException {
        db=connection;
        try(Statement s=db.createStatement()) {
            s.execute("""
                CREATE TABLE IF NOT EXISTS jobs(
                  job TEXT NOT NULL, attempt INTEGER NOT NULL CHECK(attempt>0),
                  stage TEXT NOT NULL, fingerprint TEXT NOT NULL,
                  state TEXT NOT NULL CHECK(state IN('WAITING','RUNNING','COMPLETE','FAILED','CANCELLED')),
                  hold TEXT, PRIMARY KEY(job,attempt))
                """);
            s.executeUpdate("UPDATE jobs SET state='FAILED',hold='UNKNOWN' WHERE state IN('WAITING','RUNNING')");
        }
    }
    private int execute(String sql,Object... args) throws SQLException {
        try(PreparedStatement p=db.prepareStatement(sql)){
            for(int i=0;i<args.length;i++)p.setObject(i+1,args[i]);
            return p.executeUpdate();
        }
    }
    Attempt begin(UUID id,String stage,String fingerprint) throws SQLException {
        require(stage.matches("[A-Z_]{1,32}") && fingerprint.matches("[a-f0-9]{64}"));
        execute("INSERT INTO jobs VALUES(?,1,?,?,'WAITING',NULL)",id.toString(),stage,fingerprint);
        return new Attempt(id,1,stage,fingerprint);
    }
    void move(Attempt a,State from,State to,String hold) throws SQLException {
        require((from==State.WAITING && (to==State.RUNNING || to==State.CANCELLED))
             || (from==State.RUNNING && (to==State.COMPLETE || to==State.FAILED || to==State.CANCELLED)));
        require(hold==null || (to==State.FAILED && hold.matches("POLICY|UNKNOWN|INTEGRITY")));
        require(execute("""
            UPDATE jobs SET state=?,hold=? WHERE job=? AND attempt=? AND stage=? AND fingerprint=? AND state=?
            """,to.name(),hold,a.job.toString(),a.number,a.stage,a.fingerprint,from.name())==1);
    }
    Attempt retry(Attempt old,boolean explicit,boolean authorized,boolean reconciled,String current) throws SQLException {
        require(explicit && authorized && reconciled && old.fingerprint.equals(current));
        require(execute("""
            INSERT INTO jobs SELECT job,attempt+1,stage,fingerprint,'WAITING',NULL FROM jobs
            WHERE job=? AND attempt=? AND stage=? AND fingerprint=? AND state='FAILED'
            AND attempt=(SELECT max(attempt) FROM jobs WHERE job=?)
            """,old.job.toString(),old.number,old.stage,current,old.job.toString())==1);
        return new Attempt(old.job,old.number+1,old.stage,current);
    }
    String status(Attempt a) throws SQLException {
        try(PreparedStatement p=db.prepareStatement("SELECT state,hold FROM jobs WHERE job=? AND attempt=?")){
            p.setString(1,a.job.toString());p.setInt(2,a.number);
            try(ResultSet r=p.executeQuery()){require(r.next());return r.getString(1)+"/"+r.getString(2);}
        }
    }
}
