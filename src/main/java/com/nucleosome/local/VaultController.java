package com.nucleosome.local;

import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import static com.nucleosome.local.VaultService.*;

@RestController
@RequestMapping("/api")
final class VaultController {
    private final VaultService vault;
    VaultController(VaultService vault){this.vault=vault;}
    private String auth(HttpServletRequest req){return req.getHeader("Authorization");}

    @GetMapping("/status") Map<String,Boolean> status(HttpServletRequest r)throws Exception{
        return Map.of("initialized",vault.initialized(),"active",vault.active(auth(r)));
    }
    @PostMapping("/setup") Map<String,String> setup(@RequestBody Credentials body)throws Exception{
        return Map.of("token",vault.login(body,true));
    }
    @PostMapping("/login") Map<String,String> login(@RequestBody Credentials body)throws Exception{
        return Map.of("token",vault.login(body,false));
    }
    @PostMapping("/lock") void lock(HttpServletRequest r)throws Exception{vault.lock(auth(r));}
    @GetMapping("/audit") Object audit(HttpServletRequest r)throws Exception{return vault.audit(auth(r));}

    @GetMapping("/documents") Object list(HttpServletRequest r,
        @RequestParam(name="q",defaultValue="") String query,
        @RequestParam(name="trash",defaultValue="false") boolean trash)throws Exception {
        return vault.list(auth(r),query,trash);
    }
    @PostMapping("/documents") Item create(HttpServletRequest r,@RequestBody Input in)throws Exception {
        return vault.upload(auth(r),null,in);
    }
    @PostMapping("/documents/{id}/versions") Item append(HttpServletRequest r,@PathVariable("id") UUID id,
        @RequestBody Input in)throws Exception{return vault.upload(auth(r),id.toString(),in);}

    @GetMapping("/documents/{id}") View view(HttpServletRequest r,@PathVariable("id") UUID id,
        @RequestParam(name="version",defaultValue="0") int version)throws Exception{
        return vault.view(auth(r),id.toString(),version);
    }
    @GetMapping(value="/documents/{id}/pages/{page}",produces="image/png")
    byte[] page(HttpServletRequest r,@PathVariable("id") UUID id,@PathVariable("page") int page,
        @RequestParam("version") int version)throws Exception{return vault.page(auth(r),id.toString(),version,page);}

    record Change(int expected,int version,String folder,String tags){}
    @PostMapping("/documents/{id}/{action:metadata|restore|trash|untrash}")
    Item change(HttpServletRequest r,@PathVariable("id") UUID id,@PathVariable("action") String action,
        @RequestBody Change in)throws Exception {
        return vault.change(auth(r),id.toString(),action,in.expected,in.version,in.folder,in.tags);
    }
    @DeleteMapping("/documents/{id}") void purge(HttpServletRequest r,@PathVariable("id") UUID id,
        @RequestParam("expected") int expected)throws Exception{
        vault.change(auth(r),id.toString(),"purge",expected,0,null,null);
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Void> failure(Exception e){
        int code=switch(e){
            case SecurityException denied -> 401;
            case Conflict conflict -> 409;
            case IllegalStateException stale -> 409;
            case Integrity error -> 422;
            case NoSuchElementException missing -> 404;
            case Invalid invalid -> 415;
            case IllegalArgumentException bad -> 400;
            case org.springframework.web.method.annotation.MethodArgumentTypeMismatchException bad -> 400;
            case java.io.IOException io -> 415;
            case org.springframework.web.bind.ServletRequestBindingException bad -> 400;
            case org.springframework.http.converter.HttpMessageNotReadableException bad -> 400;
            default -> 500;
        };
        return ResponseEntity.status(code).build();
    }
}
