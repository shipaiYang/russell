package com.russell.symlink;

import com.intellij.openapi.project.DumbAware;
import com.intellij.openapi.project.Project;
import com.intellij.openapi.wm.ToolWindow;
import com.intellij.openapi.wm.ToolWindowFactory;
import com.intellij.ui.content.Content;
import com.intellij.ui.content.ContentFactory;
import org.jetbrains.annotations.NotNull;

public class RussellLogToolWindowFactory implements ToolWindowFactory, DumbAware {
    public static final String TOOL_WINDOW_ID = "Russell Log";

    @Override
    public void createToolWindowContent(@NotNull Project project, @NotNull ToolWindow toolWindow) {
        RussellLogService logService = project.getService(RussellLogService.class);
        ContentFactory contentFactory = ContentFactory.getInstance();
        Content content = contentFactory.createContent(logService.createConsole().getComponent(), "", false);
        toolWindow.getContentManager().addContent(content);
        RussellLogService.info(project, "Russell Log tool window created.");
    }

    @Override
    public boolean shouldBeAvailable(@NotNull Project project) {
        return true;
    }
}
