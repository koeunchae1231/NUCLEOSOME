package com.nucleosome.local;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.scheduling.annotation.Scheduled;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.TimeUnit;
import javax.crypto.AEADBadTagException;
import static java.nio.charset.StandardCharsets.UTF_8;
import static com.nucleosome.local.Crypto.*;
import static com.nucleosome.local.VaultRepository.*;

@Service
final class VaultService implements AutoCloseable {
    record Credentials(String password){}
    record Input(String name,String folder,String tags,byte[] data,int expected){}
    record Meta(String name,String folder,String tags,String type){}
    record Item(String id,Meta meta,int latest,boolean trash){}
    record Snapshot(int version,long created){}
    record View(Item item,int version,Inspector.Report report,List<Snapshot> versions){}
    static final class Integrity extends RuntimeException {}
    static final class Invalid extends RuntimeException {}
    static final class Conflict extends RuntimeException {}
    private final VaultRepository repo;
    private final ObjectMapper json;
    private byte[] root,audit;
    private String session;
    private long touched;
    private final long idleNanos;
    private long lastSeq;
    private String lastHead;

    VaultService(VaultRepository repo,ObjectMapper mapper,
        @org.springframework.beans.factory.annotation.Value("${vault.timeout:600}") int seconds) {
        this.repo=repo;
        this.json=mapper;
        this.idleNanos=TimeUnit.SECONDS.toNanos(Math.max(1,seconds));
    }
    static boolean matches(String expected,String actual){
        return expected!=null && actual!=null && MessageDigest.isEqual(expected.getBytes(UTF_8),actual.getBytes(UTF_8));
    }
    synchronized boolean initialized()throws Exception{return repo.account()!=null;}

    synchronized String login(Credentials credentials,boolean setup)throws Exception {
        expire();
        if(root!=null && setup)throw new Conflict();
        Account account=repo.account();
        if(setup!=(account==null)) throw new Conflict();
        if(setup && (!repo.events().isEmpty() || !repo.documents(null).isEmpty()))throw new Integrity();
        String pw=credentials.password();
        if(pw==null || pw.length()>128 || pw.length()<10 || pw.isBlank())throw new Invalid();
        byte[] salt=setup?random(16):account.salt();
        byte[] kek=Keys.derive(pw.toCharArray(),salt);
        byte[] bundle=null;
        try {
            try {bundle=setup?random(64):open(kek,"NUCLEOSOME/account/1",account.envelope());}
            catch(AEADBadTagException wrong){
                repo.change("UPDATE account SET failures=failures+1 WHERE id=1");
                throw new SecurityException();
            }
            if(root!=null){
                // A correct password while already unlocked replaces the old session (e.g. the UI lost its token).
                repo.transaction(()->{verify();log("SESSION_REPLACED","-");return null;});
                clear();
            }
            root=Arrays.copyOfRange(bundle,0,32);
            audit=Arrays.copyOfRange(bundle,32,64);
            byte[] envelope=setup?seal(kek,"NUCLEOSOME/account/1",bundle):null;
            repo.transaction(()->{
                if(setup)repo.change("INSERT INTO account(id,salt,envelope,head) VALUES(1,?,?,?)",salt,envelope,"0");
                verify();
                if(!setup && account.failures()>0){
                    log("LOGIN_FAILURES_"+account.failures(),"-");
                    repo.change("UPDATE account SET failures=0 WHERE id=1");
                }
                log(setup?"SETUP":"LOGIN","-");
                return null;
            });
            touched=System.nanoTime();
            return session=token();
        }catch(Exception e){clear();throw e;}
        finally {
            Arrays.fill(kek,(byte)0);
            if(bundle!=null)Arrays.fill(bundle,(byte)0);
        }
    }
    private void clear(){
        if(root!=null)Arrays.fill(root,(byte)0);
        if(audit!=null)Arrays.fill(audit,(byte)0);
        root=audit=null;
        session=null;
    }
    private List<Entry> verify()throws Exception {
        var events=repo.events();
        String head="0";
        long seq=0;
        for(var e:events){
            if(e.seq()!=++seq)throw new Integrity();
            head=mac(audit,head+"|"+seq+"|"+e.time()+"|"+e.action()+"|"+e.target());
            if(!matches(head,e.chain()))throw new Integrity();
        }
        if(!matches(head,repo.account().head()))throw new Integrity();
        lastHead=head;
        lastSeq=seq;
        return events;
    }
    private void log(String action,String target)throws Exception {
        long now=System.currentTimeMillis();
        lastHead=mac(audit,lastHead+"|"+(++lastSeq)+"|"+now+"|"+action+"|"+target);
        repo.change("INSERT INTO audit VALUES(?,?,?,?,?)",lastSeq,now,action,target,lastHead);
        repo.change("UPDATE account SET head=? WHERE id=1",lastHead);
    }
    private void end(String reason)throws Exception{
        try {repo.transaction(()->{verify();log(reason,"-");return null;});}
        finally {clear();}
    }
    @Scheduled(fixedDelay=1000)
    synchronized void expire()throws Exception {
        if(root!=null && System.nanoTime()-touched>=idleNanos)end("AUTO_LOCK");
    }
    synchronized boolean active(String auth)throws Exception {
        expire();
        return session!=null && matches("Bearer "+session,auth);
    }
    synchronized void lock(String auth)throws Exception {
        require(active(auth));
        end("LOCK");
    }
    @Override public synchronized void close()throws Exception {if(root!=null)end("EXIT");}

