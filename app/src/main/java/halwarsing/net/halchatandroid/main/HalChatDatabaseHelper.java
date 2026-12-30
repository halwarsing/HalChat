package halwarsing.net.halchatandroid.main;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.os.Build;
import android.util.Log;

//Инициализация sql баз данных, создание новых и обновление старых
public class HalChatDatabaseHelper extends SQLiteOpenHelper {
    private static final String DATABASE_NAME = "halchat.db";
    private static final int DATABASE_VERSION = 28;
    private static final String TAG = "HCDBC";
    SQLiteDatabase db;
    String[] UIDNames=new String[]{"msg","chats","chatUsers","chatActions","actions"};

    public HalChatDatabaseHelper(Context context) {
        super(context,DATABASE_NAME,null,DATABASE_VERSION);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        this.db=db;
        Log.d(TAG,"Create Database");
        Log.e(TAG,"OnCreate DB");
        try {
            String createSessionsTable = "CREATE TABLE `sessions` ( `uid` INTEGER primary key AUTOINCREMENT , `id` VARCHAR(100) NOT NULL , `fromId` BIGINT(21) NOT NULL , `selected` TINYINT(1) NOT NULL DEFAULT '1')";
            db.execSQL(createSessionsTable);
            String createFilesTable = "CREATE TABLE `files` ( " +
                    "`uid` INTEGER primary key AUTOINCREMENT," +
                    "`id` VARCHAR(100) NOT NULL ," +
                    "`path` TEXT NOT NULL," +
                    "`name` TEXT NOT NULL," +
                    "`fromId` BIGINT(21) NOT NULL," +
                    "`updated` BIGINT(21) NOT NULL," +
                    "`isFolder` TINYINT(1) NOT NULL DEFAULT '0'," +
                    "`mimeType` VARCHAR(150) NOT NULL DEFAULT '',"+
                    "`fileType` VARCHAR(20) NOT NULL DEFAULT '',"+
                    "`imageData` TEXT DEFAULT NULL"+
                    ")";
            db.execSQL(createFilesTable);
            String createUsersTable="CREATE TABLE `users` (`uid` INTEGER primary key AUTOINCREMENT, `id` BIGINT(21) NOT NULL," +
                    " `nickname` VARCHAR(50) NOT NULL, `icon` VARCHAR(100) NOT NULL, `isBot` TYNYINT(1) NOT NULL DEFAULT '0')";
            db.execSQL(createUsersTable);
            String createGroupChatsUsersTable = "CREATE TABLE `groupChatsUsers` ( `uid` INTEGER primary key AUTOINCREMENT, `id` BIGINT(21) NOT NULL," +
                    " `chatId` BIGINT(21) NOT NULL ," +
                    " `toId` BIGINT(21) NOT NULL , `permissions` TYNYINT NOT NULL, `isJoin` TINYINT(1) NOT NULL)";
            db.execSQL(createGroupChatsUsersTable);
            String createChatsTable = "CREATE TABLE `groupChats` (" +
                    "  `uid` INTEGER primary key AUTOINCREMENT," +
                    "  `chatUID` bigint(21) NOT NULL,"+
                    "  `id` varchar(50) NOT NULL," +
                    "  `name` varchar(100) NOT NULL," +
                    "  `icon` varchar(100) NOT NULL," +
                    "  `fromMe` tinyint(1) NOT NULL DEFAULT '0'," +
                    "  `created` bigint(21) NOT NULL," +
                    "  `publicType` tinyint NOT NULL DEFAULT '0'," +
                    "  `isAllowMessages` tinyint(1) NOT NULL DEFAULT '1'," +
                    "  `isDelete` tinyint(1) NOT NULL DEFAULT '0'," +
                    "  `chatType` tinyint NOT NULL DEFAULT '0'," +
                    "  `isAllowComments` tinyint(1) NOT NULL DEFAULT '1'," +
                    "  `password` varchar(100) NOT NULL DEFAULT '-1',"+
                    "  `lastMsgId` bigint(21) NOT NULL DEFAULT '-1',"+
                    "  `isEnd` tinyint(1) NOT NULL DEFAULT '0',"+
                    "  `description` text NOT NULL DEFAULT ''"+
                    ")";
            db.execSQL(createChatsTable);
            String createMessagesTable = "CREATE TABLE `groupChatsMessages` (" +
                    "  `uid` INTEGER primary key AUTOINCREMENT," +
                    "  `msgId` bigint(21) NOT NULL,"+
                    "  `chatId` bigint(21) NOT NULL," +
                    "  `fromId` bigint(21) NOT NULL," +
                    "  `message` text NOT NULL," +
                    "  `encryptId` binary(8) NOT NULL," +
                    "  `attachments` text NOT NULL," +
                    "  `time` bigint(21) NOT NULL," +
                    "  `isDelete` tinyint(1) NOT NULL DEFAULT '0'," +
                    "  `answerMsg` bigint(21) NOT NULL DEFAULT '-1'," +
                    "  `commentMsg` bigint(21) NOT NULL DEFAULT '-1'," +
                    "  `type` smallint NOT NULL DEFAULT '0'," +
                    "  `soundMsg` varchar(100) NOT NULL DEFAULT '-1'," +
                    "  `dataBot` TEXT DEFAULT NULL," +
                    "  `recordMic` varchar(100) NOT NULL DEFAULT '-1'," +
                    "  `isSended` tinyint(1) NOT NULL DEFAULT '1',"+
                    "  `isReceived` tinyint(1) NOT NULL DEFAULT '0',"+
                    "  `isHalEnc` tinyint(1) NOT NULL DEFAULT '1',"+
                    "  `data` TEXT DEFAULT NULL,"+
                    "  `shareId` bigint(21) NOT NULL DEFAULT '0',"+
                    "  `pixelId` bigint(21) NOT NULL DEFAULT '0',"+
                    "  `isPinned` tinyint(1) NOT NULL DEFAULT '0',"+
                    "  `v` int(12) NOT NULL DEFAULT '0'"+
                    ")";
            db.execSQL(createMessagesTable);

            String createUIDsTable="CREATE TABLE `HCUID` (`uid` INTEGER primary key AUTOINCREMENT, `name` varchar(20) NOT NULL, `value` bigint(21) NOT NULL)";
            db.execSQL(createUIDsTable);

            createSendMessages(db);

            addAppSettings(db);

            //UIDs
            String name;
            for (long i=0;i<UIDNames.length;i++) {
                name=UIDNames[(int) i];
                addLastUid(i+1,name);
            }

            addRequestsPasswordDB(db);

            //Create IDX
            createIDX(db);
            createPerformanceIndexes(db);

            //Emoji & Pixels
            createEmojiNPixels(db);

            //Polls
            addPollVotes(db);
            addSelectedPollVariant(db);

            //Message reactions
            addMessageReactions(db);

            //Mime Data Update
            updateMimeData(db);

            //HC Plugins Update
            createStorageHCPlugins(db);

            //HC AI Update
            createCacheAI(db);
            createHCPlugins(db);

            //HD File Size Update
            addSizeHD(db);

            //Chat list: unread, AI
            addChatListData(db);

            //Spaces
            addSpaces(db);

            //Message views
            addMessageViews(db);

            //History gaps
            addMessageGaps(db);

            //Drafts
            addDrafts(db);

            //Post comments
            addCountComments(db);

            Log.d(TAG,"Database tables created");
        } catch (Exception e) {
            Log.e(TAG,"Error creating",e);
        }
    }

