package halwarsing.net.halchatandroid.type;

import org.json.JSONObject;

//Колбэки HalVoiceE2EE, приходят в потоке pairing (не в UI)
public interface HalVoiceE2EEI {
    //Отправить собеседнику: data-сообщение LiveKit, topic HalVoiceE2EE.TOPIC, reliable, только ему
    void send(JSONObject msg);
    //Новый общий ключ (64 hex для keyProvider) и код для сверки "xxxx xxxx xxxx"
    void onReady(String key,String code);
}
