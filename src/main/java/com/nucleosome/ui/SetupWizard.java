package com.nucleosome.ui;

import javafx.application.*;
import javafx.animation.*;
import javafx.util.Duration;
import javafx.geometry.*;
import javafx.scene.*;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.*;
import javafx.scene.image.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.nucleosome.local.LocalServer;
import java.io.*;
import java.nio.file.*;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

public class SetupWizard extends Application {
    private LocalServer.Running server;
    private DesktopApi api;
    private Stage stage;
    private final BorderPane root=new BorderPane();
    private final VBox nav=new VBox(10);
    private final Label status=new Label();
    private final ProgressIndicator spinner=new ProgressIndicator();
    private final ExecutorService io=Executors.newSingleThreadExecutor(Thread.ofVirtual().factory());
    private final Timeline timer=new Timeline(new KeyFrame(Duration.seconds(2),e->{poll();idleText();}));
    private boolean active,busy,trash,closing;
    private boolean startupFailed;
    private long epoch;
    private long lastActivity=System.nanoTime();
    private static final long IDLE_SECONDS=600;
    private String focusId;
    private final Label idle=new Label();
    private TextField search;
    private ListView<JsonNode> documents;
    private BorderPane details;
    private final DateTimeFormatter shortDates=DateTimeFormatter.ofPattern("MM.dd HH:mm").withZone(ZoneId.systemDefault());
    private final DateTimeFormatter dates=DateTimeFormatter.ofPattern("yyyy.MM.dd  HH:mm").withZone(ZoneId.systemDefault());

    protected Path home(){
        return Path.of(System.getProperty("user.home"),".nucleosome","portfolio");
    }
    @Override public void init(){
        try {
            server=LocalServer.start(home(),(int)IDLE_SECONDS);
            api=new DesktopApi(server);
        } catch(Exception failure){startupFailed=true;}
    }
    @Override public void start(Stage stage) {
        this.stage=stage;
        var appIcon = new Image(Objects.requireNonNull(
                getClass().getResourceAsStream("/NULOGO.png")));
        logo = appIcon;
        for (int size : new int[] {16, 32, 48}) {
            stage.getIcons().add(windowIcon(appIcon, size));
        }
        var logo = new ImageView(appIcon);
        logo.setFitWidth(63);
        logo.setPreserveRatio(true);
        var brand = new HBox(8, logo, label("NUCLEOSOME", "brand-name"));
        brand.setAlignment(Pos.CENTER_LEFT);
        brand.getStyleClass().add("sidebar-brand");
        brand.getStyleClass().add("wizard-brand-card");

        nav.getStyleClass().add("sidebar-body");
        var sidebar=new VBox(12,brand,nav);
        sidebar.setPrefWidth(233);
        sidebar.setMinWidth(233);
        sidebar.getStyleClass().addAll("wizard-sidebar","sidebar");
        root.setLeft(sidebar);
        spinner.setMaxSize(18,18);
        spinner.setVisible(false);
        status.setId("status");
        status.setWrapText(true);
        status.getStyleClass().add("status-line");
        var footer=new HBox(10,spinner,status);
        footer.setAlignment(Pos.CENTER_LEFT);
        footer.getStyleClass().add("wizard-notice");
        root.setBottom(footer);
        Scene scene=Theme.scene(root,1220,780);
        scene.getStylesheets().add(SetupWizard.class.getResource("setup-wizard.css").toExternalForm());
        stage.setScene(scene);
        stage.setMinWidth(1050);
        stage.setMinHeight(680);
        stage.setTitle("NUCLEOSOME   ·   로컬 문서 보관함");
        stage.focusedProperty().addListener((p,old,focused)->{if(focused)poll();});
        scene.getAccelerators().put(javafx.scene.input.KeyCombination.keyCombination("Shortcut+O"),
            ()->{if(active && !busy && !trash && documents!=null)choose(null);});
        scene.getAccelerators().put(javafx.scene.input.KeyCombination.keyCombination("Shortcut+F"),
            ()->{if(search!=null)search.requestFocus();});
        scene.getAccelerators().put(javafx.scene.input.KeyCombination.keyCombination("Shortcut+L"),
            ()->{if(active && !busy)lockNow();});
        stage.show();
        if(startupFailed){
            root.setCenter(stack(label("저장소를 열 수 없습니다","page-title"),
                label("이미 실행 중인 창이 있는지, 사용자 폴더에 쓰기 권한이 있는지 확인하세요.","page-description"),
                primary("exit","닫기",stage::close)));
            return;
        }
        timer.setCycleCount(Animation.INDEFINITE);
        timer.play();
        work(()->api.get("status"),s->auth(!s.path("initialized").asBoolean()),"저장소 확인 완료");
    }