    @Override
    public void onConfigure(SQLiteDatabase db) {
        super.onConfigure(db);

        db.enableWriteAheadLogging();
    }

    private void addAppSettings(SQLiteDatabase rdb) {
        //App settings
        String appSettingsTable="CREATE TABLE `SettingsApp` (" +
                "   `uid` INTEGER primary key AUTOINCREMENT,"+
                "   `fromId` bigint(21) NOT NULL,"+
                "   `key` VARCHAR(50) NOT NULL,"+
                "   `value` text NOT NULL,"+
                "   `isDelete` tinyint(1) NOT NULL DEFAULT '0'"+
                ")";
        rdb.execSQL(appSettingsTable);
    }


    private void addLastUid(long uid,String name) {
        db.execSQL("INSERT INTO `HCUID` (`uid`, `name`, `value`) VALUES (?, ?, -1)",new String[]{String.valueOf(uid),name});
    }

    //Необходимо для хранения приватных ключей сквозного шифрования для запроса пароля от чата
    private void addRequestsPasswordDB(SQLiteDatabase rdb) {
        String createRP="CREATE TABLE IF NOT EXISTS `requestsPassword` (`uid` INTEGER primary key AUTOINCREMENT, `chatId` bigint(21) NOT NULL, `psw` TEXT NOT NULL)";
        rdb.execSQL(createRP);
    }

