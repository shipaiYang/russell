package com.russell.symlink;

import com.intellij.execution.filters.TextConsoleBuilderFactory;
import com.intellij.execution.ui.ConsoleView;
import com.intellij.execution.ui.ConsoleViewContentType;
import com.intellij.openapi.components.Service;
import com.intellij.openapi.diagnostic.Logger;
import com.intellij.openapi.project.Project;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

@Service(Service.Level.PROJECT)
public final class RussellLogService {
    private static final Logger LOG = Logger.getInstance(RussellLogService.class);
    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final Project project;
    private final Queue<LogEntry> backlog = new ConcurrentLinkedQueue<>();
    private volatile ConsoleView consoleView;

    public RussellLogService(@NotNull Project project) {
        this.project = project;
    }

    public static void debug(@Nullable Project project, @NotNull String message) {
        log(project, "DEBUG", message, ConsoleViewContentType.LOG_DEBUG_OUTPUT, null);
    }

    public static void info(@Nullable Project project, @NotNull String message) {
        log(project, "INFO ", message, ConsoleViewContentType.NORMAL_OUTPUT, null);
    }

    public static void warn(@Nullable Project project, @NotNull String message) {
        log(project, "WARN ", message, ConsoleViewContentType.LOG_WARNING_OUTPUT, null);
    }

    public static void error(@Nullable Project project, @NotNull String message, @Nullable Throwable throwable) {
        log(project, "ERROR", message, ConsoleViewContentType.ERROR_OUTPUT, throwable);
    }

    private static void log(
            @Nullable Project project,
            @NotNull String level,
            @NotNull String message,
            @NotNull ConsoleViewContentType contentType,
            @Nullable Throwable throwable
    ) {
        String line = "[" + FORMATTER.format(LocalDateTime.now()) + "] [" + level + "] " + message;
        if (throwable == null) {
            LOG.info(line);
            System.out.println(line);
        } else {
            LOG.warn(line, throwable);
            System.err.println(line);
            throwable.printStackTrace(System.err);
        }

        if (project != null && !project.isDisposed()) {
            project.getService(RussellLogService.class).append(line, contentType, throwable);
        }
    }

    public @NotNull ConsoleView createConsole() {
        ConsoleView existing = consoleView;
        if (existing != null) {
            return existing;
        }

        ConsoleView created = TextConsoleBuilderFactory.getInstance().createBuilder(project).getConsole();
        consoleView = created;
        flushBacklog();
        info(project, "Russell Log console initialized.");
        return created;
    }

    private void append(@NotNull String message, @NotNull ConsoleViewContentType contentType, @Nullable Throwable throwable) {
        ConsoleView current = consoleView;
        if (current == null) {
            backlog.add(new LogEntry(message, contentType, throwable));
            return;
        }

        current.print(message + System.lineSeparator(), contentType);
        if (throwable != null) {
            current.print(throwable.toString() + System.lineSeparator(), ConsoleViewContentType.ERROR_OUTPUT);
            for (StackTraceElement stackTraceElement : throwable.getStackTrace()) {
                current.print("    at " + stackTraceElement + System.lineSeparator(), ConsoleViewContentType.ERROR_OUTPUT);
            }
        }
    }

    private void flushBacklog() {
        LogEntry entry;
        while ((entry = backlog.poll()) != null) {
            append(entry.message(), entry.contentType(), entry.throwable());
        }
    }

    private record LogEntry(
            @NotNull String message,
            @NotNull ConsoleViewContentType contentType,
            @Nullable Throwable throwable
    ) {
    }
}