    private synchronized <T>T run(String auth,Work<T> operation)throws Exception{
        require(active(auth));
        try {
            T result=repo.transaction(()->{verify();return operation.run();});
            touched=System.nanoTime();
            return result;
        }catch(AEADBadTagException|Integrity|SecurityException e){
            clear();
            throw new Integrity();
        }
    }
    List<Entry> audit(String auth)throws Exception{
        return run(auth,()->repo.events().reversed());
    }
    private String context(String id,int latest,boolean trash){
        return "meta|"+id+"|"+latest+"|"+trash;
    }
    private Item decode(Doc doc)throws Exception{
        byte[] buf=open(root,context(doc.id(),doc.latest(),doc.trash()),doc.metadata());
        try{return new Item(doc.id(),json.readValue(buf,Meta.class),doc.latest(),doc.trash());}
        finally {Arrays.fill(buf,(byte)0);}
    }
    private Item item(String id)throws Exception {
        List<Doc> docs=repo.documents(id);
        if(docs.size()!=1)throw new NoSuchElementException();
        return decode(docs.getFirst());
    }
    private void save(Item item,int previous)throws Exception{
        byte[] buf=json.writeValueAsBytes(item.meta);
        try {
            byte[] encrypted=seal(root,context(item.id,item.latest,item.trash),buf);
            if(previous==0)repo.change("INSERT INTO documents VALUES(?,?,1,0)",item.id,encrypted);
            else repo.change("UPDATE documents SET metadata=?,latest=?,trash=? WHERE id=? AND latest=?",
                encrypted,item.latest,item.trash?1:0,item.id,previous);
        }finally{Arrays.fill(buf,(byte)0);}
    }
    List<Item> list(String auth,String query,boolean trash)throws Exception{
        return run(auth,()->{
            var result=new ArrayList<Item>();
            for(Doc doc:repo.documents(null)){
                Item item=decode(doc);
                Meta m=item.meta;
                if(trash==item.trash && (m.name+" "+m.folder+" "+m.tags).toLowerCase(Locale.ROOT)
                    .contains(query.strip().toLowerCase(Locale.ROOT)))result.add(item);
            }
            return result;
        });
    }
    private static String clean(String value,int max){
        if(value==null || value.length()>max || value.chars().anyMatch(Character::isISOControl))throw new Invalid();
        return value.strip();
    }
    private static String type(String name){
        String lower=clean(name,240).toLowerCase(Locale.ROOT);
        if(lower.contains("/")||lower.contains("\\")||!(lower.endsWith(".txt")||lower.endsWith(".pdf")))throw new Invalid();
        return lower.substring(lower.length()-3);
    }
    private byte[] read(Item item,int version)throws Exception {
        if(item.trash || version<1 || version>item.latest)throw new Conflict();
        Blob stored=repo.version(item.id,version);
        String aad=item.id+"|"+version+"|"+item.meta.type+"|"+stored.created();
        byte[] dek=open(root,"key|"+aad,stored.wrapped());
        try{return open(dek,aad,stored.body());}
        finally{Arrays.fill(dek,(byte)0);}
    }
    private Item append(Item previous,Meta meta,byte[] bytes,String action)throws Exception {
        int old=previous==null?0:previous.latest;
        String id=previous==null?UUID.randomUUID().toString():previous.id;
        Item next=new Item(id,meta,old+1,false);
        long created=System.currentTimeMillis();
        String aad=id+"|"+next.latest+"|"+meta.type+"|"+created;
        byte[] dek=random(32);
        try{
            save(next,old);
            repo.change("INSERT INTO versions VALUES(?,?,?,?,?)",id,next.latest,created,
                seal(root,"key|"+aad,dek),seal(dek,aad,bytes));
            byte[] check=read(next,next.latest);
            try {if(!MessageDigest.isEqual(bytes,check))throw new Integrity();}
            finally{Arrays.fill(check,(byte)0);}
            log(action,id);
            return next;
        }finally{Arrays.fill(dek,(byte)0);}
    }
    Item upload(String auth,String id,Input in)throws Exception {
        try{
            return run(auth,()->{
                String type=type(in.name);
                Item previous=id==null?null:item(id);
                if(previous!=null && (previous.trash || previous.latest!=in.expected || !previous.meta.type.equals(type)))
                    throw new Conflict();
                Meta meta=previous==null?new Meta(clean(in.name,240),clean(in.folder,100),clean(in.tags,240),type):previous.meta;
                try {Inspector.inspect(type,in.data);}
                catch(Exception error){throw new Invalid();}
                return append(previous,meta,in.data,previous==null?"IMPORT":"VERSION");
            });
        }finally{if(in.data!=null)Arrays.fill(in.data,(byte)0);}
    }
    View view(String auth,String id,int v)throws Exception {
        return run(auth,()->{
            Item item=item(id);
            int number=v==0?item.latest:v;
            byte[] bytes=read(item,number);
            try {
                var report=Inspector.inspect(item.meta.type,bytes);
                var versions=repo.rows("SELECT version,created FROM versions WHERE doc=? ORDER BY version DESC",
                    r->new Snapshot(r.getInt(1),r.getLong(2)),id);
                log(report.findings().isEmpty()?"VIEW":"VIEW_DLP_ALERT",id);
                return new View(item,number,report,versions);
            }finally{Arrays.fill(bytes,(byte)0);}
        });
    }
    byte[] page(String auth,String id,int v,int page)throws Exception {
        return run(auth,()->{
            Item item=item(id);
            if(!item.meta.type.equals("pdf"))throw new Invalid();
            byte[] bytes=read(item,v);
            try {return Inspector.page(bytes,page);}
            finally {Arrays.fill(bytes,(byte)0);}
        });
    }
    Item change(String auth,String id,String action,int expected,int version,String folder,String tags)throws Exception{
        return run(auth,()->{
            Item old=item(id);
            if(old.latest!=expected)throw new Conflict();
            if(action.equals("purge")){
                if(!old.trash)throw new Conflict();
                repo.change("DELETE FROM documents WHERE id=? AND trash=1",id);
                log("PURGE",id);
                return old;
            }
            if(action.equals("restore")){
                byte[] data=read(old,version);
                try{return append(old,old.meta,data,"RESTORE");}
                finally{Arrays.fill(data,(byte)0);}
            }
            Meta meta=old.meta;
            switch(action){
                case "metadata" -> {
                    if(old.trash)throw new Conflict();
                    meta=new Meta(meta.name,clean(folder,100),clean(tags,240),meta.type);
                }
                case "trash" -> {if(old.trash)throw new Conflict();}
                case "untrash" -> {if(!old.trash)throw new Conflict();}
                default -> throw new Invalid();
            }
            Item updated=new Item(id,meta,expected,action.equals("trash"));
            save(updated,old.latest);
            log(action.toUpperCase(Locale.ROOT),id);
            return updated;
        });
    }
}
