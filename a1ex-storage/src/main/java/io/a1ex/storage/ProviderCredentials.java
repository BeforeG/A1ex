package io.a1ex.storage;

import io.a1ex.common.model.ProviderConfig;
import io.a1ex.common.util.Ids;
import io.a1ex.common.util.JsonCodec;
import io.a1ex.storage.repo.ProviderRepository;
import java.util.Map;

/** Only opaque vault references and masked header values belong in provider_configs. */
public final class ProviderCredentials {
    public record Secrets(String apiKey, Map<String, String> headers) {
        @Override
        public String toString() {
            return "Secrets[redacted]";
        }
    }

    private final SecretVault vault;
    private final ProviderRepository providers;

    public ProviderCredentials(SecretVault vault, ProviderRepository providers) {
        this.vault = vault;
        this.providers = providers;
    }

    public synchronized Secrets get(String id) {
        return providers.credentialRef(id)
                .map(ref -> JsonCodec.read(vault.get(ref).orElseThrow(), Secrets.class))
                .orElseGet(() -> new Secrets("", Map.of()));
    }

    public synchronized void save(ProviderConfig masked, Secrets value) {
        var previous = providers.credentialRef(masked.id());
        // A crash can leave an unused encrypted entry, never a committed reference to an unwritten key.
        String next = "provider/" + Ids.next();
        vault.put(next, JsonCodec.write(value));
        try {
            providers.saveWithCredentials(masked, next);
        } catch (RuntimeException failure) {
            vault.remove(next);
            throw failure;
        }
        previous.ifPresent(vault::remove);
    }
}
