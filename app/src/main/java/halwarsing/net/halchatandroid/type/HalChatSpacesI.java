package halwarsing.net.halchatandroid.type;

//Изменения пространств открытого чата. Вызывается не в UI-потоке
public interface HalChatSpacesI {
    //Дерево, непрочитанные или позиция прочитанного изменились (getTree, правка, действие 20, новое сообщение)
    void onSpacesChanged(long chatId);
    //Изменился список «кто в голосовом» (getTree, действия 15/16)
    void onVoiceChanged(long chatId);
}
