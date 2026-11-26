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
package org.apache.cloudstack.siteconnection.driver;

import java.util.ArrayList;
import java.util.List;

public class PlanOptions {
    public Plan current;
    public List<Plan> available = new ArrayList<>();
    public List<Plan> pending = new ArrayList<>();
    /** Set when the carrier refuses plan changes for this service through the API. */
    public String unavailableReason;
    /** Shown with the options, e.g. that technology upgrades are done in the carrier portal. */
    public String note;

    public static class Plan {
        public String ref;
        public String name;
        public Integer speedDown;
        public Integer speedUp;
        public Integer monthlyCostCents;
        public Boolean immediate;
        public String warning;
        /** Date a pending change takes effect (yyyy-MM-dd). */
        public String effective;
    }
}
