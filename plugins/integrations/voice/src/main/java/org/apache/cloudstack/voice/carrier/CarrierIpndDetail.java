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
package org.apache.cloudstack.voice.carrier;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The structured IPND record of one location ({@code GET /voice/ipnd/location/<id>/json}, about 80 flat fields; DESIGN 21.2). Customer data:
 * shown to admins and the owner only. {@link #service} holds the {@code service_*} address fields without the prefix and without blanks.
 */
public class CarrierIpndDetail {
    public String carrierId;
    public String name;
    public String contactName;
    public String contactNumber;
    public String listCode;
    public String usageCode;
    /** OTW's {@code update_date} as sent ({@code yyyy-MM-dd HH:mm:ss}, portal time). */
    public String updated;
    public final Map<String, String> service = new LinkedHashMap<>();
    /** True when any {@code directory_*} address field differs from its {@code service_*} twin. */
    public boolean directoryDiffers;
}
