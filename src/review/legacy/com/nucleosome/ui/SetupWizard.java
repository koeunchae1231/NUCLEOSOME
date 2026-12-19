package com.nucleosome.ui;

import java.util.List;
import java.util.Objects;
import javafx.application.Application;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.stage.Stage;

/** UI-only prototype. Does not generate, validate or persist security credentials. */
public class SetupWizard extends Application {
    private static final List<String> STEPS = List.of(
            "원본 저장소 안내", "비밀번호 설정", "TOTP 등록", "복구 코드 확인",
            "원본 복구 키", "비상 해제 키", "화면 시연 완료");
    private final BorderPane root = new BorderPane();
    private VBox content = new VBox(12);
    private final StackPane pageArea = new StackPane();
    private final Label progress = new Label();
    private final VBox stepList = new VBox(5);
    private final Button back = new Button("이전");
    private final Button next = new Button("다음");
    private int index;

    @Override public void start(Stage stage) {
        var appIcon = new Image(Objects.requireNonNull(
                getClass().getResourceAsStream("/NULOGO.png")));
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
        var sidebarBody = new VBox(14, label("초기 설정", "section-caption"), stepList);
        sidebarBody.setPadding(new Insets(10, 10, 0, 10));
        var sidebar = new VBox(10, brand, sidebarBody);
        sidebar.getStyleClass().add("wizard-sidebar");
        sidebar.getStyleClass().add("sidebar");
        sidebar.setPrefWidth(245);
        sidebar.setMinWidth(245);
        root.setLeft(sidebar);

        var warning = label("설정 화면 시연 · 실제 문서와 비밀번호 사용 금지 · 실서비스 차단", "wizard-notice");
        warning.setWrapText(true);
        var footer = new HBox(12, back, next);
        footer.setAlignment(Pos.CENTER_RIGHT);
        back.setOnAction(e -> { if (index > 0) { index--; render(); } });
        next.getStyleClass().add("button-primary");
        next.setOnAction(e -> { if (index < STEPS.size() - 1) { index++; render(); } else stage.close(); });
        var workspace = new VBox(14, new VBox(8, warning, progress), pageArea, footer);
        workspace.getStyleClass().addAll("workspace", "wizard-workspace");
        VBox.setVgrow(pageArea, Priority.ALWAYS);
        root.setCenter(workspace);
        render();
        Scene scene = Theme.scene(root, 1120, 720);
        scene.getStylesheets().add(Objects.requireNonNull(
                SetupWizard.class.getResource("setup-wizard.css")).toExternalForm());
        stage.setScene(scene);
        stage.setMinWidth(1030);
        stage.setMinHeight(600);
        stage.setTitle("NUCLEOSOME");
        stage.show();
        next.requestFocus();
    }

    protected void extendReview(VBox page) { }

    private static Image windowIcon(Image source, int size) {
        var canvas = new Canvas(size, size);
        double height = size * source.getHeight() / source.getWidth();
        canvas.getGraphicsContext2D().drawImage(source, 0, (size - height) / 2, size, height);
        var snapshot = new SnapshotParameters();
        snapshot.setFill(Color.TRANSPARENT);
        return canvas.snapshot(snapshot, null);
    }

