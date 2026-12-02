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
package org.apache.cloudstack.recoverylabs.engine;

import javax.inject.Inject;

import org.apache.cloudstack.recoverylabs.core.RlStore;
import org.apache.cloudstack.recoverylabs.spi.ResourceLog;
import org.apache.cloudstack.recoverylabs.spi.RlTypes.ResourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RunRef;
import org.apache.commons.lang3.StringUtils;

/** The write-ahead intent log over {@code rl_resource} (DESIGN 4.6). */
public class ResourceLogImpl implements ResourceLog {
    @Inject
    private RlStore store;

    public ResourceLogImpl() {
    }

    public ResourceLogImpl(RlStore store) {
        this.store = store;
    }

    @Override
    public long intend(RunRef run, ResourceKind kind, String extRef) {
        return store.insertResource(run.id, kind.db(), StringUtils.abbreviate(extRef, 255));
    }

    @Override
    public void created(long id) {
        store.setResourceState(id, "created", null);
    }

    @Override
    public void deleted(long id) {
        store.setResourceState(id, "deleted", null);
    }

    @Override
    public void failed(long id, String why) {
        store.setResourceState(id, "failed", StringUtils.abbreviate(why, 512));
    }
}
