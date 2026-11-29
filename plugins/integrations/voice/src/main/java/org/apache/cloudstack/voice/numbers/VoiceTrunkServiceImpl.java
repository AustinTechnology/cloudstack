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
package org.apache.cloudstack.voice.numbers;

import javax.inject.Inject;

import org.apache.cloudstack.voice.numbers.NumbersOps.Result;
import org.apache.cloudstack.voice.numbers.NumbersStore.TrunkRow;
import org.apache.cloudstack.voice.spi.TrunkCreated;
import org.apache.cloudstack.voice.spi.TrunkRef;
import org.apache.cloudstack.voice.spi.TrunkSpec;
import org.apache.cloudstack.voice.spi.VoiceTrunkService;

/** The numbers lane's side of the cross-lane trunk interface (DESIGN 1.2): the PBX lane creates trunks and reads their passwords through it. */
public class VoiceTrunkServiceImpl implements VoiceTrunkService {
    @Inject
    private NumbersOps ops;
    @Inject
    private NumbersStore store;

    /** A dry run creates nothing, so there is no password to hand back: the caller gets the refusal text. */
    @Override
    public TrunkCreated create(TrunkSpec spec) {
        Result<TrunkCreated> r = ops.createTrunk(spec);
        if (r.dryRun) {
            throw NumbersOps.refuse(r.message);
        }
        return r.value;
    }

    @Override
    public TrunkRef find(String sipUser) {
        TrunkRow t = store.trunkBySipUser(sipUser);
        return t == null ? null : NumbersOps.ref(t, ops.domainOfTrunk(t));
    }

    @Override
    public String fetchPassword(TrunkRef trunk) {
        TrunkRow t = store.trunkById(trunk.id);
        if (t == null) {
            throw NumbersOps.refuse("Trunk not found");
        }
        return ops.fetchPassword(t);
    }
}
