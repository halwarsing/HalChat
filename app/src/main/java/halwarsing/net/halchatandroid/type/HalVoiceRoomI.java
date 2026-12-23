package halwarsing.net.halchatandroid.type;

//События комнаты LiveKit для Java (HalVoiceRoom.kt), приходят в UI-потоке
public interface HalVoiceRoomI {
    //Подключились к комнате
    void onConnected();
    //Не удалось подключиться
    void onConnectError(String message);
    //Соединение закрыто (не нами), reason - DisconnectReason LiveKit или null
    void onDisconnected(String reason);
    //Связь потеряна, LiveKit переподключается сам
    void onReconnecting();
    void onReconnected();
    void onParticipantConnected(String identity);
    void onParticipantDisconnected(String identity);
    //Data-сообщение, topic может быть null
    void onData(String identity,String topic,byte[] data);
    //Не удалось зашифровать или расшифровать кадры
    void onEncryptionError();
    //Камера своя или собеседника включилась или выключилась
    void onVideoChanged();
    //Кто сейчас говорит (identity, вместе с собой), только групповой голосовой
    default void onSpeakersChanged(java.util.List<String> identities) {}
    //Микрофон по факту после setMicrophoneEnabled (с повторами): true - опубликован и включён
    default void onMicChanged(boolean on) {}
}
