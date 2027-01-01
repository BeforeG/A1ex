package io.a1ex.storage;

import com.fasterxml.jackson.core.type.TypeReference;
import io.a1ex.common.error.A1exException;
import io.a1ex.common.error.ErrorCode;
import io.a1ex.common.util.JsonCodec;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.*;
import java.util.function.Function;

import static java.nio.file.StandardOpenOption.*;

/** Serializes read-modify-write across instances and processes. The key file is never replaced. */
public final class SecretVault {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Object LOCK = new Object();
    private static final int IV_SIZE = 12;
    private final DataDirectoryLayout paths;

    public SecretVault(DataDirectoryLayout paths) {
        this.paths = paths;
        access(true, false, entries -> null);
    }

    public Optional<String> get(String name) {
        return access(false, false, entries -> Optional.ofNullable(entries.get(name)));
    }

    public void put(String name, String value) {
        access(false, true, entries -> entries.put(Objects.requireNonNull(name), Objects.requireNonNull(value)));
    }

    public void remove(String name) {
        access(false, true, entries -> entries.remove(name));
    }

    private <T> T access(boolean initialize, boolean write, Function<Map<String, String>, T> action) {
        synchronized (LOCK) {
            try {
                boolean create = initialize && Files.notExists(paths.key()) && Files.notExists(paths.vault());
                if (create) createKeyFile();
                try (var channel = FileChannel.open(paths.key(), READ, WRITE, LinkOption.NOFOLLOW_LINKS);
                     var lock = channel.lock()) {
                    byte[] bytes = new byte[32];
                    if (create) {
                        RANDOM.nextBytes(bytes);
                        var buffer = ByteBuffer.wrap(bytes);
                        while (buffer.hasRemaining()) channel.write(buffer);
                        channel.force(true);
                    } else {
                        if (channel.size() != bytes.length) throw new IOException("Invalid key length");
                        var buffer = ByteBuffer.wrap(bytes);
                        while (buffer.hasRemaining()) {
                            if (channel.read(buffer) < 0) throw new IOException("Incomplete key");
                        }
                    }
                    var key = new SecretKeySpec(bytes, "AES");
                    Arrays.fill(bytes, (byte) 0);
                    Map<String, String> entries = create ? new HashMap<>() : decrypt(key);
                    T result = action.apply(entries);
                    if (create || write) persist(key, entries);
                    return result;
                }
            } catch (IOException | GeneralSecurityException | IllegalArgumentException e) {
                throw new A1exException(ErrorCode.STORAGE_ERROR, "Cannot open or update the encrypted vault", e);
            }
        }
    }

    private void createKeyFile() throws IOException {
        Path key = paths.key();
        if (Files.getFileAttributeView(paths.root(), PosixFileAttributeView.class) != null) {
            Files.createFile(key, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        } else {
            Files.createFile(key);
            var acl = Files.getFileAttributeView(key, AclFileAttributeView.class);
            if (acl != null) {
                var owner = key.getFileSystem().getUserPrincipalLookupService()
                        .lookupPrincipalByName(System.getProperty("user.name"));
                acl.setAcl(List.of(AclEntry.newBuilder().setType(AclEntryType.ALLOW)
                        .setPrincipal(owner).setPermissions(EnumSet.allOf(AclEntryPermission.class)).build()));
            }
        }
    }

    private Map<String, String> decrypt(SecretKeySpec key) throws IOException, GeneralSecurityException {
        byte[] data = Files.readAllBytes(paths.vault());
        if (data.length < IV_SIZE + 16) throw new IOException("Truncated vault");
        var cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(128, data, 0, IV_SIZE));
        byte[] plain = cipher.doFinal(data, IV_SIZE, data.length - IV_SIZE);
        return JsonCodec.read(new String(plain, StandardCharsets.UTF_8), new TypeReference<>() {});
    }

    private void persist(SecretKeySpec key, Map<String, String> entries) throws IOException, GeneralSecurityException {
        byte[] iv = new byte[IV_SIZE];
        RANDOM.nextBytes(iv);
        var cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
        byte[] encrypted = cipher.doFinal(JsonCodec.write(entries).getBytes(StandardCharsets.UTF_8));
        Path tmp = Files.createTempFile(paths.root(), ".vault-", ".tmp");
        try {
            try (var channel = FileChannel.open(tmp, WRITE)) {
                var buffer = ByteBuffer.allocate(iv.length + encrypted.length).put(iv).put(encrypted).flip();
                while (buffer.hasRemaining()) channel.write(buffer);
                channel.force(true);
            }
            Files.move(tmp, paths.vault(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(tmp);
        }
    }
}
