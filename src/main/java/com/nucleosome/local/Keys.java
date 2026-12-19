package com.nucleosome.local;

import java.util.Arrays;
import org.bouncycastle.crypto.generators.Argon2BytesGenerator;
import org.bouncycastle.crypto.params.Argon2Parameters;
import static com.nucleosome.local.Crypto.*;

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
}
