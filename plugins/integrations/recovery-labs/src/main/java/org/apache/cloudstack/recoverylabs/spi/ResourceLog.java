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
package org.apache.cloudstack.recoverylabs.spi;

import org.apache.cloudstack.recoverylabs.spi.RlTypes.ResourceKind;
import org.apache.cloudstack.recoverylabs.spi.RlValues.RunRef;

/**
 * The write-ahead intent log (DESIGN 4.6). Every create is {@code intend} then the vendor call then {@code created}; a row stays {@code created}
 * until the delete has been read back and {@code deleted} is called. After a crash, rows that are not {@code deleted} are the cleanup list.
 */
public interface ResourceLog {
    long intend(RunRef run, ResourceKind kind, String extRef);

    void created(long id);

    void deleted(long id);

    void failed(long id, String why);
}
