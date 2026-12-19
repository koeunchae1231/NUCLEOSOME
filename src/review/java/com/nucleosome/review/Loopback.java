package com.nucleosome.review;

import com.sun.net.httpserver.*;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.security.*;
import java.time.Duration;
import java.util.*;
import javax.net.ssl.*;
import static com.nucleosome.review.Crypto.*;

// Ephemeral TLS endpoint for one synthetic share. No upload endpoint or external bind.
final class Loopback implements AutoCloseable {
    private final HttpsServer server;
    private final HttpClient client;
    private final URI uri;

    Loopback(Publication.Share share) throws Exception {
        String secret=token();
        Path dir=Files.createTempDirectory(Path.of("target/review-build"),"tls-");
        Path file=dir.resolve("fixture.p12");
        KeyStore ks=KeyStore.getInstance("PKCS12");
        try {
            ProcessBuilder builder=new ProcessBuilder(System.getProperty("java.home")+"/bin/keytool.exe",
                "-genkeypair","-alias","loop","-dname","CN=localhost","-keyalg","EC","-groupname","secp256r1",
                "-ext","SAN=ip:127.0.0.1","-validity","1","-keystore",file.toString(),"-storepass:env","REVIEW_STORE");
            builder.environment().put("REVIEW_STORE",secret);
            Process keytool=builder.redirectErrorStream(true).start();
            if(!keytool.waitFor(45,java.util.concurrent.TimeUnit.SECONDS)){
                keytool.destroyForcibly();throw new IllegalStateException("keytool timeout");
            }
            require(keytool.exitValue()==0);
            try(var stream=Files.newInputStream(file)){ks.load(stream,secret.toCharArray());}
        } finally {
            Files.deleteIfExists(file);
            Files.deleteIfExists(dir);
        }
        var km=KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        km.init(ks,secret.toCharArray());
        SSLContext tls=SSLContext.getInstance("TLS");
        tls.init(km.getKeyManagers(),null,null);
        KeyStore trust=KeyStore.getInstance("PKCS12");
        trust.load(null,null);
        trust.setCertificateEntry("loop",ks.getCertificate("loop"));
        var tm=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tm.init(trust);
        SSLContext local=SSLContext.getInstance("TLS");
        local.init(null,tm.getTrustManagers(),null);
        client=HttpClient.newBuilder().sslContext(local).proxy(HttpClient.Builder.NO_PROXY)
            .version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(10)).build();
        server=HttpsServer.create(new InetSocketAddress("127.0.0.1",0),4);
        server.setHttpsConfigurator(new HttpsConfigurator(tls));
        server.createContext("/view",request->{
            try(request) {
                byte[] bytes;
                try {
                    require(request.getRequestMethod().equals("POST") &&
                        request.getRequestURI().toString().equals("/view"));
                    var headers=request.getRequestHeaders();
                    byte[] pass=request.getRequestBody().readNBytes(33);
                    try {
                        require(pass.length==32);
                        long now=java.time.Instant.now().getEpochSecond();
                        String ticket=share.login(headers.getFirst("X-Link"),pass,now);
                        bytes=share.get(ticket,"1".equals(headers.getFirst("X-Download")),now);
                    } finally {Arrays.fill(pass,(byte)0);}
                } catch(Exception denied) {request.sendResponseHeaders(403,-1);return;}
                try {
                    request.getResponseHeaders().set("Cache-Control","no-store");
                    request.getResponseHeaders().set("Content-Type","application/pdf");
                    request.sendResponseHeaders(200,bytes.length);
                    request.getResponseBody().write(bytes);
                } finally {Arrays.fill(bytes,(byte)0);}
            }
        });
        uri=URI.create("https://127.0.0.1:"+server.getAddress().getPort()+"/view");
        server.start();
    }
    HttpResponse<byte[]> fetch(String link,byte[] secret,boolean download) throws Exception {
        var req=HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(15)).header("X-Link",link)
            .header("X-Download",download?"1":"0").POST(HttpRequest.BodyPublishers.ofByteArray(secret)).build();
        return client.send(req,HttpResponse.BodyHandlers.ofByteArray());
    }
    public void close(){server.stop(0);client.close();}
}