    private void addEndChat(SQLiteDatabase rdb) {
        String addColumn="ALTER TABLE `groupChats` ADD `isEnd` TINYINT(1) NOT NULL DEFAULT '0'";
        rdb.execSQL(addColumn);
    }

    private void addNewMessageV2(SQLiteDatabase rdb) {
        rdb.execSQL("ALTER TABLE `groupChatsMessages` ADD COLUMN `data` TEXT DEFAULT NULL;");
        rdb.execSQL("ALTER TABLE `groupChatsMessages` ADD COLUMN `shareId` INTEGER NOT NULL DEFAULT '0';");
        rdb.execSQL("ALTER TABLE `groupChatsMessages` ADD COLUMN `pixelId` INTEGER NOT NULL DEFAULT '0';");
        rdb.execSQL("ALTER TABLE `groupChatsMessages` ADD COLUMN `isPinned` INTEGER NOT NULL DEFAULT '0';");
        rdb.execSQL("ALTER TABLE `groupChatsMessages` ADD COLUMN `v` INTEGER NOT NULL DEFAULT '0';");
    }

    private void createIDX(SQLiteDatabase rdb) {
        rdb.execSQL("CREATE INDEX IF NOT EXISTS idx_groupChats_isDelete ON groupChats(isDelete);");
        rdb.execSQL("CREATE INDEX IF NOT EXISTS idx_messages_chatId_isDelete ON groupChatsMessages(chatId, isDelete, msgId);");

        // 1. Для поиска чата по его ID
        rdb.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_groupChats_chatUID ON groupChats(chatUID);");

        // 2. Для поиска конкретного сообщения
        rdb.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS idx_groupChatsMessages_msgId ON groupChatsMessages(msgId);");

        // 3. Для проверки приватных чатов
        rdb.execSQL("CREATE INDEX IF NOT EXISTS idx_groupChatsUsers_toId ON groupChatsUsers(toId);");

        // 4. Оптимизация для загрузки комментов
        rdb.execSQL("CREATE INDEX IF NOT EXISTS idx_groupChatsMessages_comments ON groupChatsMessages(chatId, commentMsg, isDelete);");
    }

    private void createPerformanceIndexes(SQLiteDatabase rdb) {
        rdb.execSQL("CREATE INDEX IF NOT EXISTS idx_files_id ON files(id);");
        rdb.execSQL("CREATE INDEX IF NOT EXISTS idx_files_updated ON files(updated);");
        rdb.execSQL("CREATE INDEX IF NOT EXISTS idx_users_id ON users(id);");
        rdb.execSQL("CREATE INDEX IF NOT EXISTS idx_groupChatsUsers_id ON groupChatsUsers(id);");
        rdb.execSQL("CREATE INDEX IF NOT EXISTS idx_groupChatsUsers_chat_to ON groupChatsUsers(chatId, toId);");
        rdb.execSQL("CREATE INDEX IF NOT EXISTS idx_settings_from_key_active ON SettingsApp(fromId, `key`, isDelete);");
        rdb.execSQL("CREATE INDEX IF NOT EXISTS idx_requestsPassword_chatId ON requestsPassword(chatId);");
        rdb.execSQL("CREATE INDEX IF NOT EXISTS idx_messages_comments_order ON groupChatsMessages(chatId, commentMsg, isDelete, msgId);");
        rdb.execSQL("CREATE INDEX IF NOT EXISTS idx_messages_pinned_order ON groupChatsMessages(chatId, isPinned, isDelete, msgId);");
    }

