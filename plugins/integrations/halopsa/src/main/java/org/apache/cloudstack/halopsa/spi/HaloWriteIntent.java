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
package org.apache.cloudstack.halopsa.spi;

/** One intended Halo write (DESIGN P15). Every write, dry-run or live, goes through {@link HaloWriter#submit}. */
public class HaloWriteIntent {
    private final Feature feature;
    private final String operation;
    private final String naturalKey;
    private final String method;
    private final String path;
    private final String payloadJson;
    private final Reconciler reconciler;
    private final String haloObjectType;
    private final Long haloObjectId;
    private Long userId;

    /**
     * @param naturalKey     at most one open outbox row exists per key, for example {@code riline:<line id>:<run uuid>}
     * @param payloadJson    the request body as it will be sent, normally a JSON array
     * @param reconciler     may be {@code null} (then the intent is sent as is in live mode and no readback is done)
     */
    public HaloWriteIntent(Feature feature, String operation, String naturalKey, String method, String path, String payloadJson,
            Reconciler reconciler, String haloObjectType, Long haloObjectId) {
        this.feature = feature;
        this.operation = operation;
        this.naturalKey = naturalKey;
        this.method = method;
        this.path = path;
        this.payloadJson = payloadJson;
        this.reconciler = reconciler;
        this.haloObjectType = haloObjectType;
        this.haloObjectId = haloObjectId;
    }

    public Feature getFeature() {
        return feature;
    }

    public String getOperation() {
        return operation;
    }

    public String getNaturalKey() {
        return naturalKey;
    }

    public String getMethod() {
        return method;
    }

    public String getPath() {
        return path;
    }

    public String getPayloadJson() {
        return payloadJson;
    }

    public Reconciler getReconciler() {
        return reconciler;
    }

    public String getHaloObjectType() {
        return haloObjectType;
    }

    public Long getHaloObjectId() {
        return haloObjectId;
    }

    public Long getUserId() {
        return userId;
    }

    public HaloWriteIntent byUser(Long userId) {
        this.userId = userId;
        return this;
    }
}
