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
package org.apache.cloudstack.storage.sharedfs.smb.samba;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.util.Map;

import org.apache.cloudstack.storage.sharedfs.smb.core.FileServerFlavor;
import org.junit.Assume;
import org.junit.Test;
import org.springframework.beans.factory.xml.XmlBeanDefinitionReader;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.core.io.ClassPathResource;

public class SambaWiringTest {
    @Test
    public void theLaneContextProvidesTheSambaFlavour() {
        GenericApplicationContext ctx = new GenericApplicationContext();
        new XmlBeanDefinitionReader(ctx).loadBeanDefinitions(new ClassPathResource("META-INF/cloudstack/sharedfs-provider-smb/spring-sharedfs-provider-smb-samba-context.xml"));
        ctx.refresh();
        try {
            Map<String, FileServerFlavor> flavors = ctx.getBeansOfType(FileServerFlavor.class);
            assertEquals(1, flavors.size());
            assertEquals("samba", flavors.values().iterator().next().name());
        } finally {
            ctx.close();
        }
    }

    /** The pure parts of the in-guest agent (ACL merge, network, firewall, smb.conf, restore paths) have python unit tests; run them where python3 exists. */
    @Test
    public void theAgentPythonUnitTestsPass() throws Exception {
        File dir = new File("src/test/python");
        Assume.assumeTrue("no python tests dir", dir.isDirectory());
        Process p;
        try {
            p = new ProcessBuilder("python3", "-B", "-m", "unittest", "discover", "-s", dir.getPath()).redirectErrorStream(true).start();
        } catch (java.io.IOException e) {
            Assume.assumeNoException("python3 is not installed", e);
            return;
        }
        String out = new String(p.getInputStream().readAllBytes());
        assertTrue(out, p.waitFor() == 0);
    }
}
