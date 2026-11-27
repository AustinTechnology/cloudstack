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
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.

package org.apache.cloudstack.framework.extensions.credentials;

import java.util.Arrays;

/** Short-lived in-memory credential; secret access is scoped to a callback. */
public final class ResolvedCredential implements AutoCloseable {
    @FunctionalInterface
    public interface SecretConsumer {
        void accept(char[] secret) throws Exception;
    }

    private final transient String username;
    private transient char[] secret;

    ResolvedCredential(String username, char[] secret) {
        this.username = username;
        this.secret = secret.clone();
    }

    public String username() {
        return username;
    }

    public synchronized void useSecret(SecretConsumer consumer) throws Exception {
        if (secret == null) {
            throw new IllegalStateException("Credential is closed");
        }
        char[] scoped = secret.clone();
        try {
            consumer.accept(scoped);
        } finally {
            Arrays.fill(scoped, '\0');
        }
    }

    @Override
    public synchronized void close() {
        if (secret != null) {
            Arrays.fill(secret, '\0');
            secret = null;
        }
    }

    @Override
    public String toString() {
        return "ResolvedCredential[redacted]";
    }
}
