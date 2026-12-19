package com.nucleosome.review;

import java.nio.file.*;
import java.nio.ByteBuffer;
import java.util.*;
import java.security.MessageDigest;
import static com.nucleosome.review.Crypto.*;

final class Recovery {
    // Single-document snapshot, independent key. Restore only as a fresh version.
    record Snapshot(int generation,int version,byte[] wrapped,byte[] encrypted) {
        static Snapshot take(byte[] recovery,int generation,int version,byte[] plain) throws Exception {
            byte[] backupKey=random(32);
            String aad="backup|fixture|"+generation+"|"+version;
            try {
                return new Snapshot(generation,version,seal(recovery,"key|"+aad,backupKey),
                    seal(backupKey,aad,plain));
            } finally { Arrays.fill(backupKey,(byte)0); }
        }
        byte[] restore(byte[] recovery,int active) throws Exception {
            require(active==generation);
            String aad="backup|fixture|"+generation+"|"+version;
            byte[] key=open(recovery,"key|"+aad,wrapped);
            try { return open(key,aad,encrypted); }
            finally { Arrays.fill(key,(byte)0); }
        }
    }
    static final class History {
        private final NavigableMap<Long,Snapshot> automatic=new TreeMap<>();
        private final List<Snapshot> manual=new ArrayList<>();
        void save(Snapshot snapshot,long day,boolean scheduled) {
            if(!scheduled){manual.add(snapshot);return;}
            if(!automatic.isEmpty())require(day>automatic.lastKey());
            automatic.put(day,snapshot);
            if(automatic.size()>30)automatic.pollFirstEntry();
        }
        int automaticCount(){return automatic.size();}
        Snapshot latestManual(){return manual.getLast();}
    }

    // Test-only caller creates a fresh private fixture directory. No user paths via IPC.
    static final class Emergency {
        private byte[] verifier;
        private long issued;
        private boolean reminded;
        private byte[] decrypt(Path file,char[] password) throws Exception {
            try(var in=Files.newInputStream(file,LinkOption.NOFOLLOW_LINKS)){
                byte[] data=in.readNBytes(77);
                require(data.length==76);
                byte[] key=Keys.derive(password,Arrays.copyOf(data,16));
                try { return open(key,"emergency|1",Arrays.copyOfRange(data,16,76)); }
                finally { Arrays.fill(key,(byte)0); }
            } finally { Arrays.fill(password,'\0'); }
        }
        void issue(Path file,char[] password,char[] confirmation,long now,boolean reauthenticated) throws Exception {
            byte[] secret=random(32), salt=random(16);
            try {
                require(verifier==null || reauthenticated);
                byte[] key=Keys.derive(password,salt);
                try {
                    byte[] payload=ByteBuffer.allocate(76).put(salt).put(seal(key,"emergency|1",secret)).array();
                    Files.write(file,payload,StandardOpenOption.CREATE_NEW);
                } finally {Arrays.fill(key,(byte)0);}
                byte[] actual=decrypt(file,confirmation);
                try {
                    require(MessageDigest.isEqual(actual,secret));
                    verifier=sha(secret);
                    issued=now;
                    reminded=false;
                } finally {Arrays.fill(actual,(byte)0);}
            } finally {
                Arrays.fill(secret,(byte)0);
                Arrays.fill(password,'\0');
                Arrays.fill(confirmation,'\0');
            }
        }
        boolean reminder(long now) {
            if(verifier==null || reminded || now-issued<30L*86400)return false;
            reminded=true;
            return true;
        }
        void verify(Path file,char[] password) throws Exception {
            byte[] secret=decrypt(file,password);
            try { require(verifier!=null && MessageDigest.isEqual(verifier,sha(secret))); }
            finally { Arrays.fill(secret,(byte)0); }
        }
    }
}
