package halwarsing.net.halchatandroid;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import halwarsing.net.halchatandroid.main.HalVoiceE2EE;
import halwarsing.net.halchatandroid.type.HalVoiceE2EEI;

import static org.junit.Assert.*;

//Проверка HalVoiceE2EE: совпадение с вебом по тест-векторам и pairing двух сторон
@RunWith(AndroidJUnit4.class)
public class HalVoiceE2EETest {
    //{privHex, myPubHex, peerPubHex, key, code} - вывод .team/halvoice-vectors.js из браузера
    private static final String[][] VECTORS={
            {"22af8c7543c670d5ced15f66c9447a293aa25fbdc4c99f454bd8ef04383ed2c6","04d4ea75646c20f7aee1a656da81ba91bb52c70dc2422dc247800a33e3ac8fc2ea827caf51fa12338386562f530362b928ca49f80230dba461f9ced80942c887df","04ffb30c9ae708227b6c3a3695ee46dbf7a2fd541dfdce6844e7684cc992c85bd769690294381b8335b6bec64794b30dd04fab3ba93e29670f1a1e328a7d90865c","8f40f1b5a431f0b8db4651ff93b5e5d2f5a85ff734925b1ef32dbad93e2c7128","8511 9856 9810"},
            {"b0c2a32eb3842ac2533aec5a20c0a2ef5e3ea96fc94a2a488419cc6998f3c63f","04ffb30c9ae708227b6c3a3695ee46dbf7a2fd541dfdce6844e7684cc992c85bd769690294381b8335b6bec64794b30dd04fab3ba93e29670f1a1e328a7d90865c","04d4ea75646c20f7aee1a656da81ba91bb52c70dc2422dc247800a33e3ac8fc2ea827caf51fa12338386562f530362b928ca49f80230dba461f9ced80942c887df","8f40f1b5a431f0b8db4651ff93b5e5d2f5a85ff734925b1ef32dbad93e2c7128","8511 9856 9810"},
            {"807fcd0a5a2b3f6abceeb711de7af42051791985454dedbacb43da00c197498c","04c0a2f03c83b8d4bd8cddeb986c3e69d045d7c2b9c0e56f94d24dc5ccc5f497c3a2b94d1d6015a86da4607ccdd4c38bd743905aa876b41d840b302c1abfa28370","049f0766e60b546eb3dd30ab2472a29a1791c349435b2a6653f3c738b538bcfb904caa9bc02be074cf51b1d6b134447ef86d3175b823fdd8ad029668831f1c2595","3ced7e9fecd9ac482222f9be6250dd3152fef0e5b64d2d96a3b348eea65790a0","7176 9855 2093"},
            {"ecdad8b156fe4ae1fecc312f7904a6a4de4ca0f54984ed19b64514cd6bbe6bf2","049f0766e60b546eb3dd30ab2472a29a1791c349435b2a6653f3c738b538bcfb904caa9bc02be074cf51b1d6b134447ef86d3175b823fdd8ad029668831f1c2595","04c0a2f03c83b8d4bd8cddeb986c3e69d045d7c2b9c0e56f94d24dc5ccc5f497c3a2b94d1d6015a86da4607ccdd4c38bd743905aa876b41d840b302c1abfa28370","3ced7e9fecd9ac482222f9be6250dd3152fef0e5b64d2d96a3b348eea65790a0","7176 9855 2093"},
            {"7454d50a1f6fd9632d099bc55e36fc91671aad4e0f174edddcbbeb0daffad591","048d00460ce90e68d92d3409bf92d9de6b2442fa9bd1e44238220cc43f6b4a42830b9aa25e4abaa4850acc5d44072c1595c697ec8e0ee59ea463fcdc6524ee8597","04ceee486c34cd4f529fca8501629e86e5f02bc287c90db9e26084643538d768150215560e82b5133e7dc9ff7be31e5bddd8a2bdbca86f3389ecc5e47672fcebb2","abc5e4a2145927cd6c2ce70582b39f39d762aadf96477f561f7bd6b30dfbe014","1546 1079 8878"},
            {"e9b1f4810bf11151579636df41a92304fba44133b7193b83e161ba94595c8ea7","04ceee486c34cd4f529fca8501629e86e5f02bc287c90db9e26084643538d768150215560e82b5133e7dc9ff7be31e5bddd8a2bdbca86f3389ecc5e47672fcebb2","048d00460ce90e68d92d3409bf92d9de6b2442fa9bd1e44238220cc43f6b4a42830b9aa25e4abaa4850acc5d44072c1595c697ec8e0ee59ea463fcdc6524ee8597","abc5e4a2145927cd6c2ce70582b39f39d762aadf96477f561f7bd6b30dfbe014","1546 1079 8878"},
            {"3a77aa6770934b5bcec65f8ca67ecdec5a1354d796959b8b52a39ae79ff620ac","04fd68cab83efd5d74ec97c2452eee9aa3e8b79227e38637fc36c8d0af9c93a6fe7765049f1b4e1c9d0e08584e184b2e3d40768818da576b00c88ced46f5342b31","04d3904ec2c07f80f3f43bb11f74658f3933e60684859da7a04c1c079767c632a9717871ea582a235bd2202ea562e2aca22fb2da919c1955222d4705510b2035b1","574b705773b83f3b8ed5792bbf748472bab038fe12133cc83373e81283ef02ea","6982 4770 9757"},
            {"b1ed53390299f6fceba1b43700c1baab0f83e16665e887c94c86f4ad99658a7e","04d3904ec2c07f80f3f43bb11f74658f3933e60684859da7a04c1c079767c632a9717871ea582a235bd2202ea562e2aca22fb2da919c1955222d4705510b2035b1","04fd68cab83efd5d74ec97c2452eee9aa3e8b79227e38637fc36c8d0af9c93a6fe7765049f1b4e1c9d0e08584e184b2e3d40768818da576b00c88ced46f5342b31","574b705773b83f3b8ed5792bbf748472bab038fe12133cc83373e81283ef02ea","6982 4770 9757"},
    };

