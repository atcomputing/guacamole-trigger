/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package org.apache.guacamole.guacamoletrigger.auth;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Runs shell commands and retains a bounded snapshot of their output. Output
 * is also delivered to the supplied stream consumers. Each instance is
 * intended to run at most one command at a time.
 */
public class Console {

    /**
     * Logger for process and stream failures.
     */
    private static final Logger logger = LoggerFactory.getLogger(Console.class);

    /**
     * Maximum number of output lines retained.
     */
    private static final int BUFFER_LINES = 120;

    /**
     * Maximum number of characters retained per line.
     */
    private static final int LINE_LENGTH = 240;

    /**
     * Recent output lines, guarded by the deque itself.
     */
    private final Deque<String> buffer = new ArrayDeque<>();

    /**
     * Consumer of complete standard output lines.
     */
    private final Consumer<String> stdout;

    /**
     * Consumer of complete standard error lines.
     */
    private final Consumer<String> stderr;

    /**
     * Working directory for commands, or null for the inherited directory.
     */
    private final File cwd;

    /**
     * Maximum command runtime in seconds.
     */
    private final int commandTimeout;

    /**
     * Creates a command console.
     *
     * @param stdout
     *     Consumer of standard output lines.
     *
     * @param stderr
     *     Consumer of standard error lines.
     *
     * @param cwd
     *     Working directory, or null to inherit it.
     *
     * @param commandTimeout
     *     Maximum runtime in seconds.
     */
    public Console(Consumer<String> stdout, Consumer<String> stderr,
            File cwd, int commandTimeout) {
        this.stdout = stdout;
        this.stderr = stderr;
        this.cwd = cwd;
        this.commandTimeout = commandTimeout;
    }

    /**
     * Runs a command through the platform shell, waiting for it and collecting
     * output. Termination of descendant processes is best effort.
     *
     * @param command
     *     Shell command, or null or blank to skip execution.
     *
     * @param environment
     *     Variables to add to the inherited process environment.
     *
     * @return
     *     The exit code, 124 on timeout, or 1 on startup failure or
     *     interruption.
     */
    public int run(String command, Map<String, String> environment) {
        if (command == null || command.trim().isEmpty()) {
            logger.info("No command configured; skipping execution.");
            return 0;
        }

        ProcessBuilder builder = new ProcessBuilder();
        if (System.getProperty("os.name").toLowerCase().contains("win"))
            builder.command("cmd.exe", "/c", command);
        else
            builder.command("sh", "-c", command);
        Process process;
        try {
            builder.directory(cwd);
            builder.environment().putAll(environment);
            process = builder.start();
        }
        catch (IOException | IllegalArgumentException | NullPointerException e) {
            logger.error("Could not start command: {}", e.getMessage(), e);
            return 1;
        }

        close(process.getOutputStream());
        Thread out = startReader(process.getInputStream(), stdout, "stdout");
        Thread err = startReader(process.getErrorStream(), stderr, "stderr");
        int result = 1;
        try {
            if (process.waitFor(commandTimeout, TimeUnit.SECONDS))
                result = process.exitValue();
            else {
                logger.error("Command timed out after {} seconds.", commandTimeout);
                terminate(process);
                result = 124;
            }
        }
        catch (InterruptedException e) {
            logger.warn("Command interrupted; terminating it.", e);
            terminate(process);
            Thread.currentThread().interrupt();
        }
        finally {
            joinReader(out, process.getInputStream());
            joinReader(err, process.getErrorStream());
        }
        return result;
    }

    /**
     * Starts a daemon reader that buffers and forwards output lines.
     *
     * @param stream
     *     Process output stream to read.
     *
     * @param consumer
     *     Consumer of complete lines.
     *
     * @param name
     *     Stream name used in logs and the thread name.
     *
     * @return
     *     The started reader thread.
     */
    private Thread startReader(InputStream stream, Consumer<String> consumer,
            String name) {
        Thread thread = new Thread(() -> {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    synchronized (buffer) {
                        if (buffer.size() == BUFFER_LINES)
                            buffer.removeFirst();
                        buffer.addLast(line.substring(0, Math.min(line.length(), LINE_LENGTH)));
                    }
                    consumer.accept(line);
                }
            }
            catch (IOException e) {
                logger.warn("Could not read command {}: {}", name, e.getMessage());
            }
        }, "guacamole-trigger-" + name);
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    /**
     * Attempts to terminate a process and the descendants visible at the time
     * of the call, escalating to forcible termination if necessary.
     *
     * @param process
     *     Process to terminate.
     */
    private void terminate(Process process) {
        List<ProcessHandle> descendants = process.descendants().collect(Collectors.toList());
        for (int i = descendants.size() - 1; i >= 0; i--)
            descendants.get(i).destroy();
        process.destroy();
        try {
            if (!process.waitFor(1, TimeUnit.SECONDS))
                process.destroyForcibly();
            for (ProcessHandle child : descendants) {
                if (child.isAlive())
                    child.destroyForcibly();
            }
            if (!process.waitFor(5, TimeUnit.SECONDS))
                logger.error("Command process did not terminate.");
        }
        catch (InterruptedException e) {
            process.destroyForcibly();
            for (ProcessHandle child : descendants) {
                if (child.isAlive())
                    child.destroyForcibly();
            }
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Waits for a stream reader, closing its stream if it does not finish.
     *
     * @param thread
     *     Reader thread to wait for.
     *
     * @param stream
     *     Stream read by the thread.
     */
    private void joinReader(Thread thread, InputStream stream) {
        try {
            thread.join(1000);
            if (thread.isAlive()) {
                close(stream);
                thread.join(1000);
                if (thread.isAlive())
                    logger.warn("Command output reader did not terminate.");
            }
        }
        catch (InterruptedException e) {
            close(stream);
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Closes a process stream, logging any error.
     *
     * @param stream
     *     Stream to close.
     */
    private void close(java.io.Closeable stream) {
        try {
            stream.close();
        }
        catch (IOException e) {
            logger.warn("Could not close command stream: {}", e.getMessage());
        }
    }

    /**
     * Returns a snapshot of the retained output.
     *
     * @return
     *     Retained lines, each terminated by a newline.
     */
    public String getBufferOutput() {
        synchronized (buffer) {
            StringBuilder output = new StringBuilder();
            for (String line : buffer)
                output.append(line).append('\n');
            return output.toString();
        }
    }

    /**
     * Removes all retained output lines.
     */
    public void clear() {
        synchronized (buffer) {
            buffer.clear();
        }
    }
}
