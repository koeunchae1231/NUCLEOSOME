package com.nucleosome.review;

import java.util.Arrays;
import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.params.Argon2Parameters;
import static com.nucleosome.review.Crypto.*;

final class Keys {
    static byte[] derive(char[] password,byte[] salt) {
        byte[] out=new byte[32];
        try {
            var generator=new Argon2BytesGenerator();
            generator.init(new Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
                .withSalt(salt).withMemoryAsKB(65536).withIterations(3).withParallelism(1).build());
            generator.generateBytes(password,out);
            return out;
        } finally { Arrays.fill(password,'\0'); }
    }
    record Envelope(int generation,byte[] salt,byte[] password,byte[] recovery) {
        static Envelope wrap(int generation,byte[] root,char[] password,byte[] recovery) throws Exception {
            byte[] salt=random(16), kek=derive(password,salt);
            try {
                return new Envelope(generation,salt,seal(kek,"password|"+generation,root),
                    seal(recovery,"recovery|"+generation,root));
            } finally { Arrays.fill(kek,(byte)0); }
        }
        byte[] unlock(char[] secret) throws Exception {
            byte[] kek=derive(secret,salt);
            try { return open(kek,"password|"+generation,password); }
            finally { Arrays.fill(kek,(byte)0); }
        }
        byte[] recover(byte[] key,int active) throws Exception {
            require(active==generation);
            return open(key,"recovery|"+active,recovery);
        }
    }
}
