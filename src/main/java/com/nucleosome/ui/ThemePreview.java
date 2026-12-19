package com.nucleosome.ui;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import javafx.application.Application;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;

public final class ThemePreview extends Application {
    private enum Status {
        READY("검토 완료", "status-ready"),
        REVIEW("검토 대기", "status-review"),
        DRAFT("초안", "status-muted");

        final String label;
        final String style;

        Status(String label, String style) {
            this.label = label;
            this.style = style;
        }
    }

    private record Document(String name, String format, Status status, String updated, String size) {}

    private enum Collection {
        ALL("전체 문서", null),
        REVIEW("검토 대기", Status.REVIEW),
        READY("검토 완료", Status.READY),
        DRAFT("초안", Status.DRAFT);

        final String label;
        final Status status;

        Collection(String label, Status status) {
            this.label = label;
            this.status = status;
        }
    }

    private static final List<Document> SAMPLE_DOCUMENTS = List.of(
            new Document("프로젝트 운영 가이드", "PDF", Status.READY, "2026.11.22", "2.4 MB"),
            new Document("협업 업무 인수인계", "DOCX", Status.REVIEW, "2026.11.21", "460 KB"),
            new Document("분기별 운영 보고서", "PDF", Status.READY, "2026.11.20", "1.8 MB"),
            new Document("문서 분류 기준", "PDF", Status.REVIEW, "2026.11.18", "820 KB"),
            new Document("자료 목록 및 일정", "XLSX", Status.DRAFT, "2026.11.17", "240 KB"),
            new Document("정기 회의 기록", "TXT", Status.DRAFT, "2026.11.16", "36 KB"));