    private void createEmojiNPixels(SQLiteDatabase rdb) {
        //emoji
        rdb.execSQL("CREATE TABLE IF NOT EXISTS `emoji` (" +
                "`uid` INTEGER primary key AUTOINCREMENT," +
                "`emojiId` INTEGER NOT NULL,"+
                "`fromPack` INTEGER NOT NULL,"+
                "`image` VARCHAR(100) NOT NULL,"+
                "`image64` VARCHAR(100) NOT NULL,"+
                "`value` VARCHAR(4) NOT NULL,"+
                "UNIQUE(emojiId,fromPack)"+
                ")");

        rdb.execSQL("CREATE TABLE IF NOT EXISTS `emoji_packs` ("+
                "`uid` INTEGER primary key AUTOINCREMENT,"+
                "`packId` INTEGER NOT NULL,"+
                "`icon` VARCHAR(100) NOT NULL,"+
                "`name` VARCHAR(64) NOT NULL,"+
                "UNIQUE(packId)"+
                ")");

        //pixels
        rdb.execSQL("CREATE TABLE IF NOT EXISTS `pixels` (" +
                "`uid` INTEGER primary key AUTOINCREMENT," +
                "`pixelId` INTEGER NOT NULL,"+
                "`fromPack` INTEGER NOT NULL,"+
                "`image` VARCHAR(100) NOT NULL,"+
                "`value` VARCHAR(4) NOT NULL,"+
                "UNIQUE(pixelId,fromPack)"+
                ")");

        rdb.execSQL("CREATE TABLE IF NOT EXISTS `pixels_packs` ("+
                "`uid` INTEGER primary key AUTOINCREMENT,"+
                "`packId` INTEGER NOT NULL,"+
                "`icon` VARCHAR(100) NOT NULL,"+
                "`name` VARCHAR(64) NOT NULL,"+
                "UNIQUE(packId)"+
                ")");
    }

    private void createSendMessages(SQLiteDatabase rdb) {
        rdb.execSQL("CREATE TABLE IF NOT EXISTS `sendMessages` (" +
                "`uid` INTEGER primary key AUTOINCREMENT,"+
                "`chatId` INTEGER NOT NULL,"+
                "`fromId` INTEGER NOT NULL,"+
                "`answerMsg` INTEGER NOT NULL,"+
                "`commentMsg` INTEGER NOT NULL,"+
                "`message` text NOT NULL,"+
                "`soundMsg` VARCHAR(100) NOT NULL,"+
                "`dataBot` TEXT NOT NULL,"+
                "`recordMic` VARCHAR(100) NOT NULL,"+
                "`encryptId` binary(8) NOT NULL,"+
                "`type` SMALLINT NOT NULL,"+
                "`data` TEXT DEFAULT NULL,"+
                "`shareId` INTEGER NOT NULL,"+
                "`pixelId` INTEGER NOT NULL,"+
                "`v` int(12) NOT NULL"+
                ")");
    }

    private void addDescriptionColumnChat(SQLiteDatabase rdb) {
        rdb.execSQL("ALTER TABLE `groupChats` ADD COLUMN `description` TEXT NOT NULL DEFAULT '';");
    }

    private void addMetadataHD(SQLiteDatabase rdb) {
        rdb.execSQL("ALTER TABLE `files` ADD COLUMN `mimeType` VARCHAR(150) NOT NULL DEFAULT '';");
        rdb.execSQL("ALTER TABLE `files` ADD COLUMN `fileType` VARCHAR(20) NOT NULL DEFAULT '';");
        rdb.execSQL("ALTER TABLE `files` ADD COLUMN `imageData` TEXT DEFAULT NULL;");
    }

    private void addPollVotes(SQLiteDatabase rdb) {
        rdb.execSQL("CREATE TABLE IF NOT EXISTS `groupChatsPollVotes` (" +
                "`uid` INTEGER primary key AUTOINCREMENT,"+
                "`chatId` INTEGER NOT NULL,"+
                "`msgId` INTEGER NOT NULL,"+
                "`variant` INTEGER NOT NULL,"+
                "`votes` INTEGER NOT NULL DEFAULT '0'"+
                ")");
        rdb.execSQL("CREATE INDEX IF NOT EXISTS idx_groupChatsPollVotes ON groupChatsPollVotes(chatId, msgId, variant);");
        rdb.execSQL("CREATE INDEX IF NOT EXISTS idx_groupChatsPollVotes_groupMsg ON groupChatsPollVotes(chatId, msgId);");
        rdb.execSQL("CREATE INDEX IF NOT EXISTS idx_groupChatsMessages_type ON groupChatsMessages(chatId, type, isDelete);");
    }

