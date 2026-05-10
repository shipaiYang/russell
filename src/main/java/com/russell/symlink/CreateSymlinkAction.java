package com.russell.symlink;

import com.intellij.ide.IdeView;
import com.intellij.openapi.actionSystem.ActionUpdateThread;
import com.intellij.openapi.actionSystem.AnAction;
import com.intellij.openapi.actionSystem.AnActionEvent;
import com.intellij.openapi.actionSystem.CommonDataKeys;
import com.intellij.openapi.actionSystem.LangDataKeys;
import com.intellij.openapi.application.ApplicationManager;
import com.intellij.ide.util.PropertiesComponent;
import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.ui.Messages;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.psi.PsiDirectory;
import com.intellij.psi.PsiElement;
import com.intellij.psi.PsiFile;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;

public class CreateSymlinkAction extends AnAction implements DumbAware {
    static final String DIALOG_TITLE = "创建目录联接";
    static final String LAST_TARGET_PATH_KEY = "russell.lastTargetPath";

    @Override
    public @NotNull ActionUpdateThread getActionUpdateThread() {
        return ActionUpdateThread.BGT;
    }

    @Override
    public void update(@NotNull AnActionEvent e) {
        VirtualFile directory = getSelectedDirectory(e);
        e.getPresentation().setEnabledAndVisible(directory != null);
    }

    @Override
    public void actionPerformed(@NotNull AnActionEvent e) {
        Project project = e.getProject();
        VirtualFile selectedDirectory = getSelectedDirectory(e);
        if (project == null) {
            RussellLogService.debug(null, "Action invoked without project context.");
            return;
        }

        if (selectedDirectory == null) {
            RussellLogService.warn(project, "Action invoked but no local directory could be resolved from the current selection.");
            Messages.showWarningDialog(project, "当前未识别到可用的本地文件夹，请在项目树中选中一个文件夹后重试。", DIALOG_TITLE);
            return;
        }

        Path parentDirectory = toPath(selectedDirectory);
        RussellLogService.info(project, "Resolved directory from selection: " + selectedDirectory.getPath());
        if (parentDirectory == null) {
            RussellLogService.error(project, "Selected directory cannot be mapped to a local path: " + selectedDirectory.getPath(), null);
            Messages.showErrorDialog(project, "当前选择的目录无法映射到本地文件系统。", DIALOG_TITLE);
            return;
        }

        CreateSymlinkDialog dialog = new CreateSymlinkDialog(project, parentDirectory);
        if (!dialog.showAndGet()) {
            RussellLogService.debug(project, "Create symlink dialog canceled by user.");
            return;
        }

        CreateSymlinkDialog.SymlinkInput input = dialog.getSymlinkInput();
        Path targetPath = Path.of(input.targetPath()).normalize();
        Path linkPath = parentDirectory.resolve(input.linkName()).normalize();
        PropertiesComponent.getInstance(project).setValue(LAST_TARGET_PATH_KEY, targetPath.toString());
        RussellLogService.info(project, "Create link request. target=" + targetPath + ", link=" + linkPath);

        ApplicationManager.getApplication().executeOnPooledThread(
                () -> createLink(project, selectedDirectory, parentDirectory, targetPath, linkPath)
        );
    }

    private void createLink(
            @NotNull Project project,
            @NotNull VirtualFile selectedDirectory,
            @NotNull Path parentDirectory,
            @NotNull Path targetPath,
            @NotNull Path linkPath
    ) {
        try {
            validateRequest(parentDirectory, targetPath, linkPath);
            boolean usedJunction = false;
            boolean usedSymlinkFallback = false;

            if (shouldPreferWindowsJunction(targetPath)) {
                try {
                    createWindowsJunction(linkPath, targetPath);
                    usedJunction = true;
                    RussellLogService.info(project, "Directory junction created successfully: " + linkPath + " -> " + targetPath);
                } catch (Exception junctionEx) {
                    RussellLogService.warn(project, "Directory junction creation failed. Fallback to symbolic link. target=" + targetPath + ", link=" + linkPath);
                    RussellLogService.error(project, "Directory junction creation error: " + linkPath + " -> " + targetPath, junctionEx);
                    Files.createSymbolicLink(linkPath, targetPath);
                    usedSymlinkFallback = true;
                    RussellLogService.info(project, "Symbolic link created successfully after junction fallback: " + linkPath + " -> " + targetPath);
                }
            } else {
                Files.createSymbolicLink(linkPath, targetPath);
                RussellLogService.info(project, "Symbolic link created successfully: " + linkPath + " -> " + targetPath);
            }
            String successMessage = buildSuccessMessage(linkPath, usedJunction, usedSymlinkFallback);

            ApplicationManager.getApplication().invokeLater(() -> {
                selectedDirectory.refresh(false, true);
                Messages.showInfoMessage(
                        project,
                        successMessage,
                        DIALOG_TITLE
                );
            });
        } catch (Exception ex) {
            RussellLogService.error(project, "Failed to create link: " + linkPath + " -> " + targetPath, ex);
            String message = buildFailureMessage(ex, linkPath, targetPath);
            ApplicationManager.getApplication().invokeLater(() ->
                    Messages.showErrorDialog(project, message, DIALOG_TITLE)
            );
        }
    }

