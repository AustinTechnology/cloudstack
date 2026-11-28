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
// distributed under the License is distributed on an
// "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND,
// either express or implied. See the License for the specific
// language governing permissions and limitations under the License.

package org.apache.cloudstack.framework.extensions.credentials;

import java.util.UUID;

/** Validated reference to one typed credential at a CloudStack-owned resource. */
public final class CredentialRef {
    public enum Kind {
        WINRM_PASSWORD("winrm", "password", true),
        SMB_PASSWORD("smb", "password", true),
        SSH_PRIVATE_KEY("ssh", "private_key", false);

        private final String path;
        private final String field;
        private final boolean usernameRequired;

        Kind(String path, String field, boolean usernameRequired) {
            this.path = path;
            this.field = field;
            this.usernameRequired = usernameRequired;
        }

        String path() {
            return path;
        }

        String field() {
            return field;
        }

        boolean usernameRequired() {
            return usernameRequired;
        }
    }

    private final UUID resourceId;
    private final Kind kind;

    public CredentialRef(UUID resourceId, Kind kind) {
        if (resourceId == null || kind == null) {
            throw new IllegalArgumentException("Invalid credential reference");
        }
        this.resourceId = resourceId;
        this.kind = kind;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof CredentialRef && resourceId.equals(((CredentialRef) other).resourceId)
                && kind == ((CredentialRef) other).kind;
    }

    @Override
    public int hashCode() {
        return java.util.Objects.hash(resourceId, kind);
    }

    public UUID resourceId() {
        return resourceId;
    }

    public Kind kind() {
        return kind;
    }
}
