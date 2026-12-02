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
package org.apache.cloudstack.unifios.api.command.user;

import javax.inject.Inject;

import org.apache.cloudstack.acl.RoleType;
import org.apache.cloudstack.api.APICommand;
import org.apache.cloudstack.api.BaseCmd;
import org.apache.cloudstack.api.Parameter;
import org.apache.cloudstack.context.CallContext;
import org.apache.cloudstack.unifios.api.response.UniFiOSUploadResponse;
import org.apache.cloudstack.unifios.core.UniFiOSService;

@APICommand(name = "uploadUniFiOSControllerBackup", description = "Uploads a backup file for a restore, in base64 chunks of at most 700 KiB, in order", responseObject = UniFiOSUploadResponse.class, requestHasSensitiveInfo = true,
        responseHasSensitiveInfo = false, since = "4.23.0", authorized = {RoleType.Admin, RoleType.DomainAdmin, RoleType.User})
public class UploadUniFiOSControllerBackupCmd extends BaseCmd {

    @Inject
    private UniFiOSService service;

    @Parameter(name = "uploadid", type = CommandType.STRING, required = false, description = "ID of the upload (omit on the first chunk)", length = 40)
    private String uploadId;

    @Parameter(name = "filename", type = CommandType.STRING, required = false, description = "File name, ending in .unf or .unifi (first chunk)", length = 260)
    private String filename;

    @Parameter(name = "size", type = CommandType.LONG, required = false, description = "Size of the whole file in bytes (first chunk)")
    private Long size;

    @Parameter(name = "sha256", type = CommandType.STRING, required = false, description = "SHA-256 of the whole file, hexadecimal (first chunk)", length = 64)
    private String sha256;

    @Parameter(name = "idx", type = CommandType.INTEGER, required = false, description = "Chunk number, starting at 0")
    private Integer idx;

    @Parameter(name = "secretchunk", type = CommandType.STRING, required = false, description = "The chunk, base64 encoded (the name keeps it out of the API log)", length = 1000000)
    private String secretchunk;

    @Parameter(name = "last", type = CommandType.BOOLEAN, required = false, description = "True on the last chunk, which makes the server verify the file")
    private Boolean last;

    public String getUploadId() {
        return uploadId;
    }

    public String getFilename() {
        return filename;
    }

    public Long getSize() {
        return size;
    }

    public String getSha256() {
        return sha256;
    }

    public Integer getIdx() {
        return idx;
    }

    public String getSecretchunk() {
        return secretchunk;
    }

    public Boolean getLast() {
        return last;
    }

    @Override
    public void execute() {
        UniFiOSUploadResponse r = service.uploadBackup(uploadId, filename, size, sha256, idx, secretchunk, Boolean.TRUE.equals(last));
        r.setResponseName(getCommandName());
        setResponseObject(r);
    }

    @Override
    public long getEntityOwnerId() {
        return CallContext.current().getCallingAccount().getId();
    }
}
