package rkcc.studio.ui.compiler;

import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.stage.DirectoryChooser;
import javafx.stage.Window;
import rkcc.studio.app.StudioMetadata;
import rkcc.studio.compiler.capabilities.TargetPlatform;
import rkcc.studio.compiler.configuration.JavaProjectTemplateService;
import rkcc.studio.compiler.execution.CompilerService;
import rkcc.studio.compiler.provider.CompilerProvider;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Essential Java/RKCC project creation modal strictly respecting verified compiler compatibility
 * templates and refusing accidental folder overwrites.
 */
public final class NewJavaProjectDialog {

    private NewJavaProjectDialog() {
    }

    public static Optional<JavaProjectTemplateService.CreatedProject> showAndCreate(
        Window owner,
        CompilerService compilerService
    ) {
        JavaProjectTemplateService templateService = new JavaProjectTemplateService();

        Dialog<JavaProjectTemplateService.CreatedProject> dialog = new Dialog<>();
        if (owner != null) {
            dialog.initOwner(owner);
        }
        dialog.setTitle("New Java / RKCC Project — " + StudioMetadata.APP_NAME);
        dialog.setHeaderText("Create Portable Java or RKCC Compiler Project");

        ButtonType createType = new ButtonType("Create Project", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().setAll(createType, ButtonType.CANCEL);

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(14));

        TextField nameField = new TextField("rkcc-sample");
        TextField parentField = new TextField(System.getProperty("user.home"));
        TextField sourceNameField = new TextField("Main.java");
        TextField buildDirField = new TextField(".rkcc-build");

        Button browseBtn = new Button("Browse...");
        browseBtn.setOnAction(e -> {
            DirectoryChooser dc = new DirectoryChooser();
            dc.setTitle("Choose Parent Directory");
            File f = dc.showDialog(owner);
            if (f != null) {
                parentField.setText(f.getAbsolutePath());
            }
        });
        HBox parentRow = new HBox(6, parentField, browseBtn);
        HBox.setHgrow(parentField, Priority.ALWAYS);

        ComboBox<CompilerProvider> providerBox = new ComboBox<>(
            FXCollections.observableArrayList(compilerService.providerRegistry().all()));
        compilerService.providerRegistry().find(compilerService.configuration().activeProviderId())
            .ifPresent(providerBox::setValue);

        ComboBox<TargetPlatform> targetBox = new ComboBox<>(
            FXCollections.observableArrayList(TargetPlatform.values()));
        targetBox.setValue(compilerService.configuration().targetPlatform());

        ComboBox<JavaProjectTemplateService.ProjectTemplate> templateBox = new ComboBox<>();
        Label templateDesc = new Label();
        templateDesc.setWrapText(true);

        Runnable refreshTemplates = () -> {
            String pid = providerBox.getValue() != null ? providerBox.getValue().id() : "standard-java";
            var eligible = templateService.templatesForProvider(pid);
            templateBox.setItems(FXCollections.observableArrayList(eligible));
            if (!eligible.isEmpty()) {
                templateBox.setValue(eligible.get(0));
                templateDesc.setText(eligible.get(0).description());
            }
            if ("standard-java".equals(pid)) {
                targetBox.setValue(TargetPlatform.JVM_BYTECODE);
            } else {
                targetBox.setValue(TargetPlatform.LINUX_X86_64);
            }
        };
        providerBox.setOnAction(e -> refreshTemplates.run());
        templateBox.setOnAction(e -> {
            var sel = templateBox.getValue();
            if (sel != null) {
                templateDesc.setText(sel.description());
            }
        });
        refreshTemplates.run();

        int r = 0;
        grid.add(new Label("Project Name:"), 0, r);
        grid.add(nameField, 1, r++);
        grid.add(new Label("Parent Folder:"), 0, r);
        grid.add(parentRow, 1, r++);
        grid.add(new Label("Main Source File:"), 0, r);
        grid.add(sourceNameField, 1, r++);
        grid.add(new Label("Compiler Provider:"), 0, r);
        grid.add(providerBox, 1, r++);
        grid.add(new Label("Target Platform:"), 0, r);
        grid.add(targetBox, 1, r++);
        grid.add(new Label("Build Directory:"), 0, r);
        grid.add(buildDirField, 1, r++);
        grid.add(new Label("Template:"), 0, r);
        grid.add(templateBox, 1, r++);
        grid.add(templateDesc, 1, r);

        dialog.getDialogPane().setContent(grid);
        dialog.setResultConverter(btn -> {
            if (btn != createType) {
                return null;
            }
            try {
                String pid = providerBox.getValue() != null ? providerBox.getValue().id() : "standard-java";
                return templateService.createProject(
                    Path.of(parentField.getText().trim()),
                    nameField.getText(),
                    sourceNameField.getText(),
                    pid,
                    targetBox.getValue(),
                    buildDirField.getText(),
                    templateBox.getValue()
                );
            } catch (IOException ex) {
                Alert err = new Alert(Alert.AlertType.ERROR, ex.getMessage(), ButtonType.OK);
                if (owner != null) {
                    err.initOwner(owner);
                }
                err.showAndWait();
                return null;
            }
        });
        return dialog.showAndWait();
    }
}
