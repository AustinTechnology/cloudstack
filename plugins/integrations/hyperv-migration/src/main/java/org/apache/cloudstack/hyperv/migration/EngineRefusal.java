// Licensed to the Apache Software Foundation (ASF) under one
// or more contributor license agreements. See the NOTICE file
// distributed with this work for additional information
// regarding copyright ownership. The ASF licenses this file
// to you under the Apache License, Version 2.0 (the "License");
// you may not use this file except in compliance with the License.
// You may obtain a copy of the License at
//
//   http://www.apache.org/licenses/LICENSE-2.0
//
// Unless required by applicable law or agreed to in writing, software
// distributed under the License is distributed on an "AS IS" BASIS,
// WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
// See the License for the specific language governing permissions and
// limitations under the License.
package org.apache.cloudstack.hyperv.migration;

import java.io.IOException;
import java.util.Set;

/**
 * The engine answered {@code ok:false} with one of its fixed error codes. For these codes the engine documents that
 * nothing was changed, so the caller may treat the request as not applied. Any other failure (timeout, transport,
 * unparsable reply, ambiguous_outcome, internal_error, provider_unavailable) stays an outcome that must be read back.
 */
final class EngineRefusal extends IOException {
    private static final long serialVersionUID = 1L;
    static final Set<String> NOTHING_CHANGED = Set.of("invalid_arguments", "invalid_request", "unsupported_version", "unsupported_operation",
            "not_found", "conflict", "stale_revision", "operation_pending", "recipient_not_bound");
    private final String code;

    EngineRefusal(String code) {
        super("The engine refused the request (" + code + ")");
        this.code = code;
    }

    String code() { return code; }
}
