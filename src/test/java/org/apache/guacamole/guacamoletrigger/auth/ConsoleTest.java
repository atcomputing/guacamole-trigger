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

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.Assume;
import org.junit.Test;
import static org.junit.Assert.*;

/**
 * Tests command execution and output collection.
 */
public class ConsoleTest {

    /**
     * Verifies output capture and the behavior of an absent command.
     */
    @Test
    public void capturesBothStreamsAndHandlesMissingCommand() {
        Assume.assumeFalse(System.getProperty("os.name").toLowerCase().contains("win"));
        Console console = new Console(line -> {}, line -> {}, null, 2);
        assertEquals(0, console.run(null, Collections.emptyMap()));
        assertEquals(0, console.run("echo output; echo error >&2", Collections.emptyMap()));
        assertTrue(console.getBufferOutput().contains("output"));
        assertTrue(console.getBufferOutput().contains("error"));
    }

    /**
     * Verifies that a timed-out shell and its visible child are terminated.
     *
     * @throws Exception
     *     If the test process or temporary file fails.
     */
    @Test
    public void terminatesTimedOutCommand() throws Exception {
        Assume.assumeFalse(System.getProperty("os.name").toLowerCase().contains("win"));
        Console console = new Console(line -> {}, line -> {}, null, 1);
        Path pidFile = Files.createTempFile("guacamole-trigger-child", ".pid");
        Map<String, String> environment = new HashMap<>();
        environment.put("PID_FILE", pidFile.toString());
        long start = System.nanoTime();
        try {
            assertEquals(124, console.run("sleep 30 & echo $! > \"$PID_FILE\"; wait", environment));
            assertTrue("timeout should not wait for the full command",
                    java.util.concurrent.TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - start) < 10);
            long pid = Long.parseLong(new String(Files.readAllBytes(pidFile)).trim());
            assertFalse("child should be terminated",
                    ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false));
        }
        finally {
            Files.deleteIfExists(pidFile);
        }
    }
}
