package com.nucleosome.review;

import java.io.ByteArrayOutputStream;
import java.util.*;
import java.util.regex.Pattern;
import java.security.MessageDigest;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.*;
import org.apache.pdfbox.text.PDFTextStripper;
import static java.nio.charset.StandardCharsets.UTF_8;
import static com.nucleosome.review.Crypto.*;

// Only internally generated, single-line fixtures can become approval candidates.
final class Publication {
    static final String SOURCE="Review copy   demo@example.invalid";
    static final String CLEAN="Review copy   [removed]";
    private static final Pattern RISK=Pattern.compile(
        "@|0\\d{1,2}[- ]?\\d{3,4}[- ]?\\d{4}|\\d{6}-?\\d{7}|(?:\\d[ -]?){12,19}|(?:시|구|로|길) +\\d+");
    enum Verdict { BLOCK, HOLD, REVIEW, WARNING, READY }
    static Verdict assess(String text, boolean complete, boolean uncertain, boolean low) {
        if (!complete || text==null) return Verdict.HOLD;
        if (RISK.matcher(text).find()) return Verdict.BLOCK;
        if (uncertain) return Verdict.REVIEW;
        return low ? Verdict.WARNING : Verdict.READY;
    }
    static byte[] pdf(String line) throws Exception {
        try (var document=new PDDocument(); var bytes=new ByteArrayOutputStream()) {
            PDPage page=new PDPage();
            document.addPage(page);
            try(var out=new PDPageContentStream(document,page)) {
                out.beginText();
                out.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA),14);
                out.newLineAtOffset(50,700);
                out.showText(line);
                out.endText();
            }
            document.save(bytes);
            return bytes.toByteArray();
        }
    }
    static String extract(byte[] bytes) throws Exception {
        try(var doc=Loader.loadPDF(bytes)) {
            require(doc.getNumberOfPages()==1 && !doc.isEncrypted());
            var page=doc.getPage(0);
            var catalog=doc.getDocumentCatalog();
            require(catalog.getMetadata()==null && catalog.getNames()==null && catalog.getAcroForm()==null
                && catalog.getOpenAction()==null && page.getAnnotations().isEmpty()
                && !page.getResources().getXObjectNames().iterator().hasNext());
            return new PDFTextStripper().getText(doc).strip();
        }
    }
    private final byte[] signer=random(32);
    private byte[] candidate;
    private String evidence, digest;
    private final Map<Integer,Approved> copies=new HashMap<>();
    private int version;
    static final class Approved {
        private final byte[] bytes;
        private final String evidence, proof;
        private Approved(byte[] snapshot,String data,String signature) {
            bytes=snapshot.clone(); evidence=data; proof=signature;
        }
        byte[] verified(byte[] key) throws Exception {
            byte[] snapshot=bytes.clone();
            require(evidence.endsWith("|"+HexFormat.of().formatHex(sha(snapshot)))
                && MessageDigest.isEqual(mac(key,evidence).getBytes(UTF_8),proof.getBytes(UTF_8)));
            return snapshot;
        }
    }
    void clear() { candidate=null; digest=null; evidence=null; }
    String inspect(String source,int v,UUID job,boolean remove) throws Exception {
        clear();
        require(SOURCE.equals(source) && assess(source,true,false,false)==Verdict.BLOCK);
        byte[] generated=pdf(remove?CLEAN:source);
        String text=extract(generated);
        if (!remove || assess(text,true,false,false)!=Verdict.READY || !CLEAN.equals(text))
            return "차단 · 이메일 잔존";
        version=v;
        digest=HexFormat.of().formatHex(sha(generated));
        evidence=token()+"|"+v+"|"+job+"|scan1|reviewer|"+digest;
        candidate=generated;
        return "합성 TXT 이메일 제거 · PDF 재검사 완료 · "+text+" · SHA-256 "+digest;
    }
    synchronized Approved approve(int current,boolean explicit) throws Exception {
        require(explicit && candidate!=null && current==version && !copies.containsKey(current));
        byte[] snapshot=candidate.clone();
        if (!digest.equals(HexFormat.of().formatHex(sha(snapshot)))) {
            clear();
            throw new SecurityException();
        }
        Approved result=new Approved(snapshot,evidence,mac(signer,evidence));
        result.verified(signer);
        copies.put(current,result);
        clear();
        return result;
    }
    boolean hasCopy(){return !copies.isEmpty();}
    int latest() { return Collections.max(copies.keySet()); }
    Share publish(long now,byte[] password,boolean download) throws Exception {
        return new Share(copies.get(latest()).verified(signer),password,now,7,download);
    }
    static final class Share {
        final String link=token();
        private final byte[] key=random(32), verifier;
        private final long expiry;
        private final boolean download;
        private byte[] box;
        private String session;
        private Share(byte[] verified,byte[] password,long now,int days,boolean download) throws Exception {
            require(password.length==32 && days>0);
            this.download=download;
            expiry=Math.addExact(now,86400L*days);
            verifier=sha(password);
            box=seal(key,link,verified);
        }
        synchronized boolean expire(long now) { if (now>=expiry) revoke(); return box==null; }
        synchronized String login(String id,byte[] password,long now) throws Exception {
            expire(now);
            require(box!=null && link.equals(id) && MessageDigest.isEqual(sha(password),verifier));
            return session=token();
        }
        synchronized byte[] get(String ticket,boolean save,long now) throws Exception {
            expire(now);
            require(box!=null && session!=null && session.equals(ticket) && (!save || download));
            return open(key,link,box);
        }
        synchronized void revoke() {
            session=null;
            if(box!=null) Arrays.fill(box,(byte)0);
            box=null;
            Arrays.fill(key,(byte)0);
        }
    }
}