    private void render() {
        content.getChildren().stream().filter(TextInputControl.class::isInstance)
                .map(TextInputControl.class::cast).forEach(TextInputControl::clear);
        content = new VBox(12);
        stepList.getChildren().clear();
        for (int i = 0; i < STEPS.size(); i++) {
            var item = label((i + 1) + ". " + STEPS.get(i), "wizard-step");
            item.setMaxWidth(Double.MAX_VALUE);
            item.setWrapText(true);
            if (i == index) {
                item.getStyleClass().add("wizard-step-current");
                item.setAccessibleText(item.getText() + ", 현재 화면");
            } else if (i < index) {
                item.getStyleClass().add("wizard-step-visited");
                item.setAccessibleText(item.getText() + ", 이전 시연 화면");
            }
            stepList.getChildren().add(item);
        }
        progress.setText("단계 " + (index + 1) + " / " + STEPS.size());
        content.getChildren().add(label(STEPS.get(index), "page-title"));
        switch (index) {
            case 0 -> add("원본 문서는 단일 독립 암호화 저장소에서 관리합니다.",
                    "실제 저장소 위치 선택과 생성은 아직 연결하지 않았습니다.");
            case 1 -> {
                add("원본 저장소 비밀번호를 설정하는 화면입니다.",
                    "아래 입력란은 UI 시연용입니다. 입력값을 저장하거나 인증하지 않습니다.");
                addField("비밀번호 예시", new PasswordField(), "시연용 값 입력");
                addField("비밀번호 확인 예시", new PasswordField(), "시연용 값 다시 입력");
            }
            case 2 -> {
                add("TOTP는 오프라인으로 동작하며 최초 등록이 필수입니다.",
                    "아래 영역은 QR 코드의 위치만 보여 줍니다. 실제 등록 정보가 없습니다.");
                var qr = label("QR 코드 자리 표시\n(시연용 · 등록 불가)", "wizard-qr-placeholder");
                qr.setAlignment(Pos.CENTER);
                qr.setMinSize(176, 112);
                qr.setMaxSize(176, 112);
                content.getChildren().add(qr);
                var code = new TextField();
                code.setTextFormatter(new TextFormatter<String>(change ->
                        change.getControlNewText().matches("[0-9]{0,6}") ? change : null));
                addField("TOTP 예시 번호", code, "6자리 숫자");
            }
            case 3 -> add("복구 코드 발급과 확인은 초기 설정의 필수 조건입니다.",
                    "[예시 화면 — 실제 복구 코드를 표시하거나 발급하지 않습니다.]",
                    "실제 보관 및 확인 절차는 보안 서비스 연결 후 검증합니다.");
            case 4 -> add("원본 복구 키는 비밀번호 분실 시 키 계층 복구에 사용합니다.",
                    "실제 키는 최초 발급 시 한 번만 표시하도록 설계되어 있습니다.",
                    "발급 시 안전한 곳에 보관해야 합니다. 이 화면에서는 키를 발급하거나 표시하지 않습니다.");
            case 5 -> add("비상 해제 키는 고위험 인증 잠금 해제 전용입니다.",
                    "원본 비밀번호나 복호화를 우회할 수 없습니다.",
                    "별도 보호 암호로 사용자 지정 위치에 암호화 파일을 저장합니다.",
                    "파일을 다시 읽고 보호 암호를 재입력한 뒤 복호화·무결성·키 일치를 확인해야 등록됩니다.");
            case 6 -> add("화면 흐름 시연이 끝났습니다.",
                    "실제 초기 설정은 오프라인 TOTP 등록과 복구 코드 발급·확인이 모두 필요합니다.",
                    "이 시연에서는 저장소 설정, 인증 수단 등록 및 키 발급이 진행되지 않았습니다.");
            default -> throw new IllegalStateException();
        }
        if (index == 0 || index == STEPS.size()-1) extendReview(content);
        back.setDisable(index == 0);
        next.setText(index == STEPS.size() - 1 ? "시연 종료" : "다음");
        var scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setAccessibleText("현재 단계 내용");
        scroll.getStyleClass().add("workspace-scroll");
        pageArea.getChildren().setAll(scroll);
        // Keep navigation in the same tab sequence across re-rendered pages.
        if (back.isDisabled() && back.isFocused()) next.requestFocus();
    }

    private void addField(String name, TextField field, String prompt) {
        var title = label(name, "wizard-field-label");
        title.setLabelFor(field);
        field.setAccessibleText(name);
        field.setPromptText(prompt);
        field.setMaxWidth(460);
        content.getChildren().addAll(title, field);
    }

    private void add(String... lines) {
        var panel = new VBox(8);
        panel.setMaxWidth(760);
        panel.getStyleClass().addAll("panel", "wizard-panel");
        for (String line : lines) {
            var text = label(line, "page-description");
            text.setWrapText(true);
            panel.getChildren().add(text);
        }
        content.getChildren().add(panel);
    }

    private static Label label(String text, String cssClass) {
        var label = new Label(text);
        label.getStyleClass().add(cssClass);
        return label;
    }

    public static void main(String[] args) { launch(args); }
}

