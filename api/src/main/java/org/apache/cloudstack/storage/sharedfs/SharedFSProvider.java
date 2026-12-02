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
package org.apache.cloudstack.storage.sharedfs;

import java.util.EnumSet;
import java.util.Set;

import com.cloud.utils.component.Adapter;

public interface SharedFSProvider extends Adapter {

    enum SharedFSProviderType {
        SHAREDFSVM, SMBGATEWAY
    }

    void configure();

    SharedFSLifeCycle getSharedFSLifeCycle();

    /** The protocol the file systems of this provider serve. */
    default SharedFS.Protocol getProtocol() {
        return SharedFS.Protocol.NFS;
    }

    /** The file system formats a file system of this provider may be created with. */
    default Set<SharedFS.FileSystemType> getSupportedFileSystemTypes() {
        return EnumSet.of(SharedFS.FileSystemType.EXT4, SharedFS.FileSystemType.XFS);
    }

    /**
     * Whether the generic {@code createSharedFileSystem} command may create a file system with this provider. A provider with its own
     * create command (extra parameters) returns false, and only a subclass of the generic command is accepted.
     */
    default boolean isGenericCreateAllowed() {
        return true;
    }
}
