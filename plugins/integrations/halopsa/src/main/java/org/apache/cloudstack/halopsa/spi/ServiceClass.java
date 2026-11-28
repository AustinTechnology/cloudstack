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

/** Effect classes of a customer mapping (DESIGN section 2.1 rule 6). */
public enum ServiceClass {
    CUSTOMER("customer"), MANAGED_SERVICE("managed-service"), INTERNAL("internal");

    private final String db;

    ServiceClass(String db) {
        this.db = db;
    }

    public String db() {
        return db;
    }

    public static ServiceClass fromDb(String s) {
        for (ServiceClass c : values()) {
            if (c.db.equalsIgnoreCase(s)) {
                return c;
            }
        }
        throw new IllegalArgumentException("Unknown service class: " + s);
    }
}
