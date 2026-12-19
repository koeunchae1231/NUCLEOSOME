package com.nucleosome.ui;

import javafx.application.*;
import javafx.stage.Stage;
import javafx.scene.*;
import javafx.scene.control.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.*;

public final class UiProbe {
    private static Path dir;
    private static boolean reopen;
    private static String pass;
    public static void main(String[] args)throws Exception{
        dir=Path.of(args[0]);
        reopen=args[1].equals("reopen");
        pass=System.getenv("NUC_TEST_PW");
        if(pass==null || !dir.toAbsolutePath().normalize().startsWith(Path.of("target/desktop").toAbsolutePath().normalize()))
            throw new IllegalArgumentException();
        Application.launch(Window.class);
    }
    public static final class Window extends SetupWizard {
        Stage stage;
        Path selected;
        protected Path home(){return dir;}
        protected Path selectFile(){return selected;}
        protected boolean confirmPurge(){return true;}
        public void start(Stage stage){
            this.stage=stage;
            super.start(stage);
            Thread.ofVirtual().start(()->{
                try{exercise();System.out.println("PASS UI "+(reopen?"reopen":"first"));Platform.exit();}
                catch(Throwable error){error.printStackTrace();System.exit(1);}
            });
        }
        <T>T fx(Callable<T> action)throws Exception{
            FutureTask<T> task=new FutureTask<>(action);
            Platform.runLater(task);
            return task.get(15,TimeUnit.SECONDS);
        }
        Node node(String id){
            return Objects.requireNonNull(stage.getScene().lookup("#"+id),id);
        }
        void await()throws Exception{
            for(int i=0;i<600;i++){
                Thread.sleep(100);
                if(fx(()->!stage.getScene().getRoot().isDisabled()))return;
            }
            throw new AssertionError("UI timeout");
        }
        void click(String id)throws Exception{
            fx(()->{Button b=(Button)node(id);if(b.isDisabled())throw new AssertionError(id);b.fire();return null;});
            await();
            System.out.println("action "+id+" completed");
        }
        void type(String id,String text)throws Exception{
            fx(()->{((TextInputControl)node(id)).setText(text);return null;});
        }
        void select()throws Exception{
            fx(()->{((ListView<?>)node("documents")).getSelectionModel().selectFirst();return null;});
            await();
        }
        void verify(String id,String text)throws Exception{
            String value=fx(()->node(id) instanceof Labeled l?l.getText():((TextInputControl)node(id)).getText());
            if(!value.contains(text))throw new AssertionError(id);
        }
        void shot(String name)throws Exception{
            Thread.sleep(350);
            fx(()->{
                var img=stage.getScene().snapshot(null);
                int w=(int)img.getWidth(),h=(int)img.getHeight();
                var copy=new java.awt.image.BufferedImage(w,h,java.awt.image.BufferedImage.TYPE_INT_RGB);
                int[] pixels=new int[w*h];
                img.getPixelReader().getPixels(0,0,w,h,javafx.scene.image.PixelFormat.getIntArgbInstance(),pixels,0,w);
                copy.setRGB(0,0,w,h,pixels,0,w);
                javax.imageio.ImageIO.write(copy,"png",Path.of("docs/images/desktop-"+name+".png").toFile());
                return null;
            });
        }
        void exercise()throws Exception{
            await();
            if(!reopen)shot("setup");
            if(reopen){
                type("password",pass+"-wrong");click("enter");verify("status","비밀번호");
                if(fx(()->stage.getScene().lookup("#documents")!=null))throw new AssertionError("wrong password accepted");
            }
            type("password",pass);
            if(!reopen)type("confirmation",pass);
            click("enter");
            if(!reopen){
                selected=Files.writeString(dir.resolve("프로젝트 검토 자료 및 문서 관리 시험 보고서.txt"),"포트폴리오 문서 검토\n\n문의   example@example.invalid\n연락처   010-0000-0000");
                click("import");select();verify("findings","이메일");verify("docinfo","최신 버전 v1");verify("readerinfo","4줄");
                type("folder","개발 기록");type("tags","보안, 포트폴리오");click("save");verify("folder","개발 기록");
                type("search","포트폴리오");click("find");verify("count","1건");select();
                verify("folder","개발 기록");shot("library");
                Files.writeString(selected,"두 번째 버전");
                click("append");select();verify("reader","두 번째");
                fx(()->{((ComboBox<?>)node("versions")).getSelectionModel().select(1);return null;});
                await();verify("reader","문의");verify("docinfo","과거 버전 v1");shot("version");
                click("restore");select();verify("reader","문의");verify("docinfo","최신 버전 v3");
                fx(()->{stage.setWidth(1050);stage.setHeight(680);return null;});shot("library-min");
                fx(()->{stage.setWidth(1220);stage.setHeight(780);return null;});
                click("clear");verify("count","문서 1건");verify("docinfo","최신 버전 v3");
                click("trash");click("bin");select();shot("trash");click("untrash");
                click("audit");verify("auditsummary","체인 검증 일치");
                if(!fx(()->((ListView<?>)node("events")).getItems().size()>=8))throw new AssertionError("audit");
                shot("audit");click("lock");
                if(fx(()->stage.getScene().lookup("#reader")!=null))throw new AssertionError();
            }else{
                select();verify("reader","문의");verify("tags","포트폴리오");
                selected=dir.resolve("PDF sample.pdf");
                try(var pdf=new PDDocument()){
                    var page=new PDPage();pdf.addPage(page);pdf.addPage(new PDPage());
                    try(var out=new PDPageContentStream(pdf,page)){
                        out.beginText();out.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD),22);
                        out.newLineAtOffset(40,710);out.showText("NUCLEOSOME / PDF review");out.endText();
                        out.beginText();out.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA),12);
                        out.newLineAtOffset(40,680);out.showText("Contact: review@example.invalid");out.endText();
                    }
                    pdf.save(selected.toFile());
                }
                click("import");select();verify("pageinfo","1 / 2");verify("findings","이메일");
                fx(()->{node("page");stage.setWidth(1050);stage.setHeight(680);return null;});
                shot("pdf");click("next");verify("pageinfo","2 / 2");
                if(!fx(()->node("next").isDisabled()))throw new AssertionError("page 2");
                click("prev");
                click("trash");click("bin");select();click("purge");
                if(!fx(()->((ListView<?>)node("documents")).getItems().isEmpty()))throw new AssertionError();
                click("lock");
            }
        }
    }
}
