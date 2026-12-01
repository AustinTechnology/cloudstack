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
package org.apache.cloudstack.cephcapacity;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.GeneralSecurityException;
import java.security.KeyStore;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManagerFactory;

/**
 * Connects to a mgr by IP but verifies its certificate, with full chain and hostname checks, against a configured
 * name (the mgr certificate is issued for a DNS name that does not resolve to the mgrs). The JDK's own CA bundle is
 * loaded explicitly, so the management server's trust-store settings do not change what is trusted.
 */
class NamedHostSslSocketFactory extends SSLSocketFactory {
    private final SSLSocketFactory delegate;
    private final String tlsName;

    NamedHostSslSocketFactory(String tlsName) throws IOException, GeneralSecurityException {
        this.tlsName = tlsName;
        KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
        try (InputStream in = Files.newInputStream(Paths.get(System.getProperty("java.home"), "lib", "security", "cacerts"))) {
            ks.load(in, null);
        }
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(ks);
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(null, tmf.getTrustManagers(), null);
        this.delegate = ctx.getSocketFactory();
    }

    private Socket named(Socket s) {
        SSLSocket ssl = (SSLSocket) s;
        SSLParameters p = ssl.getSSLParameters();
        // With HTTPS identification set on the socket, JSSE checks the certificate against tlsName during the
        // handshake and HttpsURLConnection skips its own URL-host check.
        p.setEndpointIdentificationAlgorithm("HTTPS");
        ssl.setSSLParameters(p);
        return ssl;
    }

    @Override
    public Socket createSocket() {
        // Unconnected plain socket: HttpsURLConnection connects it, then layers TLS via createSocket(Socket, ...).
        return new Socket();
    }

    @Override
    public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws IOException {
        return named(delegate.createSocket(s, tlsName, port, autoClose));
    }

    @Override
    public Socket createSocket(String host, int port) throws IOException {
        Socket plain = new Socket(host, port);
        return createSocket(plain, host, port, true);
    }

    @Override
    public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
        Socket plain = new Socket(host, port, localHost, localPort);
        return createSocket(plain, host, port, true);
    }

    @Override
    public Socket createSocket(InetAddress host, int port) throws IOException {
        Socket plain = new Socket(host, port);
        return createSocket(plain, host.getHostAddress(), port, true);
    }

    @Override
    public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) throws IOException {
        Socket plain = new Socket(address, port, localAddress, localPort);
        return createSocket(plain, address.getHostAddress(), port, true);
    }

    @Override
    public String[] getDefaultCipherSuites() {
        return delegate.getDefaultCipherSuites();
    }

    @Override
    public String[] getSupportedCipherSuites() {
        return delegate.getSupportedCipherSuites();
    }
}
