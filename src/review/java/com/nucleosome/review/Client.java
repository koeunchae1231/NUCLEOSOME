package com.nucleosome.review;

import java.io.*;
import java.util.*;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.concurrent.TimeUnit;
import static java.nio.charset.StandardCharsets.UTF_8;
import static com.nucleosome.review.Crypto.*;
import static com.nucleosome.review.Worker.*;

final class Client implements AutoCloseable {
    private final byte[] key=random(32);
    private final Process process;
    private final DataInputStream in;
    private final DataOutputStream out;
    private int version;

    Client() throws Exception {
        process=new ProcessBuilder(System.getProperty("java.home")+"/bin/java.exe",
            "--enable-native-access=ALL-UNNAMED","-Djava.awt.headless=true",
            "-Dpdfbox.fontcache="+System.getProperty("pdfbox.fontcache"),
            "-cp",System.getProperty("java.class.path"),Worker.class.getName(),"--synthetic")
            .redirectError(ProcessBuilder.Redirect.INHERIT).start();
        in=new DataInputStream(process.getInputStream());
        out=new DataOutputStream(process.getOutputStream());
        out.write(key);
        out.flush();
    }
    synchronized String[] call(Op operation) throws Exception {
        long now=Instant.now().getEpochSecond();
        Request q=new Request(UUID.randomUUID(),UUID.randomUUID(),operation,"fixture",
            "review:"+operation,version,now,now+30,"builtin");
        out.writeUTF(q.body());
        out.writeUTF(mac(key,"Q|"+q.body()));
        out.flush();
        String body=in.readUTF();
        require(MessageDigest.isEqual(mac(key,"R|"+body).getBytes(UTF_8),in.readUTF().getBytes(UTF_8)));
        String[] fields=body.split("\\|",-1);
        require(fields.length==9 && fields[0].equals(q.request().toString())
            && fields[1].equals(q.job().toString()) && fields[3].equals(operation.name()));
        version=Integer.parseInt(fields[4]);
        return fields;
    }
    public void close() throws Exception {
        try { out.close(); }
        finally {
            Arrays.fill(key,(byte)0);
            if (!process.waitFor(2,TimeUnit.SECONDS)) process.destroyForcibly();
        }
    }
}
