// Licensed to the Apache Software Foundation (ASF) under one
// or more contributor license agreements.  See the NOTICE file
// distributed with this work for additional information
// regarding copyright ownership.  The ASF licenses this file
// to you under the Apache License, Version 2.0 (the
// "License"); you may not use this file except in compliance
// with the License.  You may obtain a copy of the License at
//
//   http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing,
// software distributed under the License is distributed on an
// "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
// KIND, either express or implied.  See the License for the
// specific language governing permissions and limitations
// under the License.
package org.apache.cloudstack.licensing.core;

import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.Test;

/**
 * Every Licensing API command must name its response after the command: a response without a name is serialised under the JSON key "null" and the UI
 * shows "No Data". Also no response may carry a field named jobid or jobstatus, which CloudStack's serializer owns. Covers every lane's commands.
 */
public class ResponseNamesTest {

    private static List<Path> sources(String endsWith, String contains) throws IOException {
        try (Stream<Path> s = Files.walk(Paths.get("src/main/java/org/apache/cloudstack/licensing"))) {
            return s.filter(p -> p.getFileName().toString().endsWith(endsWith) && p.toString().contains(contains)).collect(Collectors.toList());
        }
    }

    @Test
    public void everyCommandNamesItsResponse() throws IOException {
        List<Path> cmds = sources("Cmd.java", "command");
        assertTrue("found the command sources", cmds.size() >= 12);
        List<String> unnamed = new ArrayList<>();
        for (Path p : cmds) {
            String src = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
            if (!src.contains("@APICommand")) {
                continue;
            }
            if (!(src.contains("respond(") || src.contains("setResponseName(") || src.contains("(getCommandName())"))) {
                unnamed.add(p.getFileName().toString());
            }
        }
        assertTrue("commands whose response has no name: " + unnamed, unnamed.isEmpty());
    }

    @Test
    public void noResponseUsesTheSerializersJobKeys() throws IOException {
        for (Path p : sources("Response.java", "response")) {
            String src = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
            assertTrue(p + " uses a reserved key", !src.contains("\"jobid\"") && !src.contains("\"jobstatus\""));
        }
    }
}
