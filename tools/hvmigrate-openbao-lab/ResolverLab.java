// Licensed to the Apache Software Foundation (ASF) under the Apache License, Version 2.0.
// Isolated synthetic lab only. Arguments are endpoints and file paths, never secret values.
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import java.util.UUID;
import org.apache.cloudstack.framework.extensions.credentials.CredentialRef;
import org.apache.cloudstack.framework.extensions.credentials.CredentialRef.Kind;
import org.apache.cloudstack.framework.extensions.credentials.OpenBaoCredentialResolver;
import org.apache.cloudstack.framework.extensions.credentials.OpenBaoCredentialResolver.Failure;
import org.apache.cloudstack.framework.extensions.credentials.ResolvedCredential;

public final class ResolverLab {
    private static CredentialRef ref(String id, Kind kind) { return new CredentialRef(UUID.fromString(id), kind); }
    private static void expect(OpenBaoCredentialResolver resolver, CredentialRef ref, Failure expected) throws Exception {
        try (ResolvedCredential unexpected = resolver.resolve(ref)) { throw new AssertionError("Expected " + expected); }
        catch (OpenBaoCredentialResolver.ResolverException e) { if (e.failure() != expected) throw new AssertionError("Expected " + expected + ", got " + e.failure()); }
    }
    private static void read(OpenBaoCredentialResolver r, CredentialRef ref, String expected) throws Exception {
        try (ResolvedCredential value = r.resolve(ref)) {
            value.useSecret(chars -> { if (!Arrays.equals(chars, expected.toCharArray())) throw new AssertionError("Unexpected synthetic credential"); });
        }
    }
    public static void main(String[] args) throws Exception {
        String source = "11111111-1111-4111-8111-111111111111", target = "33333333-3333-4333-8333-333333333333";
        CredentialRef winrm = ref(source, Kind.WINRM_PASSWORD), smb = ref(source, Kind.SMB_PASSWORD), ssh = ref(target, Kind.SSH_PRIVATE_KEY);
        CredentialRef sibling = ref("22222222-2222-4222-8222-222222222222", Kind.WINRM_PASSWORD);
        Set<CredentialRef> allowed = Set.of(winrm, smb, ssh);
        char[] role = Files.readString(Path.of(args[2])).strip().toCharArray(), sid = Files.readString(Path.of(args[3])).strip().toCharArray();
        try {
            if (args.length == 7 && "oversize".equals(args[6])) {
                try (OpenBaoCredentialResolver r = new OpenBaoCredentialResolver(URI.create(args[0]), Path.of(args[1]), role, sid, allowed)) {
                    expect(r, winrm, Failure.INVALID_RESPONSE);
                }
                System.out.println("PASS actual Java resolver: oversized KV response rejected as INVALID_RESPONSE");
                return;
            }
            for (String suffix : new String[]{"", "/v1"}) {
                try (OpenBaoCredentialResolver r = new OpenBaoCredentialResolver(URI.create(args[0] + suffix), Path.of(args[1]), role, sid, allowed)) {
                    read(r, ref(source, Kind.WINRM_PASSWORD), "SYNTHETIC-LAB-ONLY-not-a-real-password");
                    read(r, smb, "SYNTHETIC-OPTIONAL-SMB"); read(r, ssh, "SYNTHETIC-SSH-PRIVATE-KEY");
                    expect(r, ref(source, Kind.SSH_PRIVATE_KEY), Failure.NOT_FOUND_OR_DENIED);
                }
            }
            // Deliberately permit the synthetic sibling on the client side to test the server policy independently.
            try (OpenBaoCredentialResolver r = new OpenBaoCredentialResolver(URI.create(args[0]), Path.of(args[1]), role, sid, Set.of(sibling, ref(source, Kind.SSH_PRIVATE_KEY)))) {
                expect(r, sibling, Failure.NOT_FOUND_OR_DENIED); expect(r, ref(source, Kind.SSH_PRIVATE_KEY), Failure.NOT_FOUND_OR_DENIED);
            }
            try (OpenBaoCredentialResolver r = new OpenBaoCredentialResolver(URI.create(args[0]), Path.of(args[4]), role, sid, allowed)) {
                expect(r, winrm, Failure.TLS_FAILURE);
            }
            try (OpenBaoCredentialResolver r = new OpenBaoCredentialResolver(URI.create(args[5]), Path.of(args[1]), role, sid, allowed)) {
                expect(r, winrm, Failure.UNAVAILABLE);
            }
            System.out.println("PASS actual Java resolver: AppRole + three typed reads; root and /v1 bases; tuple denial, server ACL, TLS issuer and transport");
        } finally { Arrays.fill(role, '\0'); Arrays.fill(sid, '\0'); }
    }
}