    private void validateRequest(@NotNull Path parentDirectory, @NotNull Path targetPath, @NotNull Path linkPath) throws IOException {
        if (!Files.isDirectory(parentDirectory)) {
            throw new IOException("当前选择的目录不存在。");
        }

        if (!Files.exists(targetPath, LinkOption.NOFOLLOW_LINKS)) {
            throw new IOException("目标地址不存在：\n" + targetPath);
        }

        if (!Objects.equals(linkPath.getParent(), parentDirectory)) {
            throw new IOException("联接名称不能包含路径。");
        }

        if (Files.exists(linkPath, LinkOption.NOFOLLOW_LINKS)) {
            throw new FileAlreadyExistsException(linkPath.toString());
        }
    }

    private @NotNull String buildFailureMessage(@NotNull Exception ex, @NotNull Path linkPath, @NotNull Path targetPath) {
        if (ex instanceof FileAlreadyExistsException) {
            return "当前目录下已存在同名文件或目录：\n" + linkPath;
        }
        if (ex instanceof InvalidPathException) {
            return "路径格式不正确，请检查输入内容。";
        }
        if (ex instanceof UnsupportedOperationException) {
            return "当前系统或文件系统不支持创建目录联接或软链接。";
        }
        String detail = ex.getMessage();
        if (isWindowsPrivilegeError(ex)) {
            String fallbackHint = Files.isDirectory(targetPath)
                    ? "\n当前版本会优先尝试目录联接；失败后再尝试软链接。若本次仍失败，请检查目标路径和写权限。"
                    : "\n文件软链接在 Windows 下通常需要管理员权限，或先开启开发者模式。";
            return "创建失败：当前系统权限不足。"
                    + fallbackHint
                    + "\n\n目标地址："
                    + targetPath
                    + "\n创建路径："
                    + linkPath;
        }
        return "创建失败：" + (detail == null || detail.isBlank() ? ex.getClass().getSimpleName() : detail);
    }

    private @NotNull String buildSuccessMessage(@NotNull Path linkPath, boolean usedJunction, boolean usedSymlinkFallback) {
        if (usedJunction) {
            return "目录联接创建成功：\n" + linkPath;
        }
        if (usedSymlinkFallback) {
            return "目录联接创建失败，已改为软链接创建成功：\n" + linkPath;
        }
        return "软链接创建成功：\n" + linkPath;
    }

    private boolean shouldPreferWindowsJunction(@NotNull Path targetPath) {
        return isWindows() && Files.isDirectory(targetPath, LinkOption.NOFOLLOW_LINKS);
    }

    private boolean isWindowsPrivilegeError(@NotNull Exception ex) {
        String detail = ex.getMessage();
        if (detail == null) {
            return false;
        }

        String normalized = detail.toLowerCase(Locale.ENGLISH);
        return normalized.contains("privilege")
                || normalized.contains("required privilege is not held by the client")
                || detail.contains("客户端没有所需的特权");
    }

    private boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ENGLISH).contains("win");
    }

    private void createWindowsJunction(@NotNull Path linkPath, @NotNull Path targetPath) throws IOException, InterruptedException {
        String command = "mklink /J \"" + linkPath + "\" \"" + targetPath + "\"";
        RussellLogService.debug(null, "Executing Windows junction command: " + command);

        Process process = new ProcessBuilder(
                "cmd.exe",
                "/c",
                command
        ).redirectErrorStream(true).start();

        String output;
        try (InputStream inputStream = process.getInputStream()) {
            output = new String(inputStream.readAllBytes(), Charset.defaultCharset()).trim();
        }

        int exitCode = process.waitFor();
        if (exitCode != 0) {
            throw new IOException(output.isBlank() ? "目录联接创建失败，系统未返回更多信息。" : output);
        }

        RussellLogService.debug(null, output.isBlank() ? "Windows junction command completed without console output." : output);
    }

    private @Nullable VirtualFile getSelectedDirectory(@NotNull AnActionEvent e) {
        VirtualFile[] files = e.getData(CommonDataKeys.VIRTUAL_FILE_ARRAY);
        if (files != null && files.length == 1) {
            return toLocalDirectory(files[0]);
        }

        VirtualFile file = e.getData(CommonDataKeys.VIRTUAL_FILE);
        if (file != null) {
            return toLocalDirectory(file);
        }

        PsiElement psiElement = e.getData(CommonDataKeys.PSI_ELEMENT);
        if (psiElement instanceof PsiDirectory psiDirectory) {
            return toLocalDirectory(psiDirectory.getVirtualFile());
        }
        if (psiElement instanceof PsiFile psiFile) {
            return toLocalDirectory(psiFile.getVirtualFile());
        }

        IdeView ideView = e.getData(LangDataKeys.IDE_VIEW);
        if (ideView != null) {
            PsiDirectory[] directories = ideView.getDirectories();
            if (directories.length == 1) {
                return toLocalDirectory(directories[0].getVirtualFile());
            }
        }

        return null;
    }

    private @Nullable VirtualFile toLocalDirectory(@Nullable VirtualFile file) {
        if (file == null || !file.isInLocalFileSystem()) {
            return null;
        }
        return file.isDirectory() ? file : file.getParent();
    }

    private @Nullable Path toPath(@NotNull VirtualFile file) {
        try {
            return Path.of(file.getPath());
        } catch (InvalidPathException ex) {
            return null;
        }
    }
}
