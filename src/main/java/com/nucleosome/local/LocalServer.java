package com.nucleosome.local;

import java.nio.file.Path;
import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.context.annotation.Bean;
import org.springframework.web.filter.OncePerRequestFilter;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;

@EnableScheduling
@SpringBootApplication(proxyBeanMethods=false)
public class LocalServer {
    private final String channel=Crypto.token();
    public record Running(ServletWebServerApplicationContext context,String channel,int port) implements AutoCloseable {
        public void close(){context.close();}
    }
    public static Running start(Path home,int seconds){
        SpringApplication app=new SpringApplication(LocalServer.class);
        app.setBannerMode(Banner.Mode.OFF);
        var ctx=(ServletWebServerApplicationContext)app.run("--server.address=127.0.0.1","--server.port=0",
            "--vault.home="+home.toAbsolutePath(),"--vault.timeout="+seconds,
            "--spring.config.location=optional:classpath:/desktop.properties",
            "--logging.level.root=ERROR","--spring.jmx.enabled=false",
            "--server.shutdown=immediate","--server.tomcat.threads.max=8",
            "--spring.servlet.multipart.enabled=false","--spring.web.resources.add-mappings=false");
        return new Running(ctx,ctx.getBean(LocalServer.class).channel,ctx.getWebServer().getPort());
    }
    @Bean OncePerRequestFilter channelFilter(){
        return new OncePerRequestFilter(){
            @Override protected void doFilterInternal(HttpServletRequest req,HttpServletResponse res,FilterChain chain)
                throws ServletException,IOException {
                res.setHeader("Cache-Control","no-store");
                res.setHeader("X-Content-Type-Options","nosniff");
                if(!"127.0.0.1".equals(req.getRemoteAddr()) || req.getHeader("Origin")!=null ||
                   !VaultService.matches(channel,req.getHeader("X-Nucleosome"))){
                    res.setStatus(403);return;
                }
                if(req.getContentLengthLong()>7_100_000 || req.getHeader("Transfer-Encoding")!=null){
                    res.setStatus(413);return;
                }
                chain.doFilter(req,res);
            }
        };
    }
}
