import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.HexFormat;
import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

class Probe {
    static final SecureRandom RANDOM = new SecureRandom();
    record Envelope(byte[] nonce, byte[] ciphertext) {}

    static byte[] random(int size) {
        byte[] value = new byte[size];
        RANDOM.nextBytes(value);
        return value;
    }

    static byte[] gcm(int mode, byte[] key, byte[] nonce, String context, byte[] data) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
        cipher.updateAAD(context.getBytes(StandardCharsets.UTF_8));
        return cipher.doFinal(data);
    }

    static Envelope wrap(byte[] key, String context, byte[] data) throws Exception {
        byte[] nonce = random(12);
        return new Envelope(nonce, gcm(Cipher.ENCRYPT_MODE, key, nonce, context, data));
    }

    static byte[] open(byte[] key, String context, Envelope data) throws Exception {
        return gcm(Cipher.DECRYPT_MODE, key, data.nonce(), context, data.ciphertext());
    }

    static void check(String name, boolean valid) {
        if (!valid) throw new AssertionError(name);
        System.out.println(name + " OK");
    }

    static void reject(String name, byte[] key, String context, Envelope data) throws Exception {
        try {
            open(key, context, data);
            throw new AssertionError(name);
        } catch (AEADBadTagException expected) {
            System.out.println(name + " OK");
        }
    }

    public static void main(String[] args) throws Exception {
        byte[] original = random(32), backup = random(32), firstDoc = random(32), secondDoc = random(32);
        byte[] recovery = random(32), newRecovery = random(32), newPasswordKey = random(32);
        byte[] plaintext = "SYNTHETIC DOCUMENT".getBytes(StandardCharsets.UTF_8);
        Envelope document = wrap(firstDoc, "document-1", plaintext);
        byte[] opened = open(firstDoc, "document-1", document);
        check("document round-trip", Arrays.equals(plaintext, opened));
        byte[] damaged = document.ciphertext().clone();
        damaged[damaged.length - 1] ^= 1;
        reject("altered authentication tag", firstDoc, "document-1", new Envelope(document.nonce(), damaged));
        check("independent document keys", !Arrays.equals(firstDoc, secondDoc));
        reject("cross-document key", secondDoc, "document-1", document);
        Envelope wrappedDoc = wrap(original, "document-key-1", firstDoc);
        check("document key hierarchy", Arrays.equals(firstDoc, open(original, "document-key-1", wrappedDoc)));
        Envelope recoveryEnvelope = wrap(recovery, "original-recovery", original);
        byte[] recovered = open(recovery, "original-recovery", recoveryEnvelope);
        Envelope passwordEnvelope = wrap(newPasswordKey, "password-wrap", recovered);
        check("recover and rewrap with replacement password key", Arrays.equals(original, open(newPasswordKey, "password-wrap", passwordEnvelope)));
        Envelope updated = wrap(newRecovery, "original-recovery", recovered);
        check("new recovery key", Arrays.equals(original, open(newRecovery, "original-recovery", updated)));
        reject("old recovery key against current envelope", recovery, "original-recovery", updated);
        check("retained old envelope still opens", Arrays.equals(original, open(recovery, "original-recovery", recoveryEnvelope)));
        Envelope backupEnvelope = wrap(recovery, "backup-recovery", backup);
        check("original recovery key opens separate backup root", Arrays.equals(backup, open(recovery, "backup-recovery", backupEnvelope)));
        check("distinct original and backup roots", !Arrays.equals(original, backup));
        reject("backup root cannot open original document key", backup, "document-key-1", wrappedDoc);
        Arrays.fill(opened, (byte) 0);
        check("owned plaintext buffer overwritten", Arrays.equals(opened, new byte[plaintext.length]));
    }
}
