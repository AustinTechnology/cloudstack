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
package org.apache.cloudstack.halopsa.core.metrics;

import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

import org.apache.cloudstack.halopsa.spi.HaloMetrics;

/** In-memory counters and gauges rendered as Prometheus text. Metric names are passed whole (with the {@code halopsa_} prefix). */
public class HaloMetricsImpl implements HaloMetrics {
    private final Map<String, Double> counters = new ConcurrentHashMap<>();
    private final Map<String, Double> gauges = new ConcurrentHashMap<>();

    static String key(String name, String... labels) {
        if (labels == null || labels.length == 0) {
            return name;
        }
        StringBuilder b = new StringBuilder(name).append('{');
        for (int i = 0; i + 1 < labels.length; i += 2) {
            if (i > 0) {
                b.append(',');
            }
            b.append(labels[i]).append("=\"").append(escape(labels[i + 1])).append('"');
        }
        return b.append('}').toString();
    }

    static String escape(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ");
    }

    @Override
    public void counter(String name, double increment, String... labels) {
        counters.merge(key(name, labels), increment, Double::sum);
    }

    @Override
    public void gauge(String name, double value, String... labels) {
        gauges.put(key(name, labels), value);
    }

    /** Current value of a series (tests); NaN when absent. */
    public double value(String name, String... labels) {
        String k = key(name, labels);
        Double v = counters.get(k);
        if (v == null) {
            v = gauges.get(k);
        }
        return v == null ? Double.NaN : v;
    }

    /** Prometheus text exposition of everything recorded. */
    public String render() {
        StringBuilder b = new StringBuilder();
        append(b, counters, "counter");
        append(b, gauges, "gauge");
        return b.toString();
    }

    private static void append(StringBuilder b, Map<String, Double> m, String type) {
        Map<String, Double> sorted = new TreeMap<>(m);
        String lastName = null;
        for (Map.Entry<String, Double> e : sorted.entrySet()) {
            String name = e.getKey().contains("{") ? e.getKey().substring(0, e.getKey().indexOf('{')) : e.getKey();
            if (!name.equals(lastName)) {
                b.append("# TYPE ").append(name).append(' ').append(type).append('\n');
                lastName = name;
            }
            b.append(e.getKey()).append(' ').append(fmt(e.getValue())).append('\n');
        }
    }

    private static String fmt(double d) {
        return d == Math.rint(d) && Math.abs(d) < 1e15 ? Long.toString((long) d) : Double.toString(d);
    }
}
