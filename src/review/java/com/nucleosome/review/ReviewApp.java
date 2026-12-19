package com.nucleosome.review;

import com.nucleosome.ui.*;
import javafx.application.Platform;
import javafx.animation.*;
import javafx.util.Duration;
import javafx.stage.Stage;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import java.util.*;
import java.util.concurrent.*;
import static com.nucleosome.review.Worker.Op;

public final class ReviewApp extends SetupWizard {
    private Stage stage;
    private Client client;
    private final ExecutorService io=Executors.newSingleThreadExecutor(Thread.ofVirtual().factory());
    private final Map<Op,Button> actions=new EnumMap<>(Op.class);
    private final Label result=new Label("시험 설정부터 시작하세요.");
    private final Label state=new Label("잠김");
    private boolean busy, review, smoke;
    private String lastCode;
    private final Timeline timer=new Timeline(new KeyFrame(Duration.seconds(5),e->check()));

    @Override public void start(Stage window) {
        stage=window;
        super.start(window);
        smoke=getParameters().getRaw().contains("--smoke");
        stage.setOnCloseRequest(e->{
            if(!review) return;
            var dialog=new Alert(Alert.AlertType.CONFIRMATION,
                "작업을 중단하고 시험 저장소와 공유를 닫을까요?",ButtonType.OK,ButtonType.CANCEL);
            Theme.apply(dialog.getDialogPane());
            if(dialog.showAndWait().orElse(ButtonType.CANCEL)!=ButtonType.OK) e.consume();
        });
        stage.focusedProperty().addListener((p,old,focused)->{
            if(review) {
                result.setText("");
                if(focused) check();
            }
        });
        if(smoke) {
            stage.setWidth(1030); stage.setHeight(600);
            Platform.runLater(()->{startReview(); smokeStep(0);});
        }
    }
    @Override protected void extendReview(VBox page) {
        Button start=new Button("별도 합성 시험 시작");
        start.getStyleClass().add("button-primary");
        start.setOnAction(e->startReview());
        page.getChildren().add(start);
    }
    private FlowPane row(Op[] ops,String... titles) {
        var pane=new FlowPane(8,8);
        for(int i=0;i<ops.length;i++){
            Op op=ops[i];
            Button b=new Button(titles[i]);
            b.setOnAction(e->send(op));
            actions.put(op,b);
            pane.getChildren().add(b);
        }
        return pane;
    }
    private void startReview() {
        review=true;
        var root=(BorderPane)stage.getScene().getRoot();
        var side=(VBox)root.getLeft();
        side.getChildren().set(1,new VBox(14,new Label("합성 시험  /  REVIEW"),state,
            new Label("실제 문서 처리 금지\n외부 변환 · 업로드 차단\n종료 시 시험 데이터 폐기")));
        var header=new Label("문서 보호 흐름");
        header.getStyleClass().add("page-title");
        result.setWrapText(true);
        result.setMinHeight(64);
        result.getStyleClass().addAll("panel","wizard-panel");
        result.setMaxWidth(Double.MAX_VALUE);
        var body=new VBox(13,header,new Label("시험 자격 자동 생성 · 마법사 입력과 독립 · 실제 인증 미연동"),
            row(new Op[]{Op.SETUP,Op.LOGIN,Op.LOCK,Op.AUDIT},"시험 설정","시험 로그인","원본 잠금","감사 검증"),
            new Separator(),new Label("01   합성 TXT   /   읽기 전용"),
            row(new Op[]{Op.ADD,Op.VIEW,Op.RESTORE_FIRST,Op.TRASH,Op.UNTRASH},
                "버전 등록","열람","v1 복원","휴지통 이동","복원"),
            row(new Op[]{Op.BACKUP,Op.RECOVER},"수동 백업","백업을 새 버전으로 복원"),
            new Label("02   PDF   /   합성 텍스트만 검사 · OCR 및 실제 승인 차단"),
            row(new Op[]{Op.SCAN,Op.REDACT,Op.APPROVE},"그대로 검사","이메일 제거 후 재검사","합성 사본 승인"),
            new Label("03   메모리 공유   /   다운로드 제한으로 화면 복사는 막을 수 없습니다."),
            row(new Op[]{Op.SHARE,Op.ACCESS,Op.REVOKE},"공유 생성","열람 확인","철회"),result);
        body.getStyleClass().addAll("workspace","wizard-workspace");
        var scroll=new ScrollPane(body);
        scroll.setFitToWidth(true);
        root.setCenter(scroll);
        timer.setCycleCount(Animation.INDEFINITE);
        timer.play();
    }
    private void check(){ if(review && !busy && !smoke) send(Op.STATUS); }
    private void send(Op op){
        busy=true;
        actions.values().forEach(b->b.setDisable(true));
        if(op!=Op.STATUS) result.setText("처리 중…");
        CompletableFuture.supplyAsync(()->{
            try {
                if(client==null) client=new Client();
                return client.call(op);
            } catch(Exception ex){throw new CompletionException(ex);}
        },io).orTimeout(15,TimeUnit.SECONDS).whenComplete((r,error)->Platform.runLater(()->{
            if(error!=null){
                state.setText("통신 차단");
                result.setText("결과 불명확 · 종료 후 새 시험을 시작하세요.");
                timer.stop();
                if(smoke) fail();
                return;
            }
            lastCode=r[2];
            if(op==Op.STATUS){
                state.setText(r[8]);
                if("잠김".equals(r[8])) result.setText("");
            } else {
                if(op==Op.LOCK || (op.original() && lastCode.equals("DENIED") && r[4].equals("0"))) state.setText("잠김");
                if(op==Op.LOGIN && lastCode.equals("OK")) state.setText("열림");
                result.setText(lastCode+"   "+r[8]);
            }
            busy=false;
            actions.values().forEach(b->b.setDisable(false));
        }));
    }
    private void fail(){System.err.println("UI smoke failed");System.exit(2);}
    private void smokeStep(int i){
        Op[] flow={Op.SETUP,Op.LOGIN,Op.ADD,Op.VIEW,Op.SCAN,Op.APPROVE,Op.REDACT,Op.APPROVE,
            Op.SHARE,Op.ACCESS,Op.REVOKE,Op.ACCESS,Op.BACKUP,Op.RECOVER,Op.LOCK,Op.VIEW};
        if(i==flow.length){System.out.println("UI smoke PASS "+i);Platform.exit();return;}
        actions.get(flow[i]).fire();
        var wait=new Timeline(new KeyFrame(Duration.millis(100)));
        wait.setCycleCount(Animation.INDEFINITE);
        wait.getKeyFrames().setAll(new KeyFrame(Duration.millis(100),e->{
            if(busy)return;
            wait.stop();
            String expected=switch(i){case 4->"BLOCKED";case 5,11,15->"DENIED";default->"OK";};
            System.out.println(flow[i]+" "+lastCode);
            if(!expected.equals(lastCode))fail();
            if(i==6 || i==15) capture(i);
            smokeStep(i+1);
        }));
        wait.play();
    }
    private void capture(int index){
        var image=stage.getScene().snapshot(null);
        int width=(int)image.getWidth(),height=(int)image.getHeight();
        var copy=new java.awt.image.BufferedImage(width,height,java.awt.image.BufferedImage.TYPE_INT_RGB);
        var pixels=image.getPixelReader();
        for(int y=0;y<height;y++) for(int x=0;x<width;x++)copy.setRGB(x,y,pixels.getArgb(x,y));
        try {
            javax.imageio.ImageIO.write(copy,"png",new java.io.File("docs/images/review-"+index+".png"));
        } catch(java.io.IOException error){fail();}
    }
    @Override public void stop() throws Exception {
        timer.stop();
        io.shutdownNow();
        if(client!=null) client.close();
    }
    public static void main(String[] args){launch(args);}
}