    private void addSelectedPollVariant(SQLiteDatabase rdb) {
        rdb.execSQL("CREATE TABLE IF NOT EXISTS `groupChatsPollSelectedVariant` (" +
                "`uid` INTEGER primary key AUTOINCREMENT,"+
                "`fromId` INTEGER NOT NULL,"+
                "`chatId` INTEGER NOT NULL,"+
                "`msgId` INTEGER NOT NULL,"+
                "`variant` INTEGER NOT NULL DEFAULT '-1',"+
                "UNIQUE(fromId, chatId, msgId)"+
                ")");
        rdb.execSQL("CREATE INDEX IF NOT EXISTS idx_groupChatsPollSelectedVariant " +
                "ON groupChatsPollSelectedVariant(fromId, chatId, msgId);");
    }

    private void addMessageReactions(SQLiteDatabase rdb) {
        rdb.execSQL("CREATE TABLE IF NOT EXISTS `groupChatsMessagesReactions` (" +
                "`uid` INTEGER primary key AUTOINCREMENT," +
                "`chatId` INTEGER NOT NULL," +
                "`msgId` INTEGER NOT NULL," +
                "`emojiId` INTEGER NOT NULL," +
                "`reactionCount` INTEGER NOT NULL DEFAULT '0'," +
                "UNIQUE(chatId, msgId, emojiId)" +
                ")");
        rdb.execSQL("CREATE INDEX IF NOT EXISTS idx_groupChatsMessagesReactions_message " +
                "ON groupChatsMessagesReactions(chatId, msgId, reactionCount DESC, emojiId ASC);");

        rdb.execSQL("CREATE TABLE IF NOT EXISTS `groupChatsMessagesSelectedReaction` (" +
                "`uid` INTEGER primary key AUTOINCREMENT," +
                "`fromId` INTEGER NOT NULL," +
                "`chatId` INTEGER NOT NULL," +
                "`msgId` INTEGER NOT NULL," +
                "`emojiId` INTEGER NOT NULL," +
                "UNIQUE(fromId, chatId, msgId)" +
                ")");
        rdb.execSQL("CREATE INDEX IF NOT EXISTS idx_groupChatsMessagesSelectedReaction_message " +
                "ON groupChatsMessagesSelectedReaction(fromId, chatId, msgId);");
    }

    //Размер файла из getInfo (байты), -1 - неизвестен
    private void addSizeHD(SQLiteDatabase rdb) {
        rdb.execSQL("ALTER TABLE `files` ADD COLUMN `size` BIGINT(21) NOT NULL DEFAULT -1;");
    }

    /* Список чатов: lastSeen - msgId последнего показанного сообщения (счётчик непрочитанных), isAI - чат с ИИ (из getListChats)
    notifyMode - уведомления чата
    0 - обычные
    1 - без звука
    2 - выключены
    */
    private void addChatListData(SQLiteDatabase rdb) {
        rdb.execSQL("ALTER TABLE `groupChats` ADD COLUMN `lastSeen` BIGINT(21) NOT NULL DEFAULT 0;");
        rdb.execSQL("ALTER TABLE `groupChats` ADD COLUMN `isAI` TINYINT(1) NOT NULL DEFAULT 0;");
        rdb.execSQL("ALTER TABLE `groupChats` ADD COLUMN `notifyMode` TINYINT NOT NULL DEFAULT 0;");
        //Уже скачанное считаем прочитанным, иначе после обновления у старых чатов огромные счётчики
        rdb.execSQL("UPDATE `groupChats` SET `lastSeen`=(SELECT IFNULL(MAX(`msgId`),0) FROM `groupChatsMessages` WHERE `chatId`=`groupChats`.`chatUID`);");
    }

