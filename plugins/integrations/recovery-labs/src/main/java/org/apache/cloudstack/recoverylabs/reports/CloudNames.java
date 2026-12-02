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
package org.apache.cloudstack.recoverylabs.reports;

import javax.inject.Inject;

import org.apache.cloudstack.recoverylabs.core.RlDb;
import org.apache.cloudstack.recoverylabs.core.RlDb.Row;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import com.cloud.domain.Domain;
import com.cloud.domain.dao.DomainDao;

/** {@link Names} from the domain table and HaloPSA's client cache ({@code halo_client_cache}, read only; absent when HaloPSA never synced). */
public class CloudNames implements Names {
    private static final Logger LOG = LogManager.getLogger(CloudNames.class);
    static final String Q_HALO_NAME = "SELECT name FROM cloud.halo_client_cache WHERE halo_client_id = ?";

    @Inject
    private DomainDao domainDao;

    @Override
    public String haloClient(Long haloClientId) {
        if (haloClientId == null) {
            return null;
        }
        try {
            Row r = RlDb.queryOne(Q_HALO_NAME, haloClientId);
            return r == null ? null : r.str("name");
        } catch (RuntimeException e) {
            LOG.debug("Halo client name for {} is not available: {}", haloClientId, e.getMessage());
            return null;
        }
    }

    @Override
    public String domain(long domainId) {
        Domain d = domainDao == null ? null : domainDao.findById(domainId);
        return d == null ? null : d.getName();
    }
}
