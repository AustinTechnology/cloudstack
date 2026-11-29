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
package org.apache.cloudstack.voice.carrier.otw;

import org.apache.cloudstack.voice.spi.VoiceVendorException;

/** An OTW portal failure. Messages come from the portal's {@code alert-danger} box or the HTTP status, never from a form value. */
public class OtwException extends VoiceVendorException {
    private static final long serialVersionUID = 1L;

    public OtwException(String message) {
        super(message);
    }

    public OtwException(String message, Throwable cause) {
        super(message, cause);
    }

    /**
     * The session had expired. For a write the request was redirected to the login page, so it was not applied; the session has been
     * re-established and the caller must re-read the object before deciding whether to try again. A billable confirm is never retried blind.
     */
    public static class SessionExpired extends OtwException {
        private static final long serialVersionUID = 1L;

        public SessionExpired(String message) {
            super(message);
        }
    }
}
