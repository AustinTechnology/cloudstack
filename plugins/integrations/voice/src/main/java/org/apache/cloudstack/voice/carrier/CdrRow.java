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

/** One CDR CSV row with the 12 columns the portal exports, as raw strings. {@code dateTime} is AEST (fixed UTC+10). */
public class CdrRow {
    public String callId;
    public String dateTime;
    public String source;
    public String destination;
    public String duration;
    public String state;
    public String direction;
    public String rateplan;
    public String price;
    public String invoiceNumber;
    public String sipAuthUser;
    public String divertReason;
}
