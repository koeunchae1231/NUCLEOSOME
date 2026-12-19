package com.nucleosome.local;

import com.nucleosome.ui.DesktopApi;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.*;

class DesktopIntegrationTest {
    @TempDir Path dir;
    String pass=UUID.randomUUID().toString();
    Path file;
    @BeforeEach void prepare()throws Exception{
        file=Files.writeString(dir.resolve("새 문서.txt"),"local-only fixture\r\n한글 sample@example.invalid");
    }
    Connection db()throws Exception{return DriverManager.getConnection("jdbc:sqlite:"+dir.resolve("vault.sqlite"));}
    void sql(String query)throws Exception{
        try(var db=db();var s=db.createStatement()){assertEquals(1,s.executeUpdate(query));}
    }
    static void denied(int code,org.junit.jupiter.api.function.Executable operation){
        assertEquals(code,assertThrows(DesktopApi.Failure.class,operation).code);
    }
    @Test void authenticationAndLoopback()throws Exception{
        try(var server=LocalServer.start(dir,600);var api=new DesktopApi(server);var client=HttpClient.newHttpClient()){
            assertEquals("127.0.0.1",server.context().getEnvironment().getProperty("server.address"));
            var req=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+server.port()+"/api/status"));
            assertEquals(403,client.send(req.build(),HttpResponse.BodyHandlers.discarding()).statusCode());
            assertEquals(403,client.send(req.header("Origin","https://example.invalid").header("X-Nucleosome",server.channel()).build(),
                HttpResponse.BodyHandlers.discarding()).statusCode());
            assertFalse(api.get("status").get("initialized").asBoolean());
            denied(401,()->api.list(false,""));
            denied(415,()->api.login(true,"short"));
            api.login(true,pass);
            api.lock();
            denied(401,()->api.get("audit"));
            denied(409,()->api.login(true,pass));
            denied(401,()->api.login(false,pass+"wrong"));
            api.login(false,pass);
            assertTrue(api.get("audit").toString().contains("LOGIN_FAILURES_1"));
        }
    }
    @Test void versionsMetadataRestartAndPurge()throws Exception{
        String id;
        byte[] first=Files.readAllBytes(file);
        try(var server=LocalServer.start(dir,600);var api=new DesktopApi(server)){
            api.login(true,pass);
            id=api.upload(file,null,0,"folder-secret","alpha").get("id").asText();
            String path="documents/"+id;
            assertArrayEquals(first,api.get(path).at("/report/text").asText().getBytes(UTF_8));
            assertEquals(1,api.get(path).at("/report/findings/이메일").asInt());
            assertEquals(1,api.list(false,"alpha").size());
            api.post(path+"/metadata",Map.of("expected",1,"folder","수정","tags","beta"));
            assertEquals(0,api.list(false,"alpha").size());
            assertEquals(1,api.list(false,"수정").size());
            Files.writeString(file,"v2");
            api.upload(file,id,1,"","");
            denied(409,()->api.upload(file,id,1,"",""));
            assertEquals("v2",api.get(path).at("/report/text").asText());
            api.post(path+"/restore",Map.of("expected",2,"version",1));
            assertEquals(3,api.get(path).at("/versions").size());
            denied(409,()->api.purge(id,3));
        }
        String raw=new String(Files.readAllBytes(dir.resolve("vault.sqlite")),UTF_8);
        for(String sensitive:List.of("local-only fixture","folder-secret","example.invalid","새 문서.txt",pass))
            assertFalse(raw.contains(sensitive));
        try(var server=LocalServer.start(dir,600);var api=new DesktopApi(server)){
            String path="documents/"+id;
            denied(401,()->api.get(path));
            api.login(false,pass);
            assertArrayEquals(first,api.get(path).at("/report/text").asText().getBytes(UTF_8));
            assertEquals("v2",api.get(path+"?version=2").at("/report/text").asText());
            assertEquals(1,api.list(false,"beta").size());
            api.post(path+"/trash",Map.of("expected",3));
            denied(409,()->api.get(path));
            assertEquals(1,api.list(true,"").size());
            api.post(path+"/untrash",Map.of("expected",3));
            assertEquals(1,api.list(false,"").size());
            api.post(path+"/trash",Map.of("expected",3));
            api.purge(id,3);
            denied(404,()->api.get(path));
            try(var db=db();var s=db.createStatement();var r=s.executeQuery("SELECT count(*) FROM versions")){
                assertTrue(r.next());assertEquals(0,r.getInt(1));
            }
        }
    }
    @Test void rollbackOnFailedVersionInsert()throws Exception{
        try(var server=LocalServer.start(dir,600);var api=new DesktopApi(server)){
            api.login(true,pass);
            String id=api.upload(file,null,0,"","").get("id").asText();
            try(var db=db();var s=db.createStatement()){
                s.execute("CREATE TRIGGER fail_save BEFORE INSERT ON versions BEGIN SELECT RAISE(ABORT,'test'); END");
            }
            Files.writeString(file,"Second version");
            denied(500,()->api.upload(file,id,1,"",""));
            var view=api.get("documents/"+id);
            assertEquals(1,view.at("/item/latest").asInt());
            assertTrue(view.at("/report/text").asText().contains("local-only"));
            assertFalse(api.get("audit").toString().contains("VERSION"));
        }
    }
    @Test void crossVersionSwapAndMetadataTamper()throws Exception{
        try(var server=LocalServer.start(dir,600);var api=new DesktopApi(server)){
            api.login(true,pass);
            String id=api.upload(file,null,0,"","").get("id").asText();
            api.upload(file,id,1,"","");
            sql("UPDATE versions SET body=(SELECT body FROM versions WHERE version=1), wrapped=(SELECT wrapped FROM versions WHERE version=1) WHERE version=2");
            denied(422,()->api.get("documents/"+id));
            api.login(false,pass);
            sql("UPDATE documents SET trash=1");
            denied(422,()->api.list(true,""));
        }
    }
    @Test void ciphertextTamperLocks()throws Exception{
        try(var server=LocalServer.start(dir,600);var api=new DesktopApi(server)){
            api.login(true,pass);
            var item=api.upload(file,null,0,"","");
            sql("UPDATE versions SET body=randomblob(length(body))");
            denied(422,()->api.get("documents/"+item.get("id").asText()));
            denied(401,()->api.list(false,""));
        }
    }
    @Test void auditTailDeletion()throws Exception{
        try(var server=LocalServer.start(dir,600);var api=new DesktopApi(server)){
            api.login(true,pass);
            api.upload(file,null,0,"","");
            sql("DELETE FROM audit WHERE seq=(SELECT MAX(seq) FROM audit)");
            denied(422,()->api.get("audit"));
            denied(422,()->api.login(false,pass));
        }
    }
    @Test void auditModification()throws Exception{
        try(var server=LocalServer.start(dir,600);var api=new DesktopApi(server)){
            api.login(true,pass);
            sql("UPDATE audit SET action='modified'");
            denied(422,()->api.list(false,""));
        }
    }
    @Test void idleEvenWithPolling()throws Exception{
        try(var server=LocalServer.start(dir,2);var api=new DesktopApi(server)){
            api.login(true,pass);
            assertTrue(api.get("status").get("active").asBoolean());
            Thread.sleep(2200);
            assertFalse(api.get("status").get("active").asBoolean());
            denied(401,()->api.upload(file,null,0,"",""));
        }
    }
    @Test void pdfAndImageOnlyWarning()throws Exception{
        Path pdf=dir.resolve("test.pdf");
        try(var server=LocalServer.start(dir,600);var api=new DesktopApi(server);var doc=new PDDocument()){
            api.login(true,pass);
            var page=new PDPage();doc.addPage(page);
            try(var stream=new PDPageContentStream(doc,page)){
                stream.beginText();stream.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA),12);
                stream.newLineAtOffset(42,700);stream.showText("test@example.invalid");stream.endText();
            }
            doc.save(pdf.toFile());
            var id=api.upload(pdf,null,0,"","").get("id").asText();
            assertEquals(1,api.get("documents/"+id).at("/report/findings/이메일").asInt());
            assertNotNull(javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(api.page(id,1,1))));
            try(var empty=new PDDocument()){
                empty.addPage(new PDPage());empty.save(pdf.toFile());
                api.upload(pdf,id,1,"","");
                assertTrue(api.get("documents/"+id).at("/report/notice").asText().contains("검사 불가"));
            }
            Files.writeString(pdf,"invalid pdf");
            denied(415,()->api.upload(pdf,null,0,"",""));
        }
    }
    @Test void reloginWhileUnlockedReplacesSession()throws Exception{
        try(var server=LocalServer.start(dir,600);var api=new DesktopApi(server);var other=new DesktopApi(server)){
            api.login(true,pass);
            String id=api.upload(file,null,0,"","").get("id").asText();
            other.login(false,pass);
            denied(401,()->api.list(false,""));
            assertEquals(1,other.list(false,"").size());
            denied(401,()->api.login(false,pass+"wrong"));
            denied(401,()->other.get("documents/"+id));
            other.login(false,pass);
            String log=other.get("audit").toString();
            assertTrue(log.contains("SESSION_REPLACED"));
            assertTrue(log.contains("LOGIN_FAILURES_1"));
        }
    }
    @Test void rejectsMalformedRequests()throws Exception{
        try(var server=LocalServer.start(dir,600);var api=new DesktopApi(server)){
            api.login(true,pass);
            String id=api.upload(file,null,0,"","").get("id").asText();
            String path="documents/"+id;
            denied(415,()->api.post("documents/"+id+"/metadata",Map.of("expected",1,"folder","a\u0007b","tags","")));
            denied(415,()->api.post("documents",Map.of("name","../escape.txt","data",new byte[]{65},"expected",0,"folder","","tags","")));
            denied(415,()->api.post("documents",Map.of("name","run.exe","data",new byte[]{65},"expected",0,"folder","","tags","")));
            denied(409,()->api.get(path+"?version=5"));
            denied(409,()->api.post(path+"/restore",Map.of("expected",1,"version",0)));
            denied(415,()->api.page(id,1,1));
            denied(400,()->api.get("documents/not-a-uuid"));
            denied(404,()->api.get("documents/"+UUID.randomUUID()));
            denied(409,()->api.post(path+"/untrash",Map.of("expected",1)));
            assertEquals(1,api.get(path).at("/item/latest").asInt());
        }
    }
}