    @Test
    public void vectorsMatchWeb() {
        assertTrue("Нет тест-векторов: вставить вывод .team/halvoice-vectors.js",VECTORS.length>0);
        for(String[] v:VECTORS) {
            String[] out=HalVoiceE2EE.deriveCallSecrets(v[0],v[1],v[2]);
            assertNotNull(out);
            assertEquals(v[3],out[0]);
            assertEquals(v[4],out[1]);
        }
    }

    @Test
    public void badKeysGiveNull() {
        String pub="04"+repeat("00",64);
        assertNull(HalVoiceE2EE.deriveCallSecrets("zz","",""));
        //Точка не на кривой
        assertNull(HalVoiceE2EE.deriveCallSecrets(repeat("01",32),pub,pub));
    }

    //String.repeat только с API 33
    private static String repeat(String s,int n) {
        StringBuilder b=new StringBuilder();
        for(int i=0;i<n;i++)b.append(s);
        return b.toString();
    }

    @Test
    public void twoSidesAgree() throws Exception {
        final String[][] res=new String[2][];
        final CountDownLatch done=new CountDownLatch(2);
        final HalVoiceE2EE[] side=new HalVoiceE2EE[2];
        for(int i=0;i<2;i++) {
            final int me=i;
            side[i]=new HalVoiceE2EE(new HalVoiceE2EEI() {
                @Override
                public void send(JSONObject msg) {
                    side[1-me].receive(msg.toString());
                }

                @Override
                public void onReady(String key,String code) {
                    res[me]=new String[]{key,code};
                    done.countDown();
                }
            });
        }
        side[0].start();
        side[1].start();
        assertTrue("Ключ не согласован за 10 с",done.await(10,TimeUnit.SECONDS));
        side[0].stop();
        side[1].stop();
        assertEquals(64,res[0][0].length());
        assertTrue(res[0][1].matches("\\d{4} \\d{4} \\d{4}"));
        assertEquals(res[0][0],res[1][0]);
        assertEquals(res[0][1],res[1][1]);
    }
}
