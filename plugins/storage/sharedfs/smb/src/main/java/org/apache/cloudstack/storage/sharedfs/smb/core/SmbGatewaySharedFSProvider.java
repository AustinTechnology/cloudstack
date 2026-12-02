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
package org.apache.cloudstack.storage.sharedfs.smb.core;

import java.util.EnumSet;
import java.util.Set;

import javax.inject.Inject;

import org.apache.cloudstack.storage.sharedfs.SharedFS;
import org.apache.cloudstack.storage.sharedfs.SharedFSLifeCycle;
import org.apache.cloudstack.storage.sharedfs.SharedFSProvider;

import com.cloud.utils.component.AdapterBase;

/**
 * The {@code SMBGATEWAY} shared filesystem provider (DESIGN 3.1): an SMB file server on a gateway VM with an RBD data disk, on the customer's
 * network. Servers are created only through {@code createFileServer}, which has the SMB parameters; the generic create command is refused.
 */
public class SmbGatewaySharedFSProvider extends AdapterBase implements SharedFSProvider {
    public static final String NAME = String.valueOf(SharedFSProviderType.SMBGATEWAY);

    @Inject
    private SmbGatewaySharedFSLifeCycle lifecycle;

    @Override
    public String getName() {
        return NAME;
    }

    @Override
    public void configure() {
        // nothing to prepare: the lifecycle is a bean of this module
    }

    @Override
    public SharedFSLifeCycle getSharedFSLifeCycle() {
        return lifecycle;
    }

    @Override
    public SharedFS.Protocol getProtocol() {
        return SharedFS.Protocol.SMB;
    }

    @Override
    public Set<SharedFS.FileSystemType> getSupportedFileSystemTypes() {
        return EnumSet.of(SharedFS.FileSystemType.BTRFS, SharedFS.FileSystemType.NTFS);
    }

    @Override
    public boolean isGenericCreateAllowed() {
        return false;
    }
}
