import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import javax.crypto.Cipher;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Creates Shoal private channel files, with only the JDK. Run with: java tools/PrivateRelease.java
 *   keygen   --key-file F
 *   enrol    --name N --package P --manifest-url U --key-file F   (needs ENROL_PASSPHRASE; ENROL_TOKEN is optional)
 *   manifest --package P --version V --apk-url U --apk A --key-file F --out O [--notes-file N] [--sha256 HEX]
 * Keep key files, passphrases and tokens out of Git. Enrolment codes and manifests are encrypted.
 * --sha256 overrides the checksum, for testing that Shoal refuses a mismatch.
 */
public class PrivateRelease {
    private static final String PREFIX = "shoal-enrol-1";
    private static final SecureRandom RANDOM = new SecureRandom();

    public static void main(String[] args) throws Exception {
        if (args.length == 0) throw new IllegalArgumentException("Use keygen, enrol or manifest");
        Map<String, String> options = new HashMap<>();
        for (int i = 1; i + 1 < args.length; i += 2) options.put(args[i], args[i + 1]);
        switch (args[0]) {
            case "keygen" -> keygen(Path.of(need(options, "--key-file")));
            case "enrol" -> enrol(options);
            case "manifest" -> manifest(options);
            default -> throw new IllegalArgumentException("Unknown command " + args[0]);
        }
    }

    private static String need(Map<String, String> options, String name) {
        String value = options.get(name);
        if (value == null) throw new IllegalArgumentException("Missing " + name);
        return value;
    }

    private static void keygen(Path file) throws Exception {
        if (Files.exists(file)) throw new IllegalStateException("Refusing to overwrite " + file);
        byte[] key = new byte[32];
        RANDOM.nextBytes(key);
        Files.createFile(file, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        Files.writeString(file, Base64.getEncoder().encodeToString(key));
    }

    private static String quote(String value) {
        StringBuilder out = new StringBuilder("\"");
        for (char c : value.toCharArray()) {
            if (c == '"' || c == '\\') out.append('\\').append(c);
            else if (c < 0x20) out.append(String.format("\\u%04x", (int) c));
            else out.append(c);
        }
        return out.append('"').toString();
    }

    private static byte[] gcm(byte[] key, byte[] iv, byte[] aad, byte[] plain) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, iv));
        cipher.updateAAD(aad);
        return cipher.doFinal(plain);
    }

    private static void enrol(Map<String, String> options) throws Exception {
        String passphrase = System.getenv("ENROL_PASSPHRASE");
        if (passphrase == null || passphrase.length() < 12) throw new IllegalArgumentException("Set ENROL_PASSPHRASE, with at least 12 characters");
        String token = System.getenv("ENROL_TOKEN");
        String key = Files.readString(Path.of(need(options, "--key-file"))).trim();
        String json = "{\"v\":1,\"name\":" + quote(need(options, "--name")) + ",\"packageName\":" + quote(need(options, "--package"))
            + ",\"manifestUrl\":" + quote(need(options, "--manifest-url")) + ",\"manifestKey\":" + quote(key)
            + (token == null || token.isEmpty() ? "" : ",\"token\":" + quote(token)) + "}";
        byte[] salt = new byte[16];
        byte[] iv = new byte[12];
        RANDOM.nextBytes(salt);
        RANDOM.nextBytes(iv);
        byte[] derived = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            .generateSecret(new PBEKeySpec(passphrase.toCharArray(), salt, 600_000, 256)).getEncoded();
        byte[] sealed = gcm(derived, iv, PREFIX.getBytes(), json.getBytes("UTF-8"));
        Base64.Encoder encode = Base64.getUrlEncoder().withoutPadding();
        System.out.println(PREFIX + "." + encode.encodeToString(salt) + "." + encode.encodeToString(iv) + "." + encode.encodeToString(sealed));
    }

    private static void manifest(Map<String, String> options) throws Exception {
        String packageName = need(options, "--package");
        String sha = options.get("--sha256");
        if (sha == null) sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(Path.of(need(options, "--apk")))));
        String json = "{\"packageName\":" + quote(packageName) + ",\"versionCode\":" + Integer.parseInt(need(options, "--version"))
            + ",\"apkUrl\":" + quote(need(options, "--apk-url")) + ",\"apkSha256\":" + quote(sha)
            + (options.containsKey("--notes-file") ? ",\"notes\":" + quote(Files.readString(Path.of(options.get("--notes-file")))) : "")
            + ",\"published\":" + System.currentTimeMillis() + "}";
        byte[] key = Base64.getDecoder().decode(Files.readString(Path.of(need(options, "--key-file"))).trim());
        byte[] iv = new byte[12];
        RANDOM.nextBytes(iv);
        byte[] magic = "SPM1".getBytes();
        ByteArrayOutputStream aad = new ByteArrayOutputStream();
        aad.write(magic);
        aad.write(packageName.getBytes());
        ByteArrayOutputStream file = new ByteArrayOutputStream();
        file.write(magic);
        file.write(iv);
        file.write(gcm(key, iv, aad.toByteArray(), json.getBytes("UTF-8")));
        Files.write(Path.of(need(options, "--out")), file.toByteArray());
    }
}
