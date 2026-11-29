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
package org.apache.cloudstack.halopsa;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.Test;

/**
 * Damian's naming rule (29 Nov 2026): nothing the plugin writes into Halo says "CloudStack"; it says "Austin Cloud". The payload tests
 * ({@code NoCloudStackInHaloPayloadsTest}, {@code OrderEngineTest}) prove the text that is built; this guard covers the rest: every string literal in
 * the main sources that says "CloudStack" must be one of the CloudStack-side messages below (API/config descriptions, alerts, history, UI plan reasons).
 * A new literal fails here until it is reviewed, and renamed if it can reach Halo.
 */
public class NoCloudStackInHaloTextTest {
    /** Literals that stay: they are shown in CloudStack only (config descriptions, API errors, history and plan reasons). File name, then a fragment of the literal. */
    private static final List<String[]> CLOUDSTACK_SIDE = Arrays.asList(
            new String[] {"HaloProvisioningManagerImpl.java", "one CloudStack job of an order"},
            new String[] {"HaloProvisioningManagerImpl.java", "CloudStack's default limits"},
            new String[] {"HaloProvisioningManagerImpl.java", "create CloudStack resources"},
            new String[] {"HaloBillingManagerImpl.java", "billing-recon's CloudStack provider"},
            new String[] {"OrderEngine.java", "against Halo and CloudStack"},
            new String[] {"AssetPlanner.java", "VM no longer exists in CloudStack"},
            new String[] {"AssetPlanner.java", "CloudStack attributes changed"},
            new String[] {"AssetReconcilers.java", "CloudStack attributes changed"},
            new String[] {"LinePlanner.java", "no CloudStack quantity"});
    private static final Pattern SKIP = Pattern.compile("@Param|@Parameter|@APICommand|ConfigKey|META-INF/cloudstack|org[./]apache[./]cloudstack|LOG\\.|^\\s*(\\*|/\\*|//)|^\\s*import ");
    private static final Pattern LITERAL = Pattern.compile("\"((?:[^\"\\\\]|\\\\.)*)\"");

    @Test
    public void everyCloudStackLiteralInTheSourcesIsCloudStackSide() throws IOException {
        Path root = Paths.get("src/main/java");
        assertTrue("run from the module directory", Files.isDirectory(root));
        List<String> unexpected = new ArrayList<>();
        try (Stream<Path> files = Files.walk(root)) {
            for (Path p : files.filter(f -> f.toString().endsWith(".java")).collect(Collectors.toList())) {
                String name = p.getFileName().toString();
                for (String line : Files.readAllLines(p)) {
                    if (SKIP.matcher(line).find()) {
                        continue;
                    }
                    Matcher m = LITERAL.matcher(line);
                    while (m.find()) {
                        String lit = m.group(1);
                        if (lit.toLowerCase().contains("cloudstack") && CLOUDSTACK_SIDE.stream().noneMatch(a -> a[0].equals(name) && lit.contains(a[1]))) {
                            unexpected.add(name + ": " + lit);
                        }
                    }
                }
            }
        }
        assertEquals("these literals may reach Halo; say \"Austin Cloud\" or add them to CLOUDSTACK_SIDE with a reason", new ArrayList<String>(), unexpected);
    }
}
