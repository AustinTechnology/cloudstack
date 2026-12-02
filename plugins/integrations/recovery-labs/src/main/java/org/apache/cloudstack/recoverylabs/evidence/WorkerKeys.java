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
package org.apache.cloudstack.recoverylabs.evidence;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;

import org.apache.commons.lang3.StringUtils;

import com.cloud.utils.exception.CloudRuntimeException;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.KeyPair;

/** The plugin-generated SSH key of a worker and the {@code authorized_keys} line that restricts it to the forced command (DESIGN 7.1). */
public final class WorkerKeys {
    /** Where the worker's wrapper lives; the wrapper execs only an allowlisted pyz. */
    public static final String WRAPPER = "/usr/local/sbin/rl-worker-wrapper";

    private WorkerKeys() {
    }

    public static final class Pair {
        public final String privatePem;
        public final String publicLine;

        Pair(String privatePem, String publicLine) {
            this.privatePem = privatePem;
            this.publicLine = publicLine;
        }
    }

    /** ECDSA P-256: small, and accepted by every OpenSSH that has dropped SHA-1 RSA signatures. */
    public static Pair generate(String comment) {
        try {
            KeyPair kp = KeyPair.genKeyPair(new JSch(), KeyPair.ECDSA, 256);
            ByteArrayOutputStream priv = new ByteArrayOutputStream();
            kp.writePrivateKey(priv);
            ByteArrayOutputStream pub = new ByteArrayOutputStream();
            kp.writePublicKey(pub, comment);
            kp.dispose();
            return new Pair(priv.toString(StandardCharsets.US_ASCII), pub.toString(StandardCharsets.US_ASCII).trim());
        } catch (JSchException e) {
            throw new CloudRuntimeException("Cannot generate the worker key: " + e.getMessage(), e);
        }
    }

    /**
     * The line an admin appends to {@code ~rlworker/.ssh/authorized_keys}. {@code restrict} turns off forwarding, ptys and agent; the forced command
     * means the key can run the wrapper and nothing else; {@code from} limits it to the management server when its address is known.
     */
    public static String installLine(String publicKeyLine, String fromAddress) {
        StringBuilder sb = new StringBuilder("command=\"").append(WRAPPER).append("\",restrict");
        if (StringUtils.isNotBlank(fromAddress)) {
            sb.append(",from=\"").append(fromAddress.trim()).append('"');
        }
        return sb.append(' ').append(publicKeyLine).toString();
    }

    /** {@code SHA256:<base64 without padding>} of the key blob, the form {@code ssh-keygen -lf} prints, for the admin to compare. */
    public static String fingerprint(String hostKey) {
        try {
            String[] p = hostKey.trim().split("\\s+");
            byte[] blob = Base64.getDecoder().decode(p[1]);
            byte[] d = MessageDigest.getInstance("SHA-256").digest(blob);
            return "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(d);
        } catch (Exception e) {
            return "";
        }
    }
}
