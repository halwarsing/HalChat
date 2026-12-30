package halwarsing.net.halchatandroid.type;

import java.util.List;
import java.util.Map;

public interface HalChatI {
    boolean onNewMessage(HCMessage message);
    void onLoadMessage(HCMessage message);
    void onDeleteMessage(long id);
    void onEditMessage(HCMessage message);
    void onReadMessage(long chatId,long msgId);
    default void onPasswordAvailable(long chatId) {}
    default void onDeleteChat(long chatId) {}
    //Действие 18: имя, аватар, id, тип чата обновлены в БД
    default void onChatChanged(long chatId) {}
    //Действие 23: результаты опроса обновлены в БД
    default void onPollChanged(long chatId,long msgId) {}
    //Действия 7 и 21, ответ viewMessages, getMessages: число просмотров обновлено в БД (msgId => число)
    default void onMessagesViews(long chatId,Map<Long,Integer> views) {}
    //Ответ getMessages: уже сохранённые сообщения со свежими реакциями и числом комментариев (в БД обновлены)
    default void onMessagesReactions(long chatId,List<HCMessage> messages) {}
}
