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
package org.apache.cloudstack.voice.yeastar;

import org.apache.cloudstack.voice.spi.VoiceVendorException;

/** A Yeastar API failure: HTTP, transport or a non-zero {@code errcode}. Messages never carry a client secret or token. */
public class YeastarException extends VoiceVendorException {
    private static final long serialVersionUID = 1L;
    private final int errcode;

    public YeastarException(String message) {
        this(message, 0);
    }

    public YeastarException(String message, int errcode) {
        super(message);
        this.errcode = errcode;
    }

    public YeastarException(String message, Throwable cause) {
        super(message, cause);
        this.errcode = 0;
    }

    public int errcode() {
        return errcode;
    }
}
