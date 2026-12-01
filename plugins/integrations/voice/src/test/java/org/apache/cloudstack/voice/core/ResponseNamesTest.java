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
package org.apache.cloudstack.voice.core;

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
 * Every Voice API command must name its response after the command. A response without a name is
 * serialised under the JSON key "null", and the UI then shows "No Data" (the Call Records defect of 1 Dec 2026).
 * A command names it by VoiceListCmd.respond/respondPage, setResponseName, or a response built with getCommandName().
 */
public class ResponseNamesTest {

    @Test
    public void everyCommandNamesItsResponse() throws IOException {
        Path root = Paths.get("src/main/java/org/apache/cloudstack/voice");
        List<Path> cmds;
        try (Stream<Path> s = Files.walk(root)) {
            cmds = s.filter(p -> p.getFileName().toString().endsWith("Cmd.java") && p.toString().contains("command")).collect(Collectors.toList());
        }
        assertTrue("found the command sources", cmds.size() > 50);
        List<String> unnamed = new ArrayList<>();
        for (Path p : cmds) {
            String src = new String(Files.readAllBytes(p), StandardCharsets.UTF_8);
            if (!src.contains("@APICommand")) {
                continue;
            }
            boolean named = src.contains("respond(") || src.contains("respondPage(") || src.contains("setResponseName(")
                    || src.contains("(getCommandName())");
            if (!named) {
                unnamed.add(p.getFileName().toString());
            }
        }
        assertTrue("commands whose response has no name (reply under key \"null\"): " + unnamed, unnamed.isEmpty());
    }
}
