package com.nucleosome.ui;

import com.fasterxml.jackson.databind.*;
import com.nucleosome.local.LocalServer;
import java.net.*;
import java.net.http.*;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import static java.nio.charset.StandardCharsets.UTF_8;

public final class DesktopApi implements AutoCloseable {
    private final HttpClient client=HttpClient.newBuilder().proxy(HttpClient.Builder.NO_PROXY)
        .version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(5)).build();
    private final ObjectMapper json=new ObjectMapper();
    private final String base,channel;
    private volatile String session;
    public static final class Failure extends Exception {
        public final int code;
        Failure(int code){super("HTTP "+code);this.code=code;}
    }
    public DesktopApi(LocalServer.Running running){
        base="http://127.0.0.1:"+running.port()+"/api/";
        channel=running.channel();
    }
    private byte[] request(String method,String path,Object body)throws Exception{
        byte[] payload=body==null?null:json.writeValueAsBytes(body);
        try{
            var req=HttpRequest.newBuilder(URI.create(base+path)).timeout(Duration.ofSeconds(45))
                .header("X-Nucleosome",channel).header("Content-Type","application/json")
                .method(method,payload==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofByteArray(payload));
            if(session!=null) req.header("Authorization","Bearer "+session);
            var res=client.send(req.build(),HttpResponse.BodyHandlers.ofByteArray());
            if(res.statusCode()!=200)throw new Failure(res.statusCode());
            return res.body();
        }finally{if(payload!=null)Arrays.fill(payload,(byte)0);}
    }
    public JsonNode get(String path)throws Exception{return json.readTree(request("GET",path,null));}
    public JsonNode post(String path,Object body)throws Exception{return json.readTree(request("POST",path,body));}
    public void login(boolean setup,String pass)throws Exception{
        session=post(setup?"setup":"login",Map.of("password",pass)).required("token").asText();
    }
    public void lock()throws Exception{try{post("lock",null);}finally{session=null;}}
    public JsonNode list(boolean trash,String q)throws Exception{
        return get("documents?trash="+trash+"&q="+URLEncoder.encode(q,UTF_8));
    }
    public JsonNode upload(Path file,String id,int expected,String folder,String tags)throws Exception{
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))throw new Failure(415);
        try(var stream=Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)){
            byte[] bytes=stream.readNBytes(5242881);
            try{
                if(bytes.length>5242880)throw new Failure(413);
                return post(id==null?"documents":"documents/"+id+"/versions",
                    Map.of("name",file.getFileName().toString(),"data",bytes,"expected",expected,"folder",folder,"tags",tags));
            }finally{Arrays.fill(bytes,(byte)0);}
        }
    }
    public byte[] page(String id,int v,int page)throws Exception{
        return request("GET","documents/"+id+"/pages/"+page+"?version="+v,null);
    }
    public void purge(String id,int expected)throws Exception{
        request("DELETE","documents/"+id+"?expected="+expected,null);
    }
    public void close(){session=null;client.close();}
}
