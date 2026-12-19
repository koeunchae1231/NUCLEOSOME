package com.nucleosome.review;

import java.util.*;
import java.util.concurrent.*;
import java.nio.file.*;
import java.sql.*;
import javax.crypto.AEADBadTagException;
import static java.nio.charset.StandardCharsets.UTF_8;
import static com.nucleosome.review.Crypto.*;
import static com.nucleosome.review.Worker.*;
import static com.nucleosome.review.Publication.*;

public final class Checks {
    interface Trial { void run() throws Exception; }
    static int count;
    static void check(boolean ok,String label){
        if(!ok)throw new AssertionError(label);
        System.out.println("PASS "+(++count)+" "+label);
    }
    static void deny(String label,Trial t) throws Exception {
        try {t.run();} catch(SecurityException|AEADBadTagException expected){check(true,label);return;}
        throw new AssertionError("Allowed "+label);
    }
    static void crypto() throws Exception {
        byte[] key=random(32), plain=random(4096), box=seal(key,"a|1|txt",plain);
        check(Arrays.equals(open(key,"a|1|txt",box),plain),"T04 AES 4096 bytes");
        deny("T04 AAD",()->open(key,"b|1|txt",box));
        box[14]^=1;
        deny("T04 tag",()->open(key,"a|1|txt",box));
        byte[] old=random(32),fresh=random(32);
        long start=System.nanoTime();
        var first=Keys.Envelope.wrap(1,key,"test-only".toCharArray(),old);
        System.out.println("Argon2id + wrap ms="+(System.nanoTime()-start)/1000000);
        check(Arrays.equals(first.unlock("test-only".toCharArray()),key),"T05 password unlock");
        deny("T05 wrong password",()->first.unlock("wrong".toCharArray()));
        var second=Keys.Envelope.wrap(2,first.recover(old,1),"changed".toCharArray(),fresh);
        var snapshot=Recovery.Snapshot.take(old,1,1,plain);
        var history=new Recovery.History();
        history.save(snapshot,0,false);
        for(int day=1;day<=32;day++)history.save(snapshot,day,true);
        check(history.automaticCount()==30 && history.latestManual()==snapshot,"T05 automatic cap + manual");
        deny("T05 same day",()->history.save(snapshot,32,true));
        check(Arrays.equals(snapshot.restore(old,1),plain),"T05 snapshot");
        deny("T05 wrong generation",()->snapshot.restore(old,2));
        snapshot.encrypted()[0]^=1;
        deny("T05 backup tamper",()->snapshot.restore(old,1));
        deny("T05 old key active",()->second.recover(old,2));
        deny("T05 stale generation",()->first.recover(old,2));
        check(Arrays.equals(first.recover(old,1),second.recover(fresh,2)),"T05 historical copy still opens");
    }
    static void vault() throws Exception {
        byte[] seed="12345678901234567890".getBytes(UTF_8), code=random(32),root=random(32);
        check(Vault.totp(seed,1).equals("287082"),"T03 TOTP vector");
        Path file=Files.createTempFile(Path.of("target/review-build"),"fixture",".sqlite");
        String url="jdbc:sqlite:"+file.toAbsolutePath();
        try {
            try(var v=new Vault(url,root)){
                v.enroll(code);
                for(int i=0;i<5;i++)check(v.authenticate(false,seed,null,null,59)
                    .equals(i==4?"FACTOR":"PASSWORD"),"T03 password "+(i+1));
            }
            try(var v=new Vault(url,root)){
                check(v.authenticate(true,seed,null,null,59).equals("FACTOR"),"T03 reopen");
                check(v.authenticate(true,seed,"287082",null,59).equals("OPEN"),"T03 TOTP accepted");
                check(v.active(658)&&!v.active(659)&&v.session(659)&&!v.session(1859),"T03 independent timeout");
                for(int i=0;i<5;i++) v.authenticate(false,seed,null,null,59);
                check(v.authenticate(true,seed,"287082",null,59).equals("FACTOR"),"T03 TOTP replay");
                check(v.authenticate(true,seed,null,code,59).equals("OPEN"),"T03 recovery");
                for(int i=0;i<5;i++)v.authenticate(false,seed,null,null,60);
                for(int i=0;i<5;i++)check(v.authenticate(true,seed,i%2==0?null:"invalid",i%2==0?code:null,60)
                    .equals(i==4?"HIGH_LOCK":"FACTOR"),"T03 mixed failures / consumed code "+(i+1));
            }
            try(var v=new Vault(url,root)){
                check(v.authenticate(true,seed,Vault.totp(seed,2),null,60).equals("HIGH_LOCK"),"T03 high lock restart");
                var emergency=new Recovery.Emergency();
                var dir=Files.createTempDirectory(Path.of("target/review-build"),"emergency");
                Path current=dir.resolve("current"), failed=dir.resolve("failed"), next=dir.resolve("next");
                try {
                    emergency.issue(current,"demo".toCharArray(),"demo".toCharArray(),0,false);
                    deny("T03 wrong confirmation",()->emergency.issue(failed,"new".toCharArray(),"other".toCharArray(),1,true));
                    check(!emergency.reminder(2591999) && emergency.reminder(2592000) && !emergency.reminder(2592001),"T03 30 day once");
                    deny("T03 emergency password",()->v.emergency(emergency,current,"bad".toCharArray()));
                    v.emergency(emergency,current,"demo".toCharArray());
                    check(!v.active(60),"T03 emergency cannot decrypt");
                    check(v.authenticate(true,seed,Vault.totp(seed,2),null,60).equals("OPEN"),"T03 normal after emergency");
                    emergency.issue(next,"new".toCharArray(),"new".toCharArray(),2592002,true);
                    deny("T03 old emergency",()->emergency.verify(current,"demo".toCharArray()));
                    byte[] forged=Files.readAllBytes(next); forged[50]^=1; Files.write(next,forged);
                    deny("T03 emergency tamper",()->emergency.verify(next,"new".toCharArray()));
                } finally {
                    for(Path path:List.of(current,failed,next,dir))Files.deleteIfExists(path);
                }
            }
        } finally {Files.delete(file);}
        try(var v=new Vault("jdbc:sqlite::memory:",root)){
            v.enroll(code);
            v.authenticate(true,seed,null,null,0);
            for(int i=0;i<43200;i+=1200)v.authorize(i,false);
            check(!v.session(43200),"T03 max 12h");
            v.authenticate(true,seed,null,null,43201);
            byte[] data=random(500);
            check(v.append("doc",0,data,43201)==1,"T06 v1");
            deny("T06 stale version",()->v.append("doc",0,data,43201));
            v.append("doc",1,random(500),43201);
            v.append("doc",2,v.read("doc",1,43201),43201);
            check(Arrays.equals(v.read("doc",3,43201),data),"T06 restore as v3");
            v.trash("doc",true,43201);
            deny("T06 trash",()->v.read("doc",3,43201));
            v.trash("doc",false,43201);
            check(Arrays.equals(v.read("doc",3,43201),data),"T06 untrash");
            deny("T06 limit",()->v.append("doc",3,new byte[65537],43201));
            v.lock();
            deny("T06 locked",()->v.read("doc",3,43201));
        }
        for(String sql:List.of("DELETE FROM audit WHERE seq=2","UPDATE audit SET event='OTHER' WHERE seq=1","DELETE FROM audit WHERE seq=1")){
            Path db=Files.createTempFile(Path.of("target/review-build"),"audit",".sqlite");
            String jdbc="jdbc:sqlite:"+db.toAbsolutePath();
            try(var v=new Vault(jdbc,root);var c=DriverManager.getConnection(jdbc);var s=c.createStatement()){
                v.audit(UUID.randomUUID(),"ADD");v.audit(UUID.randomUUID(),"VIEW");
                check(v.verify()==2,"T11 valid");
                s.executeUpdate(sql);
                deny("T11 "+sql,v::verify);
            } finally {Files.delete(db);}
        }
    }
    static void jobs() throws Exception {
        Path file=Files.createTempFile(Path.of("target/review-build"),"jobs",".sqlite");
        String url="jdbc:sqlite:"+file.toAbsolutePath();
        Jobs.Attempt original;
        String hash=token();
        try {
            try(var db=DriverManager.getConnection(url)){
                Jobs jobs=new Jobs(db);
                original=jobs.begin(UUID.randomUUID(),"ADD",hash);
                deny("T06 waiting to complete",()->jobs.move(original,Jobs.State.WAITING,Jobs.State.COMPLETE,null));
                jobs.move(original,Jobs.State.WAITING,Jobs.State.RUNNING,null);
            }
            try(var db=DriverManager.getConnection(url)){
                Jobs jobs=new Jobs(db);
                check(jobs.status(original).equals("FAILED/UNKNOWN"),"T06 reopen interrupted job");
                deny("T06 automatic retry",()->jobs.retry(original,false,true,true,hash));
                deny("T06 unauthorized retry",()->jobs.retry(original,true,false,true,hash));
                deny("T06 ambiguous retry",()->jobs.retry(original,true,true,false,hash));
                deny("T06 changed input",()->jobs.retry(original,true,true,true,token()));
                var attempt=jobs.retry(original,true,true,true,hash);
                check(attempt.number()==2 && attempt.job().equals(original.job()),"T06 retry attempt two");
                deny("T06 duplicate retry",()->jobs.retry(original,true,true,true,hash));
                jobs.move(attempt,Jobs.State.WAITING,Jobs.State.CANCELLED,null);
                deny("T06 cancelled retry",()->jobs.retry(attempt,true,true,true,hash));
            }
        } finally {Files.delete(file);}
    }
    static void publication() throws Exception {
        int tp=0,tn=0;
        for(String line:List.of(SOURCE,"010-0000-0000","123456-1234567","1234 5678 1234 5678","가상로 123"))
            if(assess(line,true,false,false)==Verdict.BLOCK)tp++;
        for(String line:List.of(CLEAN,"hello","report 2030"))
            if(assess(line,true,false,false)==Verdict.READY)tn++;
        check(tp==5 && tn==3,"T08 labelled text TP="+tp+" TN="+tn+" FP="+(3-tn)+" FN="+(5-tp));
        check(assess(CLEAN,false,false,false)==Verdict.HOLD && assess(CLEAN,true,true,false)==Verdict.REVIEW
            && assess(CLEAN,true,false,true)==Verdict.WARNING,"T08 incomplete uncertain low");
        var pub=new Publication();
        deny("T09 no scan",()->pub.approve(1,true));
        pub.inspect(SOURCE,1,UUID.randomUUID(),false);
        deny("T08 remaining email",()->pub.approve(1,true));
        pub.inspect(SOURCE,1,UUID.randomUUID(),true);
        deny("T09 no consent",()->pub.approve(1,false));
        deny("T09 stale",()->pub.approve(2,true));
        var field=Publication.class.getDeclaredField("candidate");field.setAccessible(true);
        ((byte[])field.get(pub))[0]^=1;
        deny("T09 changed bytes",()->pub.approve(1,true));
        byte[] password=random(32);
        deny("T09 invalidated",()->pub.approve(1,true));
        pub.inspect(SOURCE,1,UUID.randomUUID(),true);
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()){
            List<Future<Boolean>> futures=new ArrayList<>();
            for(int i=0;i<16;i++)futures.add(pool.submit(()->{
                try{pub.approve(1,true);return true;}catch(SecurityException denied){return false;}
            }));
            int winners=0;
            for(var f:futures)if(f.get())winners++;
            check(winners==1,"T09 1/16 approval");
        }
        var online=pub.publish(java.time.Instant.now().getEpochSecond(),password,false);
        try(var https=new Loopback(online)){
            check(https.fetch("bad",password,false).statusCode()==403,"T10 TLS wrong link");
            check(https.fetch(online.link,random(32),false).statusCode()==403,"T10 TLS wrong credential");
            check(https.fetch(online.link,password,true).statusCode()==403,"T10 TLS download disabled");
            var result=https.fetch(online.link,password,false);
            check(result.statusCode()==200 && extract(result.body()).equals(CLEAN),"T10 TLS PDF view");
            online.revoke();
            check(https.fetch(online.link,password,false).statusCode()==403,"T10 TLS revoked");
        }
        var share=pub.publish(0,password,false);
        deny("T10 link",()->share.login("other",password,1));
        deny("T10 password",()->share.login(share.link,random(32),1));
        String ticket=share.login(share.link,password,1);
        check(extract(share.get(ticket,false,1)).equals(CLEAN),"T10 approved text");
        deny("T10 download",()->share.get(ticket,true,2));
        share.revoke();
        deny("T10 revoked ticket",()->share.get(ticket,false,2));
        var expiring=pub.publish(0,password,true);
        String session=expiring.login(expiring.link,password,1);
        deny("T10 7 days",()->expiring.get(session,false,604800));
    }
    static void ipc() throws Exception {
        byte[] key=random(32);
        Worker w=new Worker(key);
        Request q=new Request(UUID.randomUUID(),UUID.randomUUID(),Op.SETUP,"fixture","review:SETUP",0,0,30,"builtin");
        String proof=mac(key,"Q|"+q.body());
        deny("T02 forged",()->w.accept(q,"bad",1));
        deny("T02 expiry",()->w.accept(q,proof,30));
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()){
            List<Future<Response>> replies=new ArrayList<>();
            for(int i=0;i<12;i++)replies.add(pool.submit(()->w.accept(q,proof,1)));
            Set<Response> unique=new HashSet<>();
            for(var f:replies)unique.add(f.get());
            check(unique.size()==1 && unique.iterator().next().code().equals("OK"),"T02 12 concurrent identical replies");
        }
        for(String body:List.of(q.body().replace("fixture","different"),q.body().replace("review:SETUP","review:ADD"),
                q.body().replace("|0|0|","|1|0|")))
            deny("T02 altered request",()->w.accept(Request.parse(body),mac(key,"Q|"+body),1));
        Request login=new Request(UUID.randomUUID(),UUID.randomUUID(),Op.LOGIN,"fixture","review:LOGIN",0,0,30,"builtin");
        check(w.accept(login,mac(key,"Q|"+login.body()),1).code().equals("OK"),"T02 login");
        Request add=new Request(UUID.randomUUID(),UUID.randomUUID(),Op.ADD,"fixture","review:ADD",0,0,30,"builtin");
        try(var pool=Executors.newVirtualThreadPerTaskExecutor()){
            List<Future<Response>> replies=new ArrayList<>();
            for(int i=0;i<12;i++)replies.add(pool.submit(()->w.accept(add,mac(key,"Q|"+add.body()),1)));
            Set<Response> unique=new HashSet<>();
            for(var f:replies)unique.add(f.get());
            check(unique.size()==1 && unique.iterator().next().version()==1 && unique.iterator().next().code().equals("OK"),"T02 concurrent ADD one version");
        }
        w.close();
        deny("T02 revoked",()->w.accept(q,proof,1));
        boolean countLocked=false;
        try(var client=new Client()){
            for(Op op:List.of(Op.SETUP,Op.LOGIN,Op.ADD,Op.VIEW,Op.BACKUP,Op.RECOVER,Op.SCAN,Op.REDACT,Op.APPROVE,
                    Op.SHARE,Op.ACCESS,Op.LOCK,Op.VIEW,Op.REVOKE,Op.ACCESS,Op.LOGIN,Op.VIEW,Op.AUDIT)){
                String expected=op==Op.SCAN?"BLOCKED":(countLocked && (op==Op.VIEW||op==Op.ACCESS))?"DENIED":"OK";
                String[] reply=client.call(op);
                check(expected.equals(reply[2]),"T12 JVM IPC "+op+" "+reply[2]);
                if(op==Op.LOCK)countLocked=true;
                if(op==Op.LOGIN)countLocked=false;
            }
        }
    }

    public static void main(String[] args)throws Exception{
        crypto();vault();jobs();publication();ipc();
        System.out.println("Synthetic checks passed: "+count);
    }
}
