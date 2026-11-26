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
package org.apache.cloudstack.siteconnection.dao;

import java.util.List;

import org.apache.cloudstack.siteconnection.SiteConnectionVO;

import com.cloud.utils.db.GenericDaoBase;
import com.cloud.utils.db.SearchBuilder;
import com.cloud.utils.db.SearchCriteria;

public class SiteConnectionDaoImpl extends GenericDaoBase<SiteConnectionVO, Long> implements SiteConnectionDao {
    private final SearchBuilder<SiteConnectionVO> providerExternalSearch;
    private final SearchBuilder<SiteConnectionVO> providerSearch;

    public SiteConnectionDaoImpl() {
        providerExternalSearch = createSearchBuilder();
        providerExternalSearch.and("providerId", providerExternalSearch.entity().getProviderId(), SearchCriteria.Op.EQ);
        providerExternalSearch.and("externalId", providerExternalSearch.entity().getExternalId(), SearchCriteria.Op.EQ);
        providerExternalSearch.done();
        providerSearch = createSearchBuilder();
        providerSearch.and("providerId", providerSearch.entity().getProviderId(), SearchCriteria.Op.EQ);
        providerSearch.done();
    }

    @Override
    public SiteConnectionVO findByProviderAndExternalId(long providerId, String externalId) {
        SearchCriteria<SiteConnectionVO> sc = providerExternalSearch.create();
        sc.setParameters("providerId", providerId);
        sc.setParameters("externalId", externalId);
        return findOneIncludingRemovedBy(sc);
    }

    @Override
    public List<SiteConnectionVO> listByProvider(long providerId) {
        SearchCriteria<SiteConnectionVO> sc = providerSearch.create();
        sc.setParameters("providerId", providerId);
        return listBy(sc);
    }
}