    /* Пространства чата. fromSpace - uid пространства, 0 - основной чат
    spaces - кэш дерева hcspace.getTree для офлайна, sortOrder - порядок показа
    type
    0 - текстовое
    1 - голосовое
    space_read - по каждому пространству (0 - основной чат): lastReaded - uid последнего прочитанного сообщения, unread - непрочитанные из getTree,
    notifyMode - уведомления пространства (резерв, пока не используется), коды как у groupChats.notifyMode
    0 - обычные
    1 - без звука
    2 - выключены
    sendMessages.status
    0 - в очереди
    1 - не отправлено: пространство удалено или стало голосовым (ошибка 3 по spaceId), не повторяется
    */
    private void addSpaces(SQLiteDatabase rdb) {
        addColumnIfMissing(rdb,"groupChatsMessages","fromSpace","BIGINT(21) NOT NULL DEFAULT 0");
        addColumnIfMissing(rdb,"sendMessages","fromSpace","BIGINT(21) NOT NULL DEFAULT 0");
        addColumnIfMissing(rdb,"sendMessages","status","TINYINT NOT NULL DEFAULT 0");
        rdb.execSQL("CREATE INDEX IF NOT EXISTS idx_messages_space_order ON groupChatsMessages(chatId, fromSpace, commentMsg, isDelete, msgId);");
        rdb.execSQL("CREATE TABLE IF NOT EXISTS `spaces` (" +
                "`uid` INTEGER primary key AUTOINCREMENT," +
                "`chatId` BIGINT(21) NOT NULL," +
                "`spaceUid` BIGINT(21) NOT NULL," +
                "`id` VARCHAR(32) NOT NULL," +
                "`subId` BIGINT(21) NOT NULL DEFAULT 0," +
                "`type` TINYINT NOT NULL DEFAULT 0," +
                "`name` VARCHAR(100) NOT NULL," +
                "`sortOrder` INTEGER NOT NULL DEFAULT 0," +
                "UNIQUE(chatId, spaceUid)" +
                ")");
        rdb.execSQL("CREATE TABLE IF NOT EXISTS `space_read` (" +
                "`uid` INTEGER primary key AUTOINCREMENT," +
                "`chatId` BIGINT(21) NOT NULL," +
                "`spaceUid` BIGINT(21) NOT NULL," +
                "`lastReaded` BIGINT(21) NOT NULL DEFAULT 0," +
                "`unread` INTEGER NOT NULL DEFAULT 0," +
                "`notifyMode` TINYINT NOT NULL DEFAULT 0," +
                "UNIQUE(chatId, spaceUid)" +
                ")");
        addColumnIfMissing(rdb,"space_read","notifyMode","TINYINT NOT NULL DEFAULT 0");
    }

    //views - число просмотров сообщения (getMessages.views, действие 21)
    private void addMessageViews(SQLiteDatabase rdb) {
        addColumnIfMissing(rdb,"groupChatsMessages","views","INTEGER NOT NULL DEFAULT 0");
    }

    //countComments - число комментариев под постом (getMessages.countComments), -1 - сервер ещё не присылал
    private void addCountComments(SQLiteDatabase rdb) {
        addColumnIfMissing(rdb,"groupChatsMessages","countComments","INTEGER NOT NULL DEFAULT -1");
    }

    /**
     * Сбрасывает views=1: единицу ставило и действие 7 без просмотра. Настоящие числа вернёт getMessages при открытии чата
     *
     * @param rdb База
     * @return void
     */
    private void resetPhantomViews(SQLiteDatabase rdb) {
        rdb.execSQL("UPDATE `groupChatsMessages` SET `views`=0 WHERE `views`=1;");
    }

    /* messageGaps - дыры в истории места (HalChatHistory): на сервере есть сообщения с uid в (afterId, beforeId), на устройстве их нет.
    afterId - сохранённое сообщение ниже дыры, beforeId - сохранённое выше. Место: chatId + fromSpace + commentMsg (-1 - лента)
    */
    private void addMessageGaps(SQLiteDatabase rdb) {
        rdb.execSQL("CREATE TABLE IF NOT EXISTS `messageGaps` (" +
                "`uid` INTEGER primary key AUTOINCREMENT," +
                "`chatId` BIGINT(21) NOT NULL," +
                "`fromSpace` BIGINT(21) NOT NULL DEFAULT 0," +
                "`commentMsg` BIGINT(21) NOT NULL DEFAULT -1," +
                "`afterId` BIGINT(21) NOT NULL," +
                "`beforeId` BIGINT(21) NOT NULL" +
                ")");
        rdb.execSQL("CREATE INDEX IF NOT EXISTS idx_messageGaps_place ON messageGaps(chatId, fromSpace, commentMsg, beforeId);");
    }

