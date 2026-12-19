package com.nucleosome.review;

import java.io.*;
import java.util.*;
import java.time.Instant;
import java.security.MessageDigest;
import static java.nio.charset.StandardCharsets.UTF_8;
import static com.nucleosome.review.Crypto.*;
import static com.nucleosome.review.Jobs.State.*;

public final class Worker implements AutoCloseable {
    enum Op {
        SETUP, LOGIN, LOCK, STATUS, ADD, VIEW, RESTORE_FIRST, TRASH, UNTRASH, BACKUP, RECOVER,
        SCAN, REDACT, APPROVE, SHARE, ACCESS, REVOKE, AUDIT;
        boolean original() {
            return switch(this) {
                case BACKUP,RECOVER,ADD,VIEW,RESTORE_FIRST,TRASH,UNTRASH,SCAN,REDACT,APPROVE -> true;
                default -> false;
            };
        }
    }
    record Request(UUID request,UUID job,Op operation,String target,String scope,int version,
                   long issued,long expires,String payload) {
        String body() {
            return String.join("|",request.toString(),job.toString(),operation.name(),target,scope,
                ""+version,""+issued,""+expires,payload);
        }
        static Request parse(String body) {
            String[] f=body.split("\\|",-1);
            require(f.length==9);
            return new Request(UUID.fromString(f[0]),UUID.fromString(f[1]),Op.valueOf(f[2]),f[3],
                f[4],Integer.parseInt(f[5]),Long.parseLong(f[6]),Long.parseLong(f[7]),f[8]);
        }
    }
    record Response(UUID request,UUID job,String code,String stage,int version,String integrity,
                    boolean retryable,String category,String message) implements Serializable {
        String body() {
            return String.join("|",""+request,""+job,code,stage,""+version,integrity,
                ""+retryable,category,message);
        }
    }
    record Receipt(String fingerprint,Response response) {}
    private final Map<UUID,Receipt> used=new HashMap<>();
    private final Set<UUID> jobs=new HashSet<>();
    private final byte[] channel, seed=random(20), password=random(32), shareSecret=random(32);
    private final Publication pdf=new Publication();
    private Publication.Share share;
    private final byte[] recovery=random(32);
    private final Recovery.History history=new Recovery.History();
    private Vault vault;
    private Keys.Envelope envelope;
    private boolean revoked;
    private static final String DOC="fixture";
    Worker(byte[] key){ channel=key.clone(); }
    private char[] fixturePassword(){return HexFormat.of().formatHex(password).toCharArray();}
    synchronized Response accept(Request q,String proof,long now) throws Exception {
        require(!revoked && MessageDigest.isEqual(mac(channel,"Q|"+q.body()).getBytes(UTF_8),proof.getBytes(UTF_8)));
        require(q.issued>=0 && now>=q.issued && now<q.expires && q.expires-q.issued<=30
            && DOC.equals(q.target) && q.scope.equals("review:"+q.operation) && q.payload.equals("builtin"));
        if(share!=null && share.expire(now)) share=null;
        if(vault!=null && !vault.active(now)) pdf.clear();
        Receipt previous=used.get(q.request);
        if(previous!=null) {
            require(previous.fingerprint.equals(proof) && previous.response!=null);
            if(q.operation!=Op.SETUP && q.operation!=Op.LOCK)
                vault.authorize(now,q.operation.original());
            require(q.operation!=Op.ACCESS && q.operation!=Op.STATUS && q.operation!=Op.VIEW);
            return previous.response;
        }
        require(used.size()<16384 && jobs.add(q.job));
        used.put(q.request,new Receipt(proof,null));
        String message;
        Jobs.Attempt attempt=null;
        try {
            if(q.operation!=Op.SETUP && q.operation!=Op.LOGIN && q.operation!=Op.STATUS && q.operation!=Op.LOCK)
                vault.authorize(now,q.operation.original());
            if(q.operation.original())
                require(q.version==(vault==null?0:vault.version(DOC)));
            if(vault!=null && q.operation!=Op.STATUS && q.operation!=Op.LOCK && q.operation!=Op.SETUP) {
                String hash=HexFormat.of().formatHex(sha(q.body().getBytes(UTF_8)));
                attempt=vault.jobs.begin(q.job,q.operation.name(),hash);
                vault.jobs.move(attempt,WAITING,RUNNING,null);
            }
            message=run(q,now);
            if(vault!=null && q.operation!=Op.STATUS) vault.audit(q.job,q.operation.name());
            if(attempt!=null){
                if(q.operation==Op.SCAN) vault.jobs.move(attempt,RUNNING,FAILED,"POLICY");
                else vault.jobs.move(attempt,RUNNING,COMPLETE,null);
            }
        } catch(Exception failure) {
            pdf.clear();
            if(attempt!=null) vault.jobs.move(attempt,RUNNING,FAILED,"UNKNOWN");
            return response(q,now,"DENIED","정책 거부 또는 상태 불일치 · 잠금과 이전 단계를 확인하세요.");
        }
        String code=q.operation==Op.SCAN?"BLOCKED":"OK";
        Response result=response(q,now,code,message);
        if(q.operation!=Op.VIEW && q.operation!=Op.ACCESS && q.operation!=Op.STATUS && q.operation!=Op.REDACT)
            used.put(q.request,new Receipt(proof,result));
        return result;
    }
    private Response response(Request q,long now,String code,String message) throws Exception {
        int v=vault!=null && vault.active(now)?vault.version(DOC):0;
        return new Response(q.request,q.job,code,q.operation.name(),v,
            HexFormat.of().formatHex(sha(message.getBytes(UTF_8))),false,
            code.equals("OK")?"NONE":"POLICY",message);
    }
    private String run(Request q,long now) throws Exception {
        switch(q.operation) {
            case SETUP -> {
                require(vault==null);
                byte[] root=random(32);
                try {
                    envelope=Keys.Envelope.wrap(1,root,fixturePassword(),recovery);
                    vault=new Vault("jdbc:sqlite::memory:",root);
                    vault.enroll(random(32));
                } finally { Arrays.fill(root,(byte)0); }
                return "합성 키 봉투 생성 · 자동 발급한 시험 자격으로 로그인하세요.";
            }
            case LOGIN -> {
                byte[] root=envelope.unlock(fixturePassword());
                Arrays.fill(root,(byte)0);
                require(vault.authenticate(true,seed,null,null,now).equals("OPEN"));
                return "시험 자격 확인 · 잠금 해제";
            }
            case LOCK -> {
                if(vault!=null) vault.lock();
                pdf.clear();
                return "원본 잠김";
            }
            case STATUS -> { return vault!=null && vault.active(now)?"열림":"잠김"; }
            case ADD -> {
                pdf.clear();
                return "합성 TXT 등록 · v"+vault.append(DOC,q.version,Publication.SOURCE.getBytes(UTF_8),now);
            }
            case BACKUP -> {
                byte[] data=vault.read(DOC,q.version,now);
                try {
                    var snapshot=Recovery.Snapshot.take(recovery,1,q.version,data);
                    history.save(snapshot,now/86400,false);
                    return "메모리 수동 백업 · v"+q.version;
                } finally {Arrays.fill(data,(byte)0);}
            }
            case RECOVER -> {
                byte[] data=history.latestManual().restore(recovery,1);
                try {
                    pdf.clear();
                    return "수동 백업에서 새 버전 복원 · v"+vault.append(DOC,q.version,data,now);
                } finally {Arrays.fill(data,(byte)0);}
            }
            case TRASH, UNTRASH -> {
                pdf.clear();
                vault.trash(DOC,q.operation==Op.TRASH,now);
                return q.operation==Op.TRASH?"암호화 휴지통 이동":"원본 복원";
            }
            case VIEW, RESTORE_FIRST, SCAN, REDACT -> {
                byte[] data=vault.read(DOC,q.operation==Op.RESTORE_FIRST?1:q.version,now);
                try {
                    if(q.operation==Op.RESTORE_FIRST) {
                        pdf.clear();
                        return "첫 버전 복원 · v"+vault.append(DOC,q.version,data,now);
                    }
                    if(q.operation==Op.VIEW) return new String(data,UTF_8);
                    return pdf.inspect(new String(data,UTF_8),q.version,q.job,q.operation==Op.REDACT);
                } finally {Arrays.fill(data,(byte)0);}
            }
            case APPROVE -> {
                pdf.approve(q.version,true);
                return "합성 PDF 등록 · v"+q.version+" · 실제 전송 차단";
            }
            case SHARE -> {
                require(share==null && pdf.hasCopy());
                share=pdf.publish(now,shareSecret,false);
                return "메모리 공유 · v"+pdf.latest()+" · 7일 · 다운로드 금지";
            }
            case ACCESS -> {
                String ticket=share.login(share.link,shareSecret,now);
                return "시험 열람 · "+Publication.extract(share.get(ticket,false,now));
            }
            case REVOKE -> {
                share.revoke();
                share=null;
                return "시험 공유 철회 · 이미 전달된 자료는 회수할 수 없습니다.";
            }
            case AUDIT -> {return "감사 체인 일치 · 이전 이벤트 "+vault.verify()+"건";}
            default -> throw new SecurityException();
        }
    }
    public synchronized void close() throws Exception {
        revoked=true;
        if(share!=null) share.revoke();
        if(vault!=null) vault.close();
        Arrays.fill(recovery,(byte)0);
        Arrays.fill(channel,(byte)0);
        Arrays.fill(shareSecret,(byte)0);
        Arrays.fill(password,(byte)0);
        Arrays.fill(seed,(byte)0);
    }
    public static void main(String[] args) throws Exception {
        require(Arrays.equals(args,new String[]{"--synthetic"}));
        var in=new DataInputStream(System.in);
        var out=new DataOutputStream(System.out);
        byte[] key=new byte[32];
        in.readFully(key);
        try(var worker=new Worker(key)) {
            while(true) {
                String body=in.readUTF();
                require(body.length()<512);
                Response response=worker.accept(Request.parse(body),in.readUTF(),Instant.now().getEpochSecond());
                out.writeUTF(response.body());
                out.writeUTF(mac(key,"R|"+response.body()));
                out.flush();
            }
        } catch(EOFException normalClose) { /* parent closed pipe */ }
    }
}
