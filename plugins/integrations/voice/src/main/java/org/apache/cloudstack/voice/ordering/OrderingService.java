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
package org.apache.cloudstack.voice.ordering;

import java.util.List;

import org.apache.cloudstack.voice.ordering.api.response.VoiceOrderLocationResponse;
import org.apache.cloudstack.voice.ordering.api.response.VoiceOrderResponse;
import org.apache.cloudstack.voice.ordering.api.response.VoicePortResponse;
import org.apache.cloudstack.voice.ordering.api.response.VoiceSuburbResponse;

import com.cloud.utils.component.PluggableService;

/** The ordering lane's API surface (DESIGN 5.2): quote, order, finish, list orders, ports, cancel a number. */
public interface OrderingService extends PluggableService {
    String EVENT_ORDER_SUBMIT = "VOICE.ORDER.SUBMIT";
    String EVENT_ORDER_FINISH = "VOICE.ORDER.FINISH";
    String EVENT_NUMBER_CANCEL = "VOICE.NUMBER.CANCEL";
    String EVENT_PORT_LINK = "VOICE.PORT.LINK";

    List<VoiceSuburbResponse> listSuburbs(String term, String providerId);

    List<VoiceOrderLocationResponse> listLocations(String search, String providerId);

    VoiceOrderResponse quote(String kind, String domainId, String suburb, String locationId, Integer rangeSize, String providerId);

    VoiceOrderResponse order(String quoteId, String confirmedPrice, String routingJson);

    VoiceOrderResponse finishOrder(String orderId, String routingJson);

    List<VoiceOrderResponse> listOrders(String id, String domainId, String state);

    List<VoicePortResponse> listPorts(String id, String domainId, String state, boolean details);

    VoicePortResponse linkPort(String id, String domainId, String routingJson);

    String cancelNumber(String number, String confirmation, String providerId);
}
