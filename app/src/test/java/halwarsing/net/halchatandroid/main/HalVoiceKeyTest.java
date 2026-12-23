package halwarsing.net.halchatandroid.main;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

//HKDF по векторам RFC 5869. Векторы hcVoiceKey.js (пароль, chatUid, id → key) добавить, когда их снимут в браузере
public class HalVoiceKeyTest {
    private static byte[] hex(String s) {
        byte[] out=new byte[s.length()/2];
        for(int i=0;i<out.length;i++)out[i]=(byte)Integer.parseInt(s.substring(i*2,i*2+2),16);
        return out;
    }

    //RFC 5869, Test Case 1
    @Test
    public void rfc5869Case1() throws Exception {
        byte[] okm=HalVoiceKey.hkdf(hex("0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b"),hex("000102030405060708090a0b0c"),hex("f0f1f2f3f4f5f6f7f8f9"),42);
        assertEquals("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865",HalVoiceKey.toHex(okm));
    }

    //RFC 5869, Test Case 3: пустые соль и info
    @Test
    public void rfc5869Case3() throws Exception {
        byte[] okm=HalVoiceKey.hkdf(hex("0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b0b"),new byte[0],new byte[0],42);
        assertEquals("8da4e775a563c18f715f802a063c5a31b8a11f5c5ee1879ec3454e5f3c738d2d9d201395faa4b61a96c8",HalVoiceKey.toHex(okm));
    }

    @Test
    public void keyIs64LowerHex() throws Exception {
        String key=HalVoiceKey.derive("пароль чата",123,"main-voice");
        assertEquals(64,key.length());
        assertEquals(key.toLowerCase(),key);
    }
}
