package com.russell.symlink;

import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.fileChooser.FileChooserDescriptorFactory;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.DialogWrapper;
import com.intellij.openapi.ui.ValidationInfo;
import com.intellij.openapi.ui.TextFieldWithBrowseButton;
import com.intellij.ui.components.JBLabel;
import com.intellij.ui.components.JBTextField;
import com.intellij.util.ui.FormBuilder;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import javax.swing.JComponent;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Objects;

public class CreateSymlinkDialog extends DialogWrapper {
    private final @Nullable Project project;
    private final Path parentDirectory;
    private final TextFieldWithBrowseButton targetPathField = new TextFieldWithBrowseButton();
    private final JBTextField linkNameField = new JBTextField();
    private @Nullable String lastSuggestedLinkName;
    private boolean linkNameTouchedByUser;

    protected CreateSymlinkDialog(@Nullable Project project, @NotNull Path parentDirectory) {
        super(project);
        this.project = project;
        this.parentDirectory = parentDirectory;

        setTitle(CreateSymlinkAction.DIALOG_TITLE);
        setOKButtonText("创建");

        targetPathField.addBrowseFolderListener(
                "选择目标地址",
                "选择要链接到的文件或文件夹",
                project,
                FileChooserDescriptorFactory.createAllButJarContentsDescriptor()
        );
        targetPathField.getTextField().setColumns(35);
        linkNameField.setColumns(35);
        installRecentTargetPath();
        installAutoFillBehavior();

        init();
    }

    @Override
    protected @Nullable JComponent createCenterPanel() {
        return FormBuilder.createFormBuilder()
                .addComponent(new JBLabel("创建位置：" + parentDirectory))
                .addLabeledComponent("目标地址：", targetPathField)
                .addLabeledComponent("联接名称：", linkNameField)
                .getPanel();
    }

    private void installRecentTargetPath() {
        if (project == null) {
            return;
        }

        String lastTargetPath = PropertiesComponent.getInstance(project).getValue(CreateSymlinkAction.LAST_TARGET_PATH_KEY);
        if (lastTargetPath == null || lastTargetPath.isBlank()) {
            return;
        }

        targetPathField.setText(lastTargetPath);
        updateSuggestedLinkName(lastTargetPath, true);
    }

    private void installAutoFillBehavior() {
        targetPathField.getTextField().getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                syncSuggestion();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                syncSuggestion();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                syncSuggestion();
            }

            private void syncSuggestion() {
                updateSuggestedLinkName(targetPathField.getText().trim(), false);
            }
        });

        linkNameField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                markUserEdit();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                markUserEdit();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                markUserEdit();
            }

            private void markUserEdit() {
                String current = linkNameField.getText().trim();
                if (!Objects.equals(current, lastSuggestedLinkName)) {
                    linkNameTouchedByUser = !current.isEmpty();
                }
                if (current.isEmpty()) {
                    linkNameTouchedByUser = false;
                }
            }
        });
    }

    private void updateSuggestedLinkName(@NotNull String targetText, boolean force) {
        String suggested = suggestLinkName(targetText);
        if (suggested == null || suggested.isBlank()) {
            lastSuggestedLinkName = null;
            return;
        }

        String current = linkNameField.getText().trim();
        boolean shouldUpdate = force || current.isEmpty() || Objects.equals(current, lastSuggestedLinkName) || !linkNameTouchedByUser;
        if (!shouldUpdate) {
            lastSuggestedLinkName = suggested;
            return;
        }

        lastSuggestedLinkName = suggested;
        linkNameField.setText(suggested);
        linkNameTouchedByUser = false;
    }

    private @Nullable String suggestLinkName(@NotNull String targetText) {
        if (targetText.isBlank()) {
            return null;
        }

        try {
            Path targetPath = Path.of(targetText).normalize();
            Path fileName = targetPath.getFileName();
            return fileName == null ? null : fileName.toString();
        } catch (InvalidPathException ex) {
            return null;
        }
    }

    @Override
    protected @Nullable ValidationInfo doValidate() {
        String targetText = targetPathField.getText().trim();
        if (targetText.isEmpty()) {
            return new ValidationInfo("请输入目标地址。", targetPathField);
        }

        Path targetPath;
        try {
            targetPath = Path.of(targetText);
        } catch (InvalidPathException ex) {
            return new ValidationInfo("目标地址格式不正确。", targetPathField);
        }

        if (!targetPath.isAbsolute()) {
            return new ValidationInfo("目标地址必须使用绝对路径。", targetPathField);
        }

        if (!Files.exists(targetPath, LinkOption.NOFOLLOW_LINKS)) {
            return new ValidationInfo("目标地址不存在。", targetPathField);
        }

        String linkName = linkNameField.getText().trim();
        if (linkName.isEmpty()) {
            return new ValidationInfo("请输入联接名称。", linkNameField);
        }

        Path linkNamePath;
        try {
            linkNamePath = Path.of(linkName);
        } catch (InvalidPathException ex) {
            return new ValidationInfo("联接名称格式不正确。", linkNameField);
        }

        if (linkNamePath.isAbsolute() || linkNamePath.getNameCount() != 1) {
            return new ValidationInfo("联接名称只能填写名称，不能包含路径。", linkNameField);
        }

        Path linkPath = parentDirectory.resolve(linkNamePath.toString());
        if (Files.exists(linkPath, LinkOption.NOFOLLOW_LINKS)) {
            return new ValidationInfo("当前目录下已存在同名文件或目录。", linkNameField);
        }

        return null;
    }

    @NotNull
    public SymlinkInput getSymlinkInput() {
        return new SymlinkInput(targetPathField.getText().trim(), linkNameField.getText().trim());
    }

    public record SymlinkInput(@NotNull String targetPath, @NotNull String linkName) {
    }
}
