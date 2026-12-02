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
package org.apache.cloudstack.recoverylabs.restore;

import java.util.ArrayList;
import java.util.List;

import javax.inject.Inject;

import org.apache.cloudstack.recoverylabs.core.RlModel.Source;
import org.apache.cloudstack.recoverylabs.core.RlStore;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.SourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlValues.SourceRef;

/** {@link SourceDirectory} over core's {@link RlStore}. */
public class StoreSourceDirectory implements SourceDirectory {
    @Inject
    private RlStore store;
    @Inject
    private SecretCodec codec;

    @Override
    public SourceRef find(long id) {
        Source s = store.findSource(id);
        return s == null ? null : ref(s);
    }

    @Override
    public SourceRef findByUuid(String uuid) {
        Source s = store.findSourceByUuid(uuid);
        return s == null ? null : ref(s);
    }

    @Override
    public List<SourceRef> all() {
        List<SourceRef> out = new ArrayList<>();
        for (Source s : store.listSources()) {
            out.add(ref(s));
        }
        return out;
    }

    private SourceRef ref(Source s) {
        SourceRef x = new SourceRef();
        x.id = s.id;
        x.uuid = s.uuid;
        x.name = s.name;
        x.kind = SourceKind.parse(s.kind);
        x.url = s.url;
        x.username = s.username;
        x.password = s.passwordEnc == null ? null : codec.decrypt(s.passwordEnc);
        x.pveExtId = s.pveExtId;
        x.maxConcurrentRestores = s.maxConcurrentRestores;
        return x;
    }
}
