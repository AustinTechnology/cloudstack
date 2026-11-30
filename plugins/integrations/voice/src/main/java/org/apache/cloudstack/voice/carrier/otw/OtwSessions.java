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
package org.apache.cloudstack.voice.carrier.otw;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.inject.Inject;

import org.apache.cloudstack.voice.carrier.VoiceProvider;
import org.apache.cloudstack.voice.core.CallBudget;
import org.apache.cloudstack.voice.core.ProviderStore;
import org.apache.cloudstack.voice.core.VoiceConfig;
import org.apache.cloudstack.voice.spi.VoiceAlerts;
import org.springframework.beans.factory.annotation.Autowired;

import com.cloud.utils.exception.CloudRuntimeException;

/** One {@link OtwSession} per provider (one cookie store, one CSRF value, one budget). A changed credential builds a fresh session. */
public class OtwSessions {
    private static final class Entry {
        final OtwSession session;
        final String fingerprint;

        Entry(OtwSession session, String fingerprint) {
            this.session = session;
            this.fingerprint = fingerprint;
        }
    }

    @Inject
    private ProviderStore providers;
    @Autowired(required = false)
    private VoiceAlerts alerts;

    private final Map<Long, Entry> sessions = new ConcurrentHashMap<>();

    public OtwSession of(long providerId) {
        VoiceProvider p = providers.load(providerId);
        if (p == null) {
            throw new CloudRuntimeException("Voice provider not found");
        }
        return of(p);
    }

    public synchronized OtwSession of(VoiceProvider p) {
        String fp = p.baseUrl + "|" + p.username + "|" + p.password() + "|" + p.accountRef + "|" + p.netsipAccount;
        Entry e = sessions.get(p.id);
        if (e != null && e.fingerprint.equals(fp)) {
            return e.session;
        }
        OtwSession.Config cfg = new OtwSession.Config();
        cfg.username = p.username;
        cfg.password = p.password();
        cfg.accountRef = p.accountRef;
        cfg.netsipAccount = p.netsipAccount;
        cfg.maxLoginsPerHour = () -> {
            Integer v = VoiceConfig.OtwLoginMaxPerHour.value();
            return v == null ? 4 : v;
        };
        final String name = p.name;
        OtwSession.Listener listener = new OtwSession.Listener() {
            @Override
            public void loginLocked(String reason) {
                if (alerts != null) {
                    alerts.raiseOnTransition("otw.login." + p.id, VoiceAlerts.State.FAULT, "Voice: OTW login stopped for provider " + name, reason);
                }
            }

            @Override
            public void loginOk() {
                if (alerts != null) {
                    alerts.raiseOnTransition("otw.login." + p.id, VoiceAlerts.State.OK, "Voice: OTW login for provider " + name, "The OTW login works again.");
                }
            }
        };
        OtwSession s = new OtwSession(cfg, new JdkOtwTransport(p.baseUrl), new CallBudget(() -> {
            Integer v = VoiceConfig.OtwBudgetPerMinute.value();
            return v == null ? 20 : v;
        }), listener, System::currentTimeMillis);
        sessions.put(p.id, new Entry(s, fp));
        return s;
    }

    public void forget(long providerId) {
        sessions.remove(providerId);
    }
}
