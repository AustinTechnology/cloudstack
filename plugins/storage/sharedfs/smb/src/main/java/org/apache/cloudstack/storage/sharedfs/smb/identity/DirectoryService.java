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
package org.apache.cloudstack.storage.sharedfs.smb.identity;

import org.apache.cloudstack.storage.sharedfs.smb.core.api.response.FileServerJobResponse;
import org.apache.cloudstack.storage.sharedfs.smb.identity.api.command.JoinFileServerDomainCmd;
import org.apache.cloudstack.storage.sharedfs.smb.identity.api.command.LeaveFileServerDomainCmd;
import org.apache.cloudstack.storage.sharedfs.smb.identity.api.command.TestFileServerDomainCmd;
import org.apache.cloudstack.storage.sharedfs.smb.identity.api.response.DirectoryTestResponse;

public interface DirectoryService {
    /** Validates, starts the join in the background and returns the job; the password is never stored beyond the job. */
    FileServerJobResponse join(JoinFileServerDomainCmd cmd);

    FileServerJobResponse leave(LeaveFileServerDomainCmd cmd);

    /** Runs the preflight and waits for it. */
    DirectoryTestResponse test(TestFileServerDomainCmd cmd);
}
