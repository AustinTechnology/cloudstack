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
package org.apache.cloudstack.voice.rating;

import java.util.Date;
import java.util.List;

import org.apache.cloudstack.voice.rating.api.response.VoiceCategoryRuleResponse;
import org.apache.cloudstack.voice.rating.api.response.VoiceOfferingResponse;
import org.apache.cloudstack.voice.rating.api.response.VoiceRatingTestResponse;
import org.apache.cloudstack.voice.rating.api.response.VoiceTrunkOfferingResponse;

import com.cloud.utils.component.PluggableService;

/** Voice offerings (rate cards), the dated trunk to offering history, category rules and the CDR tester (DESIGN 6.3 to 6.5, 8.4). */
public interface VoiceRatingManager extends PluggableService {

    VoiceOfferingResponse createOffering(String name, String displayText, String trunkType, String planType, String planCategories, Integer allowanceMinutes,
            List<String> domainIds, String ratesJson, String didPricesJson, String sourceOfferingId);

    VoiceOfferingResponse updateOffering(String id, String name, String displayText, String state, String trunkType, String planType, String planCategories,
            Integer allowanceMinutes, List<String> domainIds, String ratesJson, String didPricesJson);

    boolean deleteOffering(String id);

    List<VoiceOfferingResponse> listOfferings(String id, String keyword, String trunkType, String state, String availableForDomainId);

    List<VoiceTrunkOfferingResponse> changeTrunkOffering(List<String> trunkIds, String offeringId, Date effective, String reason);

    List<VoiceTrunkOfferingResponse> listTrunkOfferings(String trunkId, String offeringId);

    List<VoiceCategoryRuleResponse> listCategoryRules();

    VoiceCategoryRuleResponse createCategoryRule(Integer priority, String direction, String rateplanRegex, String destinationRegex, String sourceRegex, String category,
            String description, Boolean enabled);

    VoiceCategoryRuleResponse updateCategoryRule(String id, Integer priority, String direction, String rateplanRegex, String destinationRegex, String sourceRegex,
            String category, String description, Boolean enabled);

    boolean deleteCategoryRule(String id);

    List<VoiceRatingTestResponse> testRating(String cdrLines, String offeringId, String trunkId);
}
