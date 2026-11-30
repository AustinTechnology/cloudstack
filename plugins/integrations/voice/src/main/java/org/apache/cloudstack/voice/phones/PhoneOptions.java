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
package org.apache.cloudstack.voice.phones;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongFunction;

import org.apache.cloudstack.voice.yeastar.YeastarReads;

/**
 * What the deskphone forms offer for one PBX, read from the PBX (read-only): the Yealink models it lists, its extensions with the phones each already
 * has, and, for one model, the provisioning methods and templates it offers. Cached a few minutes per PBX (and per PBX and model) so opening the
 * dialogs does not hammer the PSE; a write through this lane drops the PBX's entries.
 */
public class PhoneOptions {
    static final Duration TTL = Duration.ofMinutes(5);

    public static class Ext {
        public String number;
        public String name;
        public int phones;
        public List<String> phoneModels = new ArrayList<>();
    }

    public static class Result {
        public List<YeastarPhones.ModelOpt> models;
        public List<Ext> extensions;
        /** The model the methods and templates are for (as the PBX spells it); null when none was asked for. */
        public String model;
        public List<String> methods;
        public List<YeastarPhones.TemplateOpt> templates;
    }

    private static final class Base {
        final Instant at;
        final List<YeastarPhones.ModelOpt> models;
        final List<Ext> extensions;

        Base(Instant at, List<YeastarPhones.ModelOpt> models, List<Ext> extensions) {
            this.at = at;
            this.models = models;
            this.extensions = extensions;
        }
    }

    private static final class ForModel {
        final Instant at;
        final List<String> methods;
        final List<YeastarPhones.TemplateOpt> templates;

        ForModel(Instant at, List<String> methods, List<YeastarPhones.TemplateOpt> templates) {
            this.at = at;
            this.methods = methods;
            this.templates = templates;
        }
    }

    private final LongFunction<YeastarPhones> pbxes;
    private final Clock clock;
    private final Map<Long, Base> bases = new ConcurrentHashMap<>();
    private final Map<String, ForModel> perModel = new ConcurrentHashMap<>();

    public PhoneOptions(LongFunction<YeastarPhones> pbxes, Clock clock) {
        this.pbxes = pbxes;
        this.clock = clock;
    }

    public void invalidate(long pbxId) {
        bases.remove(pbxId);
        perModel.keySet().removeIf(k -> k.startsWith(pbxId + "|"));
    }

    private boolean fresh(Instant at) {
        return at.plus(TTL).isAfter(clock.instant());
    }

    /** Throws {@link IllegalArgumentException} when {@code model} is given and the PBX does not list it; PBX errors propagate. */
    public Result read(long pbxId, String model) {
        YeastarPhones pbx = null;
        Base base = bases.get(pbxId);
        if (base == null || !fresh(base.at)) {
            pbx = pbxes.apply(pbxId);
            base = new Base(clock.instant(), pbx.modelOptions(), extensions(pbx));
            bases.put(pbxId, base);
        }
        Result r = new Result();
        r.models = base.models;
        r.extensions = base.extensions;
        if (model == null || model.trim().isEmpty()) {
            return r;
        }
        String canonical = null;
        for (YeastarPhones.ModelOpt m : base.models) {
            if (m.value.equalsIgnoreCase(model.trim())) {
                canonical = m.value;
            }
        }
        if (canonical == null) {
            throw new IllegalArgumentException("This PBX does not list the model " + model.trim() + " for Yealink");
        }
        String key = pbxId + "|" + canonical.toLowerCase(Locale.ROOT);
        ForModel fm = perModel.get(key);
        if (fm == null || !fresh(fm.at)) {
            if (pbx == null) {
                pbx = pbxes.apply(pbxId);
            }
            fm = new ForModel(clock.instant(), pbx.methods(canonical), pbx.templateOptions(canonical));
            perModel.put(key, fm);
        }
        r.model = canonical;
        r.methods = fm.methods;
        r.templates = fm.templates;
        return r;
    }

    private static List<Ext> extensions(YeastarPhones pbx) {
        Map<String, Ext> byNumber = new HashMap<>();
        List<Ext> out = new ArrayList<>();
        for (YeastarReads.Extension e : pbx.extensions()) {
            Ext x = new Ext();
            x.number = e.number;
            x.name = e.name;
            byNumber.put(e.number, x);
            out.add(x);
        }
        for (YeastarPhones.PhoneRec p : pbx.search(null)) {
            Ext x = p.extNumber == null ? null : byNumber.get(p.extNumber);
            if (x != null) {
                x.phones++;
                if (p.model != null) {
                    x.phoneModels.add(p.model);
                }
            }
        }
        return out;
    }
}
