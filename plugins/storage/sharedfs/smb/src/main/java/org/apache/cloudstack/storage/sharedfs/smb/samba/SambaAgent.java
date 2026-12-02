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

/**
 * Where the in-guest agent of the samba flavour lives and the files it reads, for the other lanes that build calls to it. Command line
 * (arguments are always an argument vector, never a shell; the agent prints one JSON document):
 * <pre>
 * fsagent bootstrap | apply &lt;desired.json&gt; | status | version
 * fsagent join --realm R --user U --secret-file F [--ou OU] [--admin-group G]   -&gt; {"netbiosDomain","fqdn","dc"}
 * fsagent leave &lt;request.json&gt;                                                 -&gt; {"computerObjectRemoved","warning"}
 * fsagent preflight &lt;request.json&gt;                                             -&gt; {"checks":[{"name","target","ok","detail"}]}
 * fsagent snapshot create|delete --token T | restore --share S --token T --dest D [--path REL]
 * </pre>
 * {@code /usr/local/sbin/fileshare-agent} is a symlink to the same script (the snapshots lane's spelling).
 */
public final class SambaAgent {
    public static final String AGENT = "/usr/local/sbin/fsagent";
    /** The desired state; written by every converge, 0600, never holds a secret. */
    public static final String DESIRED = "/run/fsagent/desired.json";
    /** The join password file (tmpfs, 0600), written and deleted by core. */
    public static final String JOIN_SECRET = "/run/fsagent/join.secret";

    private SambaAgent() {
    }
}
