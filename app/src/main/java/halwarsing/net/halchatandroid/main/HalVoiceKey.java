package halwarsing.net.halchatandroid.main;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

//Ключ группового голосового, как hcVoiceKey.js: HKDF-SHA256(пароль чата, "halvoice-chat-call-v1", "<chatUid>:<id пространства>") → 64 hex
public final class HalVoiceKey {
    private static final String SALT="halvoice-chat-call-v1";
    private static final int KEY_BYTES=32;

    private HalVoiceKey() {}

    /**
     * Ключ кадров голосового пространства (PROTOCOL-CORE.md §1). Ключ не логировать и не хранить дольше сеанса
     *
     * @param password Пароль чата (та же строка, что веб хранит в localStorage[chatUid])
     * @param chatId UID чата
     * @param voiceId Текстовый id голосового или «main-voice»
     * @return 64 hex нижним регистром
     */
    public static String derive(String password,long chatId,String voiceId) throws GeneralSecurityException {
        byte[] okm=hkdf(password.getBytes(StandardCharsets.UTF_8),SALT.getBytes(StandardCharsets.UTF_8),
                (chatId+":"+voiceId).getBytes(StandardCharsets.UTF_8),KEY_BYTES);
        String out=toHex(okm);
        Arrays.fill(okm,(byte)0);
        return out;
    }

    /**
     * HKDF-SHA256 (RFC 5869): extract + expand
     *
     * @param ikm Исходный секрет
     * @param salt Соль (пустая - нули длины хеша)
     * @param info Контекст
     * @param length Длина результата в байтах (до 255*32)
     * @return Ключ
     */
    static byte[] hkdf(byte[] ikm,byte[] salt,byte[] info,int length) throws GeneralSecurityException {
        Mac mac=Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(salt.length==0?new byte[32]:salt,"HmacSHA256"));
        byte[] prk=mac.doFinal(ikm);
        mac.init(new SecretKeySpec(prk,"HmacSHA256"));
        byte[] out=new byte[length];
        byte[] t=new byte[0];
        int pos=0;
        for(int i=1;pos<length;i++) {
            mac.update(t);
            mac.update(info);
            mac.update((byte)i);
            t=mac.doFinal();
            int n=Math.min(t.length,length-pos);
            System.arraycopy(t,0,out,pos,n);
            pos+=n;
        }
        Arrays.fill(prk,(byte)0);
        Arrays.fill(t,(byte)0);
        return out;
    }

    static String toHex(byte[] bytes) {
        StringBuilder out=new StringBuilder(bytes.length*2);
        for(byte b:bytes)out.append(Character.forDigit((b>>4)&0xF,16)).append(Character.forDigit(b&0xF,16));
        return out.toString();
    }
}
