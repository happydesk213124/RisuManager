package com.termux.app;

import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import javax.crypto.Cipher;

// RUN_COMMAND can include stdout in diagnostic reports. Only return ciphertext.
public final class TokenBridge {
    private static final String CIPHER="RSA/ECB/OAEPWithSHA-256AndMGF1Padding";

    public static void main(String[] args) {
        try {
            String value=ArchiveToken.read(System.getenv("HOME"));
            if(value.isEmpty()){System.out.println("missing");return;}
            PublicKey key=KeyFactory.getInstance("RSA").generatePublic(
                new X509EncodedKeySpec(Base64.decode(args[0],Base64.NO_WRAP)));
            Cipher cipher=Cipher.getInstance(CIPHER);
            cipher.init(Cipher.ENCRYPT_MODE,key);
            System.out.println(Base64.encodeToString(cipher.doFinal(value.getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP));
        }catch(Exception e){System.out.println("error");}
    }

    static KeyPair generate() throws GeneralSecurityException {
        KeyPairGenerator generator=KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        return generator.generateKeyPair();
    }

    static String decrypt(PrivateKey key,String out) throws GeneralSecurityException {
        if(out.equals("missing"))return "";
        Cipher cipher=Cipher.getInstance(CIPHER);
        cipher.init(Cipher.DECRYPT_MODE,key);
        return new String(cipher.doFinal(Base64.decode(out,Base64.NO_WRAP)),StandardCharsets.UTF_8);
    }
}