    //drafts - черновики (HalChatDrafts), один на место: chatId + fromSpace + commentMsg (-1 - лента). text зашифрован, answerMsg - ответ на сообщение (-1 - нет)
    private void addDrafts(SQLiteDatabase rdb) {
        rdb.execSQL("CREATE TABLE IF NOT EXISTS `drafts` (" +
                "`uid` INTEGER primary key AUTOINCREMENT," +
                "`chatId` BIGINT(21) NOT NULL," +
                "`fromSpace` BIGINT(21) NOT NULL DEFAULT 0," +
                "`commentMsg` BIGINT(21) NOT NULL DEFAULT -1," +
                "`text` TEXT NOT NULL," +
                "`answerMsg` BIGINT(21) NOT NULL DEFAULT -1," +
                "UNIQUE(chatId, fromSpace, commentMsg)" +
                ")");
    }

    /**
     * Добавляет столбец, если его ещё нет (миграцию можно запускать повторно)
     *
     * @param rdb База
     * @param table Таблица
     * @param column Столбец
     * @param def Тип и значение по умолчанию
     * @return void
     */
    private static void addColumnIfMissing(SQLiteDatabase rdb,String table,String column,String def) {
        boolean exists=false;
        Cursor cur=rdb.rawQuery("PRAGMA table_info(`"+table+"`)",null);
        while(cur.moveToNext())if(column.equals(cur.getString(cur.getColumnIndexOrThrow("name"))))exists=true;
        cur.close();
        if(!exists)rdb.execSQL("ALTER TABLE `"+table+"` ADD COLUMN `"+column+"` "+def+";");
    }

    private void updateMimeData(SQLiteDatabase rdb) {
        rdb.execSQL("ALTER TABLE `files` RENAME COLUMN `imageData` TO `mimeData`;");
    }

    /* Хранилище для HalChatPlugins */
    private void createStorageHCPlugins(SQLiteDatabase rdb) {
        rdb.execSQL("CREATE TABLE IF NOT EXISTS `storagePlugins` "+
                "(`uid` INTEGER primary key AUTOINCREMENT,"+
                "`pluginId` INTEGER NOT NULL,"+
                "`key` VARCHAR(120) NOT NULL,"+
                "`value` TEXT NOT NULL"+
                ")");
        rdb.execSQL("CREATE INDEX IF NOT EXISTS idx_storagePlugins_plugin ON storagePlugins(`pluginId`,`key`)");
    }

    /* Кэш файлов ИИ для быстрого доступа к ним после скачивания и возможность обновления */
    private void createCacheAI(SQLiteDatabase rdb) {
        rdb.execSQL("CREATE TABLE IF NOT EXISTS `cacheAI` "+
                "(`uid` INTEGER primary key AUTOINCREMENT,"+
                "`aiModel` INTEGER NOT NULL,"+
                "`version` INTEGER NOT NULL,"+
                "`file` VARCHAR(100) NOT NULL)");
        rdb.execSQL("CREATE INDEX IF NOT EXISTS idx_cacheAI ON cacheAI(`aiModel`,`file`)");
    }

