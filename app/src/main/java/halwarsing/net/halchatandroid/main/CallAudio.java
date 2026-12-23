package halwarsing.net.halchatandroid.main;

import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;

/* route - вывод звука звонка
0 - динамик телефона (у уха)
1 - громкая связь
2 - гарнитура: Bluetooth или проводная
*/

//Вывод звука звонка через AudioManager. Режим разговора (MODE_IN_COMMUNICATION) включает LiveKit
public final class CallAudio {
    public static final int ROUTE_EARPIECE=0;
    public static final int ROUTE_SPEAKER=1;
    public static final int ROUTE_HEADSET=2;

    private CallAudio() {}

    private static AudioManager getManager(Context context) {
        return (AudioManager)context.getSystemService(Context.AUDIO_SERVICE);
    }

    private static boolean isHeadset(AudioDeviceInfo d) {
        int t=d.getType();
        return t==AudioDeviceInfo.TYPE_BLUETOOTH_SCO||t==AudioDeviceInfo.TYPE_WIRED_HEADSET
                ||t==AudioDeviceInfo.TYPE_WIRED_HEADPHONES||t==AudioDeviceInfo.TYPE_USB_HEADSET
                ||(Build.VERSION.SDK_INT>=31&&t==AudioDeviceInfo.TYPE_BLE_HEADSET);
    }

    /**
     * Подключённая гарнитура, Bluetooth впереди проводной
     *
     * @param context Контекст
     * @return Устройство или null
     */
    public static AudioDeviceInfo findHeadset(Context context) {
        AudioManager am=getManager(context);
        AudioDeviceInfo wired=null;
        AudioDeviceInfo[] devices=Build.VERSION.SDK_INT>=31
                ?am.getAvailableCommunicationDevices().toArray(new AudioDeviceInfo[0])
                :am.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
        for(AudioDeviceInfo d:devices) {
            if(!isHeadset(d))continue;
            if(isBluetooth(d))return d;
            if(wired==null)wired=d;
        }
        return wired;
    }

    public static boolean isBluetooth(AudioDeviceInfo d) {
        return d.getType()==AudioDeviceInfo.TYPE_BLUETOOTH_SCO||(Build.VERSION.SDK_INT>=31&&d.getType()==AudioDeviceInfo.TYPE_BLE_HEADSET);
    }

    /**
     * Куда сейчас идёт звук
     *
     * @param context Контекст
     * @return ROUTE_EARPIECE, ROUTE_SPEAKER или ROUTE_HEADSET
     */
    @SuppressWarnings("deprecation")
    public static int getRoute(Context context) {
        AudioManager am=getManager(context);
        if(Build.VERSION.SDK_INT>=31) {
            AudioDeviceInfo d=am.getCommunicationDevice();
            if(d==null)return ROUTE_EARPIECE;
            if(d.getType()==AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)return ROUTE_SPEAKER;
            return isHeadset(d)?ROUTE_HEADSET:ROUTE_EARPIECE;
        }
        if(am.isSpeakerphoneOn())return ROUTE_SPEAKER;
        return am.isBluetoothScoOn()||findHeadset(context)!=null?ROUTE_HEADSET:ROUTE_EARPIECE;
    }

    /**
     * Переключает вывод звука
     *
     * @param context Контекст
     * @param route ROUTE_EARPIECE, ROUTE_SPEAKER или ROUTE_HEADSET
     * @return void
     */
    @SuppressWarnings("deprecation")
    public static void setRoute(Context context,int route) {
        AudioManager am=getManager(context);
        AudioDeviceInfo headset=route==ROUTE_HEADSET?findHeadset(context):null;
        if(Build.VERSION.SDK_INT>=31) {
            int type=route==ROUTE_SPEAKER?AudioDeviceInfo.TYPE_BUILTIN_SPEAKER:AudioDeviceInfo.TYPE_BUILTIN_EARPIECE;
            for(AudioDeviceInfo d:am.getAvailableCommunicationDevices()) {
                if(headset!=null?d.getId()==headset.getId():d.getType()==type) {
                    am.setCommunicationDevice(d);
                    return;
                }
            }
            return;
        }
        // До Android 12: проводная гарнитура выбирается сама, когда громкая связь и Bluetooth выключены
        am.setSpeakerphoneOn(route==ROUTE_SPEAKER);
        if(headset!=null&&isBluetooth(headset)) {
            am.startBluetoothSco();
            am.setBluetoothScoOn(true);
        } else if(am.isBluetoothScoOn()) {
            am.setBluetoothScoOn(false);
            am.stopBluetoothSco();
        }
    }
}
