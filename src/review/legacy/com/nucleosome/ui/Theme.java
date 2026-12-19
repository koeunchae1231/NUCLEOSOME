package com.nucleosome.ui;

import java.util.Objects;
import javafx.collections.ObservableList;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.DialogPane;

public final class Theme {
    private static final String CSS = Objects.requireNonNull(
            Theme.class.getResource("theme.css"), "Missing NUCLEOSOME stylesheet").toExternalForm();
    private static final String ROOT_CLASS = "nucleosome-theme";

    private Theme() {}

    public static Scene scene(Parent root, double width, double height) {
        Scene scene = new Scene(root, width, height);
        attach(scene.getStylesheets());
        addRootClass(root);
        scene.rootProperty().addListener((property, previous, current) -> addRootClass(current));
        return scene;
    }

    public static void apply(DialogPane pane) {
        attach(pane.getStylesheets());
        addRootClass(pane);
    }

    private static void addRootClass(Parent root) {
        if (!root.getStyleClass().contains(ROOT_CLASS)) {
            root.getStyleClass().add(ROOT_CLASS);
        }
    }

    private static void attach(ObservableList<String> stylesheets) {
        if (!stylesheets.contains(CSS)) {
            stylesheets.add(CSS);
        }
    }
}
