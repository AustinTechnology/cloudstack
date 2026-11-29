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
package org.apache.cloudstack.voice.numbers;

/** The price type of a DID (DESIGN 6.5): its kind and, for a range pattern ({@code 6186170507#}), the number of numbers in it. */
public final class DidKinds {
    public final String kind;
    public final int rangeSize;

    private DidKinds(String kind, int rangeSize) {
        this.kind = kind;
        this.rangeSize = rangeSize;
    }

    /**
     * {@code 611300xxxxxx} is a 1300 number, {@code 611800xxxxxx} a 1800, {@code 6113xxxx} a 13 number, {@code 614xxxxxxxx} a mobile and a
     * {@code 612/3/7/8} number a geographic one. A trailing {@code #} marks a range: a geographic number has 11 digits, so a pattern of n digits
     * before the {@code #} covers 10^(11-n) numbers.
     */
    public static DidKinds of(String number) {
        boolean range = number.endsWith("#");
        String digits = range ? number.substring(0, number.length() - 1) : number;
        int size = 1;
        if (range) {
            int missing = 11 - digits.length();
            size = missing >= 1 && missing <= 4 ? (int) Math.pow(10, missing) : 1;
        }
        String kind = "other";
        if (digits.startsWith("611300") && digits.length() <= 12) {
            kind = "1300";
        } else if (digits.startsWith("611800") && digits.length() <= 12) {
            kind = "1800";
        } else if (digits.startsWith("6113") && digits.length() == 8 && !range) {
            kind = "13";
        } else if (digits.startsWith("614")) {
            kind = "mobile";
        } else if (digits.matches("^61[2378].*")) {
            kind = "geographic";
        }
        return new DidKinds(kind, size);
    }
}