    @Override
    public void start(Stage stage) {
        var navigation = collections();
        var sidebar = sidebar(navigation);
        var search = new TextField();
        search.setPromptText("문서 이름 또는 형식 검색");
        search.setAccessibleText("문서 검색");

        var filtered = new FilteredList<>(FXCollections.observableArrayList(SAMPLE_DOCUMENTS));
        filtered.predicateProperty().bind(Bindings.createObjectBinding(() -> {
            var collection = navigation.getSelectionModel().getSelectedItem();
            var query = search.getText().strip().toLowerCase(Locale.ROOT);
            return document -> (collection == null || collection.status == null || collection.status == document.status())
                    && (document.name().toLowerCase(Locale.ROOT).contains(query)
                    || document.format().toLowerCase(Locale.ROOT).contains(query));
        }, navigation.getSelectionModel().selectedItemProperty(), search.textProperty()));
        var table = documentsTable(filtered);
        var inspector = panel("선택한 문서", "inspector");
        var preview = button("상세 보기", "button-primary");
        preview.disableProperty().bind(table.getSelectionModel().selectedItemProperty().isNull());
        preview.setOnAction(event -> showDetails(stage, table.getSelectionModel().getSelectedItem()));
        table.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2 && !preview.isDisabled()
                    && event.getTarget() instanceof Node node && insidePopulatedRow(node)) {
                preview.fire();
            }
        });
        table.getSelectionModel().selectedItemProperty().addListener(
                (property, previous, document) -> showSelection(inspector, document));
        showSelection(inspector, null);
        table.getSelectionModel().selectFirst();

        var export = button("내보내기", "button-secondary");
        export.setDisable(true);
        var actions = new HBox(8, export, preview);
        actions.setAlignment(Pos.CENTER_RIGHT);
        var title = new VBox(5, label("문서 보관함", "page-title"),
                label("예제 문서로 공통 테마를 확인합니다.", "page-description"));
        var heading = new HBox(16, title, spacer(), actions);
        heading.setAlignment(Pos.CENTER_LEFT);

        var count = label("", "muted");
        count.textProperty().bind(Bindings.size(filtered).asString("문서 %d개"));
        HBox.setHgrow(search, Priority.ALWAYS);
        var clear = button("지우기", "button-secondary");
        clear.disableProperty().bind(search.textProperty().isEmpty());
        clear.setOnAction(event -> {
            search.clear();
            search.requestFocus();
        });
        var toolbar = new HBox(10, search, clear, spacer(), count);
        toolbar.setAlignment(Pos.CENTER_LEFT);

        var tableCard = panel("문서 목록", "table-card");
        tableCard.getChildren().addAll(toolbar, table);
        VBox.setVgrow(table, Priority.ALWAYS);
        HBox.setHgrow(tableCard, Priority.ALWAYS);
        var workspace = new HBox(16, tableCard, inspector);
        VBox.setVgrow(workspace, Priority.ALWAYS);
        var main = new VBox(24, heading, workspace);
        main.getStyleClass().add("workspace");
        main.setMinWidth(760);
        main.setMinHeight(530);

        var scroll = new ScrollPane(main);
        scroll.setFitToWidth(true);
        scroll.setFitToHeight(true);
        scroll.getStyleClass().add("workspace-scroll");
        var root = new BorderPane(scroll, null, null, null, sidebar);
        stage.setScene(Theme.scene(root, 1160, 710));
        stage.setTitle("NUCLEOSOME | 테마 미리보기");
        stage.setMinWidth(1030);
        stage.setMinHeight(600);
        stage.show();
    }

    private static boolean insidePopulatedRow(Node node) {
        for (Node ancestor = node; ancestor != null; ancestor = ancestor.getParent()) {
            if (ancestor instanceof javafx.scene.control.TableRow<?> row) {
                return !row.isEmpty();
            }
        }
        return false;
    }

    private static ListView<Collection> collections() {
        var list = new ListView<>(FXCollections.observableArrayList(Collection.values()));
        list.getStyleClass().add("sidebar-list");
        list.setAccessibleText("문서 보기");
        list.setFixedCellSize(44);
        list.setPrefHeight(182);
        list.setCellFactory(view -> new ListCell<>() {
            @Override
            protected void updateItem(Collection item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item.label);
            }
        });
        list.getSelectionModel().select(Collection.ALL);
        return list;
    }

    private static VBox sidebar(ListView<Collection> list) {
        var logo = new ImageView(new Image(Objects.requireNonNull(
                ThemePreview.class.getResourceAsStream("/NULOGO.png"), "Missing project logo")));
        logo.setFitWidth(63);
        logo.setPreserveRatio(true);
        logo.setSmooth(true);
        var brand = new HBox(8, logo, label("NUCLEOSOME", "brand-name"));
        brand.getStyleClass().add("sidebar-brand");
        brand.setAlignment(Pos.CENTER_LEFT);
        var viewModes = new VBox(8, label("문서 보기", "section-caption"), list);
        var space = new Region();
        VBox.setVgrow(space, Priority.ALWAYS);
        var body = new VBox(30, viewModes, space,
                new VBox(11, new Separator(Orientation.HORIZONTAL), label("테마 미리보기", "muted")));
        body.getStyleClass().add("sidebar-body");
        VBox.setVgrow(body, Priority.ALWAYS);
        var sidebar = new VBox(brand, body);
        sidebar.getStyleClass().add("sidebar");
        sidebar.setPrefWidth(204);
        sidebar.setMinWidth(204);
        sidebar.setMaxWidth(204);
        return sidebar;
    }

    private static TableView<Document> documentsTable(FilteredList<Document> documents) {
        var table = new TableView<Document>();
        var sorted = new SortedList<>(documents);
        sorted.comparatorProperty().bind(table.comparatorProperty());
        table.setItems(sorted);
        table.setPlaceholder(label("표시할 문서가 없습니다.", "muted"));
        table.setAccessibleText("문서 목록");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setFixedCellSize(58);

        var name = new TableColumn<Document, Document>("문서 이름");
        name.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(data.getValue()));
        name.setComparator(java.util.Comparator.comparing(Document::name));
        name.setCellFactory(column -> new TableCell<>() {
            private final Label title = label("", "document-name");
            private final Label type = label("", "document-format");
            private final VBox graphic = new VBox(3, title, type);
            {
                graphic.setAlignment(Pos.CENTER_LEFT);
            }

            @Override
            protected void updateItem(Document item, boolean empty) {
                super.updateItem(item, empty);
                if (!empty && item != null) {
                    title.setText(item.name());
                    type.setText(item.format() + "  ·  " + item.size());
                }
                setGraphic(empty || item == null ? null : graphic);
            }
        });
        name.setMinWidth(200);
        name.setPrefWidth(300);

        var status = new TableColumn<Document, Status>("상태");
        status.setCellValueFactory(data -> new javafx.beans.property.ReadOnlyObjectWrapper<>(data.getValue().status()));
        status.setCellFactory(column -> new TableCell<>() {
            @Override
            protected void updateItem(Status item, boolean empty) {
                super.updateItem(item, empty);
                setGraphic(empty || item == null ? null : statusBadge(item));
            }
        });
        status.setMinWidth(96);
        status.setPrefWidth(104);
        var date = new TableColumn<Document, String>("수정일");
        date.setCellValueFactory(data -> new ReadOnlyStringWrapper(data.getValue().updated()));
        date.getStyleClass().add("date-column");
        date.setMinWidth(105);
        date.setPrefWidth(117);
        table.getColumns().addAll(List.of(name, status, date));
        table.getColumns().forEach(column -> column.setReorderable(false));
        return table;
    }

    private static void showSelection(VBox inspector, Document document) {
        inspector.getChildren().remove(1, inspector.getChildren().size());
        if (document == null) {
            inspector.getChildren().add(label("목록에서 문서를 선택하세요.", "muted"));
            return;
        }
        var fileTile = new StackPane(label(document.format(), "file-extension"));
        fileTile.getStyleClass().add("file-tile");
        var title = label(document.name(), "inspector-title");
        title.setWrapText(true);
        title.setMinHeight(Region.USE_PREF_SIZE);
        inspector.getChildren().addAll(fileTile, title, statusBadge(document.status()), new Separator(),
                metadata("파일 형식", document.format()), metadata("파일 크기", document.size()),
                metadata("수정일", document.updated()));
    }

    private static void showDetails(Stage owner, Document document) {
        if (document == null) return;
        var dialog = new Dialog<Void>();
        dialog.initOwner(owner);
        dialog.setTitle("문서 상세");
        dialog.setHeaderText(document.name());
        var pane = dialog.getDialogPane();
        var content = new VBox(14, statusBadge(document.status()), metadata("파일 형식", document.format()),
                metadata("파일 크기", document.size()), metadata("수정일", document.updated()));
        content.setPadding(new Insets(0, 0, 4, 0));
        pane.setContent(content);
        var close = new ButtonType("닫기", ButtonBar.ButtonData.OK_DONE);
        pane.getButtonTypes().add(close);
        pane.lookupButton(close).getStyleClass().add("button-primary");
        Theme.apply(pane);
        dialog.showAndWait();
    }

    private static HBox metadata(String name, String value) {
        var row = new HBox(10, label(name, "muted"), spacer(), label(value, "metadata-value"));
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private static Label statusBadge(Status status) {
        var badge = label(status.label, "status-badge");
        badge.getStyleClass().add(status.style);
        return badge;
    }

    private static VBox panel(String title, String style) {
        var panel = new VBox(15, label(title, "panel-title"));
        panel.getStyleClass().addAll("panel", style);
        return panel;
    }

    private static Button button(String title, String style) {
        var button = new Button(title);
        button.getStyleClass().add(style);
        return button;
    }

    private static Label label(String text, String style) {
        var label = new Label(text);
        label.getStyleClass().add(style);
        return label;
    }

    private static Region spacer() {
        var region = new Region();
        HBox.setHgrow(region, Priority.ALWAYS);
        return region;
    }

    public static void main(String[] args) {
        launch(args);
    }
}