    /* Плагины чата */
    private void createHCPlugins(SQLiteDatabase rdb) {
        //Список предзагруженных плагинов
        rdb.execSQL("CREATE TABLE IF NOT EXISTS `plugins` "+
                "(`uid` INTEGER primary key AUTOINCREMENT,"+
                "`pluginId` INTEGER NOT NULL,"+
                "`name` VARCHAR(64) NOT NULL," +
                "`description` TEXT NOT NULL," +
                "`icon` VARCHAR(100) NOT NULL," +
                "`plugin` VARCHAR(100) NOT NULL," +
                "`type` INTEGER NOT NULL," +
                "`version` VARCHAR(10) NOT NULL," +
                "`versionCode` INTEGER NOT NULL)"
        );

        //Плагины и данные внутри каждого чата
        rdb.execSQL("CREATE TABLE IF NOT EXISTS `groupChatsPlugins` " +
                "(`uid` INTEGER primary key AUTOINCREMENT," +
                "`chatPluginId` INTEGER NOT NULL," +
                "`chatId` INTEGER NOT NULL," +
                "`pluginId` INTEGER NOT NULL," +
                "`dataId` INTEGER NOT NULL," +
                "`dataType` INTEGER NOT NULL)"
        );

        //ИИ модели
        rdb.execSQL("CREATE TABLE IF NOT EXISTS `ai_models` " +
                "(`uid` INTEGER primary key AUTOINCREMENT," +
                "`modelId` INTEGER NOT NULL," +
                "`files` TEXT NOT NULL," +
                "`name` VARCHAR(100) NOT NULL," +
                "`description` TEXT NOT NULL," +
                "`countFiles` INTEGER NOT NULL," +
                "`sizeFiles` INTEGER NOT NULL," +
                "`quantanization` INTEGER NOT NULL," +
                "`countParameters` REAL NOT NULL," +
                "`isMobileSupport` INTEGER NOT NULL)");

        //ИИ LoRA
        rdb.execSQL("CREATE TABLE IF NOT EXISTS `ai_lora` " +
                "(`uid` INTEGER primary key AUTOINCREMENT," +
                "`loraId` INTEGER NOT NULL," +
                "`name` VARCHAR(100) NOT NULL," +
                "`description` TEXT NOT NULL," +
                "`file` VARCHAR(100) NOT NULL," +
                "`size` INTEGER NOT NULL," +
                "`ai` INTEGER NOT NULL)");

        //ИИ персонажи
        rdb.execSQL("CREATE TABLE IF NOT EXISTS `ai_person` " +
                "(`uid` INTEGER primary key AUTOINCREMENT," +
                "`personId` INTEGER NOT NULL," +
                "`name` VARCHAR(100) NOT NULL," +
                "`description` TEXT NOT NULL," +
                "`version` INTEGER NOT NULL," +
                "`pluginId` INTEGER NOT NULL," +
                "`ai_model` INTEGER NOT NULL," +
                "`ai_loras` TEXT NOT NULL," +
                "`deviceConfig` TEXT NOT NULL," +
                "`aiConfig` TEXT NOT NULL," +
                "`personConfig` TEXT NOT NULL)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        try {
            //onCreate(db);
            if(oldVersion<2) {
                addRequestsPasswordDB(db);
            }
            if(oldVersion<3) {
                addEndChat(db);
            }
            if(oldVersion<4) {
                addAppSettings(db);
            }
            if(oldVersion<5) {
                addNewMessageV2(db);
            }
            if(oldVersion<7) {
                createIDX(db);
            }
            if(oldVersion<9) {
                createEmojiNPixels(db);
            }
            if(oldVersion<10) {
                createSendMessages(db);
            }
            if(oldVersion<11) {
                addDescriptionColumnChat(db);
            }
            if(oldVersion<12) {
                addMetadataHD(db);
            }
            if(oldVersion<13) {
                addPollVotes(db);
            }
            if(oldVersion<14) {
                createPerformanceIndexes(db);
            }
            if(oldVersion<15) {
                addMessageReactions(db);
            }
            if(oldVersion<16) {
                addSelectedPollVariant(db);
            }
            if(oldVersion<17) {
                updateMimeData(db);
            }
            if(oldVersion<18) {
                createStorageHCPlugins(db);
            }
            if(oldVersion<19) {
                createCacheAI(db);
                createHCPlugins(db);
            }
            if(oldVersion<20) {
                addSizeHD(db);
            }
            if(oldVersion<21) {
                addChatListData(db);
            }

            if(oldVersion<23) {
                addSpaces(db);
            }
            if(oldVersion<24) {
                addMessageViews(db);
            }
            if(oldVersion<25) {
                addMessageGaps(db);
            }
            if(oldVersion<26) {
                resetPhantomViews(db);
            }
            if(oldVersion<27) {
                addDrafts(db);
            }
            if(oldVersion<28) {
                addCountComments(db);
            }
        } catch (Exception e) {
            Log.e(TAG,"Error upgrading",e);
        }
    }

    @Override
    public void onDowngrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        //super.onDowngrade(db, oldVersion, newVersion);
    }
}
