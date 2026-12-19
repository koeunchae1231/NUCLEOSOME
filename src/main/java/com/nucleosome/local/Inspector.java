package com.nucleosome.local;

import java.io.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import static java.nio.charset.StandardCharsets.UTF_8;

final class Inspector {
    static final int LIMIT=5*1024*1024;
    private static final Map<String,Pattern> RULES=Map.of(
        "이메일",Pattern.compile("(?i)(?<![a-z0-9._%+-])[a-z0-9._%+-]{1,64}@[a-z0-9.-]{1,190}\\.[a-z]{2,24}\\b"),
        "전화번호",Pattern.compile("(?<![0-9])(?:01[016789]|02|0[3-6][1-5]|070)[ .-]?[0-9]{3,4}[ .-]?[0-9]{4}(?![0-9])"),
        "식별번호",Pattern.compile("(?<![0-9])[0-9]{2}(?:0[1-9]|1[012])(?:0[1-9]|[12][0-9]|3[01])[- ]?[1-8][0-9]{6}(?![0-9])"),
        "카드번호 후보",Pattern.compile("(?<![0-9])(?:[0-9]{4}[ -]?){3}[0-9]{4}(?![0-9])"));
    static Map<String,Integer> scan(String text) {
        Map<String,Integer> found=new TreeMap<>();
        RULES.forEach((category,rule)->{
            var m=rule.matcher(text);
            int count=0;
            while(m.find())count++;
            if(count>0) found.put(category,count);
        });
        return found;
    }
    record Report(String text,Map<String,Integer> findings,String notice,int pages){}
    static Report inspect(String type,byte[] data)throws Exception {
        if(data==null || data.length==0 || data.length>LIMIT)throw new IllegalArgumentException();
        if(type.equals("txt")){
            String text=UTF_8.newDecoder().decode(ByteBuffer.wrap(data)).toString();
            if(text.indexOf('\0')>=0 || text.startsWith("%PDF-"))throw new IllegalArgumentException();
            return new Report(text,scan(text),"UTF-8 텍스트 패턴 검사 · 오탐과 누락 가능",0);
        }
        if(!type.equals("pdf") || data.length<5 || !new String(data,0,5,UTF_8).equals("%PDF-"))
            throw new IllegalArgumentException();
        try(var doc=Loader.loadPDF(data)){
            if(doc.isEncrypted() || doc.getNumberOfPages()<1 || doc.getNumberOfPages()>100)
                throw new IllegalArgumentException();
            var writer=new StringWriter(){
                @Override public void write(String s,int off,int len){
                    if(getBuffer().length()+len>2_000_000)throw new IllegalArgumentException();
                    super.write(s,off,len);
                }
            };
            new PDFTextStripper().writeText(doc,writer);
            String text=writer.toString();
            String notice=(text.isBlank()?"텍스트 없음 · 검사 불가":"추출한 PDF 텍스트만 검사")
                +" · 이미지, 스캔, 숨은 객체, 첨부 및 메타데이터 미검사";
            return new Report(text,scan(text),notice,doc.getNumberOfPages());
        }
    }
    static byte[] page(byte[] data,int number)throws Exception {
        try(PDDocument doc=Loader.loadPDF(data);var out=new ByteArrayOutputStream()){
            if(number<1 || number>doc.getNumberOfPages())throw new IllegalArgumentException();
            var box=doc.getPage(number-1).getCropBox();
            float edge=Math.max(box.getHeight(),box.getWidth());
            if(!Float.isFinite(edge)||edge<1||edge>10000)throw new IllegalArgumentException();
            var renderer=new PDFRenderer(doc);
            renderer.setSubsamplingAllowed(true);
            ImageIO.setUseCache(false);
            ImageIO.write(renderer.renderImage(number-1,Math.min(2f,1500f/edge)),"png",out);
            return out.toByteArray();
        }
    }
}