    private static Image windowIcon(Image source, int size) {
        var canvas = new Canvas(size, size);
        double height = size * source.getHeight() / source.getWidth();
        canvas.getGraphicsContext2D().drawImage(source, 0, (size - height) / 2, size, height);
        var snapshot = new SnapshotParameters();
        snapshot.setFill(Color.TRANSPARENT);
        return canvas.snapshot(snapshot, null);
    }


    private static Label label(String text,String style){
        var l=new Label(text);l.getStyleClass().add(style);l.setWrapText(true);return l;
    }
    private static Button button(String id,String title,Runnable action){
        Button b=new Button(title);b.setId(id);b.setOnAction(e->action.run());return b;
    }
    private static Button primary(String id,String title,Runnable action){
        var b=button(id,title,action);b.getStyleClass().add("button-primary");return b;
    }
    private static TextField field(String id,String hint){
        TextField f=new TextField();f.setId(id);f.setPromptText(hint);return f;
    }
    private static VBox stack(Node... nodes){
        var box=new VBox(14,nodes);box.getStyleClass().addAll("workspace","wizard-workspace");return box;
    }
    private void poll(){
        if(!active || busy || closing)return;
        long generation=epoch;
        io.submit(()->{
            boolean open;
            try{open=api.get("status").path("active").asBoolean();}
            catch(Exception ex){open=false;}
            if(!open)Platform.runLater(()->{
                if(!closing && active && generation==epoch){
                    auth(false);notice("세션 만료 또는 통신 중단 · 다시 로그인하세요.");
                }
            });
        });
    }
    private <T> void work(Callable<T> task,Consumer<T> success,String message){
        if(busy || closing)return;
        busy=true;
        long generation=++epoch;
        root.setDisable(true);
        spinner.setVisible(true);
        status.setText("처리 중…");
        io.submit(()->{
            try {
                T result=task.call();
                Platform.runLater(()->{
                    if(closing || generation!=epoch)return;
                    lastActivity=System.nanoTime();
                    ready(message);
                    success.accept(result);
                });
            }catch(Exception failure){
                Platform.runLater(()->{
                    if(closing || generation!=epoch)return;
                    int code=failure instanceof DesktopApi.Failure f?f.code:0;
                    if(active && (code==401 || code==422 || code==403 || code==0)){
                        if(code!=401 && code!=422)io.submit(()->{try{api.lock();}catch(Exception ignored){}});
                        auth(false);
                    }
                    ready(switch(code){
                        case 401 -> "비밀번호가 일치하지 않거나 세션이 만료되었습니다.";
                        case 409 -> "문서 상태 또는 형식이 일치하지 않습니다. 목록을 새로 확인하세요.";
                        case 413 -> "파일 한도는 5 MiB입니다.";
                        case 415 -> "입력 확인 · UTF-8 TXT 또는 암호 없는 PDF(100쪽 이하)만 지원합니다.";
                        case 422 -> "무결성 검증 실패 · 저장소를 잠갔습니다. 파일 및 감사 기록을 확인하세요.";
                        case 404 -> "문서를 찾을 수 없습니다.";
                        default -> "요청 실패 · 저장소 상태를 확인하세요. 결과가 불명확하면 앱을 다시 시작하세요.";
                    });
                    tone("status-error");
                });
            }
        });
    }
    private void ready(String message){
        busy=false;root.setDisable(false);spinner.setVisible(false);status.setText(message);tone("status-ok");
    }
    private void tone(String style){
        status.getStyleClass().removeAll("status-ok","status-error","status-info");
        status.getStyleClass().add(style);
    }
    private void notice(String message){status.setText(message);tone("status-info");}
    private void idleText(){
        if(!active){idle.setText("");return;}
        long left=IDLE_SECONDS-TimeUnit.NANOSECONDS.toSeconds(System.nanoTime()-lastActivity);
        idle.setText("잠금 해제됨\n자동 잠금까지 약 "+Math.max(1,(left+59)/60)+"분");
    }
    private void lockNow(){
        auth(false);
        work(()->{api.lock();return true;},v->{},"저장소를 잠갔습니다.");
    }
    private void auth(boolean setup){
        active=false;epoch++;
        documents=null;details=null;search=null;
        nav.getChildren().setAll(label(setup?"초기 설정":"잠김","section-caption"),
            label(setup?"01   저장소 비밀번호":"저장소 잠금 해제","wizard-step-current"));
        var pw=new PasswordField();pw.setId("password");pw.setPromptText("비밀번호 10~128자");
        var confirm=new PasswordField();confirm.setId("confirmation");confirm.setPromptText("비밀번호 다시 입력");
        var form=new VBox(12,label("저장소 비밀번호","wizard-field-label"),pw);
        if(setup)form.getChildren().add(confirm);
        var enter=primary("enter",setup?"저장소 만들기":"잠금 해제",()->{
            String value=pw.getText();
            if(value.length()<10 || value.length()>128 || value.isBlank()){
                notice("비밀번호는 공백만으로 구성할 수 없으며 10~128자여야 합니다.");return;
            }
            if(setup && !value.equals(confirm.getText())){notice("두 비밀번호가 다릅니다.");return;}
            pw.clear();confirm.clear();
            work(()->{api.login(setup,value);return api.list(false,"");},
                items->{active=true;library(false,items);},setup?"저장소 생성 완료":"잠금 해제 완료");
        });
        enter.setDefaultButton(true);
        form.getChildren().add(enter);
        form.getStyleClass().addAll("panel","wizard-panel");
        form.setMaxWidth(470);
        var page=stack(label(setup?"원본 저장소 만들기":"다시 만나서 반갑습니다","page-title"),
            label(setup?"이 PC에 암호화된 저장소를 만듭니다. 비밀번호를 잊으면 문서를 복구할 수 없습니다.":
                "비밀번호로 로컬 저장소를 열어 주세요.","page-description"),form,
            label("등록한 사본은 암호화됩니다. 선택한 원본 파일은 기존 위치에 그대로 남습니다.","wizard-notice"));
        page.setAlignment(Pos.CENTER_LEFT);
        root.setCenter(page);
        Platform.runLater(pw::requestFocus);
    }
    private void navigation(String current){
        var title=label("내 저장소","section-caption");
        var all=button("all","문서 보관함",()->load(false));
        var bin=button("bin","휴지통",()->load(true));
        var log=button("audit","감사 기록",this::audit);
        var lock=button("lock","지금 잠그기",this::lockNow);
        lock.setTooltip(new Tooltip("Ctrl+L"));
        for(Button b:List.of(all,bin,log)){
            b.setMaxWidth(Double.MAX_VALUE);
            b.getStyleClass().add("nav-button");
            if(b.getId().equals(current))b.getStyleClass().add("button-primary");
        }
        lock.setMaxWidth(Double.MAX_VALUE);
        var space=new Region();VBox.setVgrow(space,Priority.ALWAYS);
        VBox.setVgrow(nav,Priority.ALWAYS);
        idle.setId("idle");idle.getStyleClass().setAll("label","muted","idle-status");idle.setWrapText(true);
        idleText();
        nav.getChildren().setAll(title,all,bin,log,space,idle,lock);
    }
    private void load(boolean bin){
        focusId=null;
        work(()->api.list(bin,""),items->library(bin,items),bin?"휴지통 목록 갱신 완료":"목록 갱신 완료");
    }
    private void library(boolean bin,JsonNode items){
        navigation(bin?"bin":"all");
        trash=bin;
        search=field("search","이름, 폴더 또는 태그 검색");
        search.setTooltip(new Tooltip("Ctrl+F"));
        HBox.setHgrow(search,Priority.ALWAYS);
        search.setOnAction(e->filter());
        var clear=button("clear","초기화",()->{search.clear();filter();});
        var top=new HBox(8,search,button("find","검색",this::filter),clear);
        top.setAlignment(Pos.CENTER_LEFT);
        if(!trash){
            var add=primary("import","＋  문서 등록",()->choose(null));
            add.setTooltip(new Tooltip("UTF-8 TXT 또는 PDF · Ctrl+O"));
            top.getChildren().add(add);
        }
        documents=new ListView<>();
        documents.setId("documents");
        documents.setCellFactory(list->new ListCell<>(){
            @Override protected void updateItem(JsonNode item,boolean empty){
                super.updateItem(item,empty);
                setGraphic(null);setText(null);
                if(empty || item==null)return;
                var m=item.get("meta");
                var badge=new Label(m.get("type").asText().toUpperCase(Locale.ROOT));
                badge.getStyleClass().addAll("status-badge","type-badge");
                badge.setMinWidth(Region.USE_PREF_SIZE);
                var name=new Label(m.get("name").asText());
                name.getStyleClass().add("metadata-value");
                name.setTooltip(new Tooltip(name.getText()));
                name.setMinWidth(0);
                var head=new HBox(8,badge,name);head.setAlignment(Pos.CENTER_LEFT);
                String folder=m.get("folder").asText(),tags=m.get("tags").asText();
                var info=new Label("v"+item.get("latest").asInt()+"   ·   "+(folder.isEmpty()?"기본 폴더":folder)
                    +(tags.isEmpty()?"":"   ·   #"+tags.replace(",",", #").replace("#  ","#").replace("# ","#")));
                info.getStyleClass().add("muted");
                info.setMinWidth(0);
                var row=new VBox(5,head,info);
                row.prefWidthProperty().bind(list.widthProperty().subtract(40));
                row.setMaxWidth(USE_PREF_SIZE);
                row.setPadding(new Insets(7,2,7,2));
                setGraphic(row);
            }
        });
        details=new BorderPane();
        details.getStyleClass().addAll("panel","detail-panel");
        HBox.setHgrow(details,Priority.ALWAYS);details.setMinWidth(0);
        var count=new Label();count.setId("count");count.getStyleClass().addAll("label","muted");
        var listBox=new VBox(8,count,documents);
        VBox.setVgrow(documents,Priority.ALWAYS);
        listBox.setMinWidth(235);listBox.setMaxWidth(340);
        listBox.prefWidthProperty().bind(stage.widthProperty().multiply(0.25));
        var split=new HBox(16,listBox,details);VBox.setVgrow(split,Priority.ALWAYS);
        var heading=new HBox(12,label(bin?"휴지통":"문서 보관함","page-title"));
        heading.setAlignment(Pos.BASELINE_LEFT);
        var page=stack(heading,top,split);
        page.getStyleClass().add("library-page");
        root.setCenter(page);
        documents.getSelectionModel().selectedItemProperty().addListener((p,old,item)->{
            if(item==null)return;
            if(trash)binDetails(item);else view(item,0,null);
        });
        populate(items);
    }
    private void populate(JsonNode items){
        documents.getItems().clear();
        items.forEach(documents.getItems()::add);
        String q=search==null?"":search.getText().strip();
        var count=(Label)root.lookup("#count");
        if(count!=null)count.setText((trash?"휴지통 ":"문서 ")+items.size()+"건"+(q.isEmpty()?"":"   ·   '"+q+"' 검색 결과"));
        documents.setPlaceholder(label(!q.isEmpty()?"'"+q+"'와 일치하는 문서가 없습니다.":
            trash?"휴지통이 비었습니다.":"아직 등록된 문서가 없습니다.\n오른쪽 위 '문서 등록'으로 시작하세요.","muted"));
        details.setTop(null);details.setBottom(null);
        details.setCenter(empty(trash?"복원하거나 영구 삭제할 문서를 선택하세요.":"왼쪽 목록에서 문서를 선택하세요.",
            trash?"휴지통의 문서는 열람할 수 없습니다. 복원 후 다시 확인하세요.":
            "UTF-8 TXT  ·  PDF 최대 100쪽  ·  파일당 5 MiB\n등록한 사본은 문서마다 별도 키로 암호화됩니다."));
        if(focusId!=null){
            String target=focusId;focusId=null;
            for(JsonNode item:documents.getItems())
                if(id(item).equals(target)){documents.getSelectionModel().select(item);documents.scrollTo(item);break;}
        }
    }
    private Image logo;
    private VBox empty(String title,String body){
        var mark=new ImageView(logo);mark.setFitWidth(72);mark.setPreserveRatio(true);mark.setOpacity(.55);
        var t=label(title,"panel-title");var b=label(body,"page-description");
        t.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);b.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);
        var box=new VBox(10,mark,t,b);
        box.setAlignment(Pos.CENTER);box.setMaxWidth(440);
        return box;
    }
    private void filter(){
        String q=search.getText();
        var selected=documents==null?null:documents.getSelectionModel().getSelectedItem();
        focusId=selected==null?null:id(selected);
        work(()->api.list(trash,q),this::populate,"검색 완료");
    }
    private static String id(JsonNode item){return item.get("id").asText();}
    private static int latest(JsonNode item){return item.get("latest").asInt();}
    protected Path selectFile(){
        var picker=new FileChooser();
        picker.setTitle("TXT 또는 PDF 선택");
        picker.getExtensionFilters().add(new FileChooser.ExtensionFilter("문서 (TXT, PDF)","*.txt","*.pdf"));
        File selected=picker.showOpenDialog(stage);
        return selected==null?null:selected.toPath();
    }
    private void choose(JsonNode previous){
        Path file=selectFile();
        if(file==null || !active){notice("파일 선택을 취소했습니다.");return;}
        String message=previous==null?"등록 완료 · 폴더와 태그를 지정할 수 있습니다.":"새 버전 등록 완료";
        work(()->{
            var saved=api.upload(file,previous==null?null:id(previous),previous==null?0:latest(previous),"","");
            focusId=id(saved);
            return api.list(false,"");
        },items->library(false,items),message);
    }
    private void change(JsonNode item,String action,int version,String folder,String tags){
        work(()->{
            if(action.equals("purge"))api.purge(id(item),latest(item));
            else api.post("documents/"+id(item)+"/"+action,Map.of("expected",latest(item),
                "version",version,"folder",folder,"tags",tags));
            focusId=action.equals("metadata")||action.equals("restore")?id(item):null;
            return api.list(trash,"");
        },items->library(trash,items),switch(action){
            case "trash"->"휴지통으로 이동했습니다. 휴지통에서 복원할 수 있습니다.";
            case "untrash"->"문서 보관함으로 복원했습니다.";
            case "purge"->"모든 버전을 영구 삭제했습니다.";
            case "metadata"->"폴더와 태그를 저장했습니다.";
            default->"v"+version+" 내용을 새 버전 v"+(latest(item)+1)+"(으)로 복원했습니다.";
        });
    }
    protected boolean confirmPurge(){
        var dialog=new Alert(Alert.AlertType.CONFIRMATION,"모든 버전과 문서 정보를 영구 삭제합니다. 되돌릴 수 없습니다.",
            ButtonType.CANCEL,ButtonType.OK);
        dialog.initOwner(stage);Theme.apply(dialog.getDialogPane());
        dialog.setHeaderText("문서를 영구 삭제할까요?");
        return dialog.showAndWait().orElse(ButtonType.CANCEL)==ButtonType.OK;
    }
    private void binDetails(JsonNode item){
        var m=item.get("meta");
        var purge=button("purge","영구 삭제",()->{if(confirmPurge() && active)change(item,"purge",0,"","");});
        purge.getStyleClass().add("button-danger");
        var actions=new HBox(8,primary("untrash","복원",()->change(item,"untrash",0,"","")),purge);
        var box=new VBox(14,label(m.get("name").asText(),"panel-title"),
            label(m.get("type").asText().toUpperCase(Locale.ROOT)+"   ·   보관 버전 "+latest(item)+"개   ·   "
                +(m.get("folder").asText().isEmpty()?"기본 폴더":m.get("folder").asText()),"muted"),
            label("휴지통 문서는 열람할 수 없습니다. 복원하면 모든 버전과 분류 정보가 그대로 돌아옵니다.\n"
                +"영구 삭제는 데이터베이스에서 모든 버전을 지우며 되돌릴 수 없습니다.","wizard-notice"),actions);
        details.setTop(null);details.setBottom(null);
        details.setCenter(box);
        BorderPane.setAlignment(box,Pos.TOP_LEFT);
    }
    private void view(JsonNode item,int version,String message){
        details.setTop(null);details.setBottom(null);
        details.setCenter(empty("복호화 및 무결성 확인 중…","문서 키를 풀고 GCM 인증 태그를 확인합니다."));
        work(()->api.get("documents/"+id(item)+"?version="+version),this::showView,
            message==null?"무결성 확인 및 텍스트 검사 완료":message);
    }
    private static VBox field(String caption,TextField input){
        var box=new VBox(4,label(caption,"field-caption"),input);
        HBox.setHgrow(box,Priority.ALWAYS);box.setMinWidth(60);
        return box;
    }
    private void showView(JsonNode response){
        var item=response.get("item");
        var meta=item.get("meta");
        int version=response.get("version").asInt();
        boolean current=version==latest(item);
        var report=response.get("report");
        var badge=new Label(meta.get("type").asText().toUpperCase(Locale.ROOT));
        badge.getStyleClass().addAll("status-badge","type-badge");badge.setMinWidth(Region.USE_PREF_SIZE);
        var title=new Label(meta.get("name").asText());
        title.setMinWidth(0);
        title.setMaxWidth(Double.MAX_VALUE);
        title.getStyleClass().add("panel-title");
        title.setTooltip(new Tooltip(title.getText()));
        var titleRow=new HBox(10,badge,title);titleRow.setAlignment(Pos.CENTER_LEFT);
        long created=0;
        for(JsonNode v:response.get("versions"))if(v.get("version").asInt()==version)created=v.get("created").asLong();
        var info=label((current?"최신 버전 v"+version:"과거 버전 v"+version+" 열람 중 · 복원 시 v"+(latest(item)+1)+" 생성")
            +"   ·   전체 "+response.get("versions").size()+"개 버전   ·   "+dates.format(Instant.ofEpochMilli(created)),
            current?"muted":"version-warning");
        info.setId("docinfo");
        var folder=field("folder","예: 개발 기록");
        folder.setText(meta.get("folder").asText());
        var tags=field("tags","쉼표로 구분 · 예: 보안, 포트폴리오");
        tags.setText(meta.get("tags").asText());
        var save=button("save","분류 저장",()->change(item,"metadata",0,folder.getText(),tags.getText()));
        Runnable dirty=()->save.setDisable(folder.getText().equals(meta.get("folder").asText())
            && tags.getText().equals(meta.get("tags").asText()));
        folder.textProperty().addListener((p,o,n)->dirty.run());
        tags.textProperty().addListener((p,o,n)->dirty.run());
        dirty.run();
        folder.setOnAction(e->{if(!save.isDisabled())save.fire();});
        tags.setOnAction(e->{if(!save.isDisabled())save.fire();});
        save.setMinWidth(Region.USE_PREF_SIZE);
        var edit=new HBox(8,field("폴더",folder),field("태그",tags),save);edit.setMinWidth(0);
        edit.setAlignment(Pos.BOTTOM_LEFT);
        ComboBox<String> versions=new ComboBox<>();versions.setId("versions");
        for(JsonNode v:response.get("versions")){
            int n=v.get("version").asInt();
            versions.getItems().add("v"+n+(n==latest(item)?" (최신)":"")+"  ·  "+shortDates.format(Instant.ofEpochMilli(v.get("created").asLong())));
        }
        versions.setPrefWidth(215);versions.setMinWidth(185);
        versions.getSelectionModel().select(latest(item)-version);
        versions.setOnAction(e->{
            int selected=latest(item)-versions.getSelectionModel().getSelectedIndex();
            if(selected!=version)view(item,selected,"v"+selected+" 열람 · 무결성 확인 완료");
        });
        var restore=button("restore","이 버전으로 복원",()->change(item,"restore",version,"",""));
        restore.setDisable(current);
        restore.setTooltip(new Tooltip(current?"과거 버전을 선택하면 복원할 수 있습니다.":"선택한 내용을 새 최신 버전으로 저장합니다."));
        var append=button("append","새 버전 추가",()->choose(item));
        append.setTooltip(new Tooltip("같은 형식("+meta.get("type").asText().toUpperCase(Locale.ROOT)+")의 파일을 다음 버전으로 등록합니다."));
        var bin=button("trash","휴지통으로",()->change(item,"trash",0,"",""));
        var caption=label("버전","field-caption");caption.setWrapText(false);caption.setMinWidth(Region.USE_PREF_SIZE);
        var picker=new HBox(8,caption,versions);picker.setAlignment(Pos.CENTER_LEFT);
        var controls=new FlowPane(8,6,picker,restore,append,bin);
        controls.setAlignment(Pos.CENTER_LEFT);controls.setMinWidth(0);controls.setPrefWrapLength(300);
        for(var control:controls.getChildren()) if(control instanceof Button b){b.getStyleClass().add("compact");b.setMinWidth(Region.USE_PREF_SIZE);}
        var found=report.get("findings");
        var warnings=new StringJoiner("   ·   ");
        found.properties().forEach(e->warnings.add(e.getKey()+" "+e.getValue().asInt()+"건"));
        var notice=label((found.isEmpty()?"검사 결과   ·   탐지된 개인정보 패턴 없음":"※  주의   ·   "+warnings)+"\n"+report.get("notice").asText(),
            found.isEmpty()?"scan-clean":"scan-alert");
        notice.setId("findings");notice.setMaxWidth(Double.MAX_VALUE);
        var header=new VBox(8,new VBox(3,titleRow,info),edit,controls,notice);
        header.setPadding(new Insets(0,0,10,0));
        details.setTop(header);
        int pages=report.get("pages").asInt();
        if(pages>0)render(item,version,1,pages);
        else{
            String body=report.get("text").asText();
            var text=new TextArea(body);
            text.setId("reader");text.setEditable(false);text.setWrapText(true);text.setMinHeight(50);
            text.getStyleClass().add("reader");
            details.setCenter(text);
            long lines=body.isEmpty()?0:body.lines().count();
            var foot=label("읽기 전용 미리보기   ·   "+lines+"줄   ·   "+body.codePointCount(0,body.length())+"자","muted");
            foot.setId("readerinfo");
            BorderPane.setMargin(foot,new Insets(8,0,0,2));
            details.setBottom(foot);
        }
    }
    private void render(JsonNode item,int version,int page,int pages){
        work(()->api.page(id(item),version,page),bytes->{
            var image=new ImageView(new Image(new ByteArrayInputStream(bytes)));
            image.setId("page");image.setPreserveRatio(true);image.setSmooth(true);
            var paper=new StackPane(image);paper.getStyleClass().add("pdf-paper");
            var scroll=new ScrollPane(paper);scroll.getStyleClass().add("pdf-scroll");
            image.fitWidthProperty().bind(scroll.widthProperty().subtract(48));
            scroll.setFitToWidth(true);scroll.setMinHeight(50);
            details.setCenter(scroll);
            var prev=button("prev","◀  이전",()->render(item,version,page-1,pages));
            var next=button("next","다음  ▶",()->render(item,version,page+1,pages));
            prev.setDisable(page==1);next.setDisable(page==pages);
            var where=new Label(page+" / "+pages+" 쪽");where.setId("pageinfo");where.getStyleClass().add("metadata-value");
            var hint=new Label("읽기 전용 렌더링");hint.getStyleClass().add("muted");hint.setMinWidth(0);
            for(var n:List.<Region>of(prev,next,where))n.setMinWidth(Region.USE_PREF_SIZE);
            var bar=new HBox(14,prev,where,next,hint);
            bar.setAlignment(Pos.CENTER);bar.setPadding(new Insets(10,0,0,0));
            details.setBottom(bar);
        },"PDF "+page+"/"+pages+"쪽 표시 · 무결성 확인 완료");
    }
    private static final Map<String,String> ACTIONS=Map.ofEntries(
        Map.entry("SETUP","저장소 생성"),Map.entry("LOGIN","잠금 해제"),Map.entry("LOCK","수동 잠금"),
        Map.entry("AUTO_LOCK","자동 잠금"),Map.entry("EXIT","앱 종료 잠금"),Map.entry("SESSION_REPLACED","세션 교체"),
        Map.entry("IMPORT","문서 등록"),Map.entry("VERSION","새 버전"),Map.entry("RESTORE","버전 복원"),
        Map.entry("VIEW","열람"),Map.entry("VIEW_DLP_ALERT","열람 · 패턴 경고"),Map.entry("METADATA","분류 변경"),
        Map.entry("TRASH","휴지통 이동"),Map.entry("UNTRASH","휴지통 복원"),Map.entry("PURGE","영구 삭제"));
    static String action(String code){
        if(code.startsWith("LOGIN_FAILURES_"))return "로그인 실패 "+code.substring(15)+"회 기록";
        return ACTIONS.getOrDefault(code,code);
    }
    private void audit(){
        work(()->{
            var names=new HashMap<String,String>();
            for(boolean bin:new boolean[]{false,true})
                for(JsonNode d:api.list(bin,""))names.put(id(d),d.at("/meta/name").asText()+(bin?"  (휴지통)":""));
            return Map.entry(api.get("audit"),names);
        },result->{
            var events=result.getKey();var names=result.getValue();
            navigation("audit");
            documents=null;details=null;search=null;
            var list=new ListView<JsonNode>();list.setId("events");
            events.forEach(list.getItems()::add);
            list.setCellFactory(l->new ListCell<>(){
                @Override protected void updateItem(JsonNode e,boolean empty){
                    super.updateItem(e,empty);setText(null);setGraphic(null);
                    if(empty || e==null)return;
                    String code=e.get("action").asText(),target=e.get("target").asText();
                    var seq=new Label("#"+e.get("seq").asLong());seq.getStyleClass().add("muted");seq.setMinWidth(54);
                    var time=new Label(dates.format(Instant.ofEpochMilli(e.get("time").asLong())));time.setMinWidth(150);
                    var what=new Label(action(code));what.getStyleClass().add("metadata-value");what.setMinWidth(150);
                    if(code.contains("DLP")||code.startsWith("LOGIN_FAILURES")||code.equals("PURGE"))what.getStyleClass().add("audit-flag");
                    var doc=new Label(target.equals("-")?"저장소":names.getOrDefault(target,"삭제된 문서  ·  "+target.substring(0,Math.min(8,target.length()))));
                    doc.getStyleClass().add("muted");doc.setMinWidth(0);
                    var row=new HBox(12,seq,time,what,doc);row.setAlignment(Pos.CENTER_LEFT);row.setPadding(new Insets(3,2,3,2));
                    setGraphic(row);
                }
            });
            VBox.setVgrow(list,Priority.ALWAYS);
            String last=events.isEmpty()?"-":dates.format(Instant.ofEpochMilli(events.get(0).get("time").asLong()));
            var summary=label("●  HMAC-SHA256 체인 검증 일치   ·   총 "+events.size()+"건   ·   마지막 기록 "+last
                +"\n이벤트 내용 변경, 순서 변경, 끝 행 삭제가 확인되면 저장소를 즉시 잠급니다. 최근 기록부터 표시합니다.","scan-clean");
            summary.setId("auditsummary");summary.setMaxWidth(Double.MAX_VALUE);
            var page=stack(label("감사 기록","page-title"),summary,list);
            page.getStyleClass().add("library-page");
            root.setCenter(page);
        },"감사 기록 무결성 확인 완료");
    }
    @Override public void stop()throws Exception{
        closing=true;timer.stop();io.shutdownNow();
        try{if(api!=null)api.close();}finally{if(server!=null)server.close();}
    }
}
