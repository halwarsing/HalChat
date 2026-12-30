package halwarsing.net.halchatandroid.main

import android.content.Context
import android.util.Log
import android.widget.FrameLayout
import halwarsing.net.halchatandroid.type.HalVoiceRoomI
import io.livekit.android.renderer.TextureViewRenderer
import io.livekit.android.room.track.LocalVideoTrack
import io.livekit.android.room.track.RemoteAudioTrack
import io.livekit.android.room.track.Track
import io.livekit.android.room.track.VideoTrack
import livekit.org.webrtc.RendererCommon
import io.livekit.android.LiveKit
import io.livekit.android.RoomOptions
import io.livekit.android.room.participant.AudioTrackPublishDefaults
import io.livekit.android.e2ee.BaseKeyProvider
import io.livekit.android.e2ee.E2EEOptions
import io.livekit.android.e2ee.E2EEState
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import io.livekit.android.room.participant.LocalParticipant
import io.livekit.android.room.participant.Participant
import io.livekit.android.room.track.DataPublishReliability
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class HalVoiceRoom(context: Context,private val listener: HalVoiceRoomI) {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)

    private val room=LiveKit.create(context.applicationContext,RoomOptions(audioTrackPublishDefaults=AudioTrackPublishDefaults(dtx=true,red=false)))

    private val keyProvider=BaseKeyProvider()
    private val micLock=Mutex()
    private val cameraLock=Mutex()
    //Свои дорожки, шифратор которых в состоянии OK (TrackE2EEStateEvent), только главный поток
    private val encryptedSources=HashSet<Track.Source>()

    init {
        room.e2eeOptions=E2EEOptions(keyProvider=keyProvider)
    }

    //Video
    private var localMirror=true
    //Последнее нажатие камеры и сколько нажатий ещё выполняется (только главный поток)
    private var cameraTarget=false
    private var cameraRequests=0

    /**
     * Подключение к комнате по токену из voice.callStart / voice.callJoin
     *
     * @param wsUrl wsUrl из ответа сервера
     * @param token token из ответа сервера
     */
    fun connect(wsUrl: String,token: String) {
        scope.launch {
            room.events.collect { onEvent(it) }
        }
        scope.launch {
            try {
                room.connect(wsUrl,token)
                listener.onConnected()
            } catch(e: Exception) {
                Log.e(TAG,"Ошибка подключения",e)
                listener.onConnectError(e.message?:e.javaClass.simpleName)
            }
        }
    }

    /**
     * Общий ключ кадров (keyProvider.setKey в вебе)
     *
     * @param key Ключ из HalVoiceE2EE, 64 hex
     */
    fun setKey(key: String) {
        keyProvider.setSharedKey(key)
    }

    /**
     * Reliable data-сообщение только одному участнику
     *
     * @param identity Identity получателя (id пользователя строкой)
     * @param topic Тема, для ключа - HalVoiceE2EE.TOPIC
     * @param data Байты сообщения
     */
    fun sendData(identity: String,topic: String,data: ByteArray) {
        scope.launch {
            room.localParticipant.publishData(data,DataPublishReliability.RELIABLE,topic,listOf(Participant.Identity(identity)))
        }
    }

    /**
     * Включает или выключает микрофон
     *
     * @param on true - включить
     */
    fun setMicrophoneEnabled(on: Boolean) {
        scope.launch {
            //По очереди: быстрые нажатия не перемешивают включение и выключение
            micLock.withLock {
                //Сразу после connect публикация может не пройти: проверяем по факту и повторяем
                for(attempt in 1..MIC_TRIES) {
                    try {
                        room.localParticipant.setMicrophoneEnabled(on)
                    } catch(e: Exception) {
                        Log.e(TAG,"Микрофон, попытка $attempt",e)
                    }
                    if(room.localParticipant.isMicrophoneEnabled==on)break
                    Log.w(TAG,"Микрофон не ${if(on)"включился" else "выключился"}, попытка $attempt")
                    delay(MIC_RETRY_MS)
                }
                if(on&&room.localParticipant.isMicrophoneEnabled)republishIfPlain(Track.Source.MICROPHONE)
                listener.onMicChanged(room.localParticipant.isMicrophoneEnabled)
            }
        }
    }

    /**
     * Веб не подписывается на незашифрованные дорожки: микрофон выглядит выключенным, видео нет. Если шифратор своей
     * дорожки не дошёл до OK, она один раз выключается и включается
     *
     * @param source MICROPHONE или CAMERA
     */
    private suspend fun republishIfPlain(source: Track.Source) {
        val camera=source==Track.Source.CAMERA
        for(i in 0 until E2EE_WAIT_MS/100) {
            if(source in encryptedSources||camera&&!cameraTarget)return
            delay(100)
        }
        Log.w(TAG,"Шифрование $source не подтвердилось, включаем заново")
        try {
            for(on in listOf(false,true)) {
                if(camera)room.localParticipant.setCameraEnabled(on)
                else room.localParticipant.setMicrophoneEnabled(on)
            }
        } catch(e: Exception) {
            Log.e(TAG,"$source, повторное включение",e)
        }
    }

    /**
     * Включает или выключает камеру. Вызывать из UI-потока
     *
     * @param on true - включить
     */
    fun setCameraEnabled(on: Boolean) {
        cameraTarget=on
        cameraRequests++
        scope.launch {
            cameraLock.withLock {
                //Публикация может не пройти без исключения: проверяем по факту и повторяем, пока не нажали снова
                for(attempt in 1..CAMERA_TRIES) {
                    if(cameraTarget!=on)break
                    try {
                        room.localParticipant.setCameraEnabled(on)
                    } catch(e: Exception) {
                        Log.e(TAG,"Камера, попытка $attempt",e)
                    }
                    if(room.localParticipant.isCameraEnabled==on)break
                    Log.w(TAG,"Камера не ${if(on)"включилась" else "выключилась"}, попытка $attempt")
                    if(attempt<CAMERA_TRIES)delay(CAMERA_RETRY_MS)
                }
                listener.onVideoChanged()
                if(on&&room.localParticipant.isCameraEnabled)republishIfPlain(Track.Source.CAMERA)
            }
            cameraRequests--
            listener.onVideoChanged()
        }
    }

    /**
     * Включена ли своя камера. Пока она включается, LiveKit ещё отвечает «выключена», хотя собеседник уже может её видеть:
     * до конца считаем так, как нажали
     *
     * @return true - включена или включается
     */
    fun isCameraEnabled(): Boolean {
        return if(cameraRequests>0)cameraTarget else room.localParticipant.isCameraEnabled
    }

    /**
     * Передняя камера ↔ задняя. Зеркалим только переднюю
     */
    fun switchCamera() {
        val track=(room.localParticipant.getTrackPublication(Track.Source.CAMERA)?.track as? LocalVideoTrack)?:return
        track.switchCamera()
        localMirror=!localMirror
        for((r,t) in tileRenderers.values)if(t===track)r.setMirror(localMirror)
    }

    /**
     * Есть ли участник в комнате (send в вебе молчит, пока собеседника нет)
     *
     * @param identity Identity участника
     * @return true, если участник в комнате
     */
    fun hasParticipant(identity: String): Boolean {
        return room.remoteParticipants.containsKey(Participant.Identity(identity))
    }

    //Group voice

    //identity => громкость (1.0 - обычная, 0 - тишина), применяется и к дорожкам, подписанным позже
    private val volumes=HashMap<String,Double>()
    private val tileRenderers=HashMap<FrameLayout,Pair<TextureViewRenderer,VideoTrack>>()

    /**
     * Identity участников в комнате (без себя)
     *
     * @return Список identity (id пользователя строкой)
     */
    fun participants(): List<String> {
        return room.remoteParticipants.keys.map { it.value }
    }

    fun localIdentity(): String? {
        return room.localParticipant.identity?.value
    }

    /**
     * Включён ли микрофон участника
     *
     * @param identity Участник, null - я
     * @return true - микрофон включён
     */
    fun isMicOn(identity: String?): Boolean {
        val p: Participant=if(identity==null)room.localParticipant else room.remoteParticipants[Participant.Identity(identity)]?:return false
        return p.isMicrophoneEnabled
    }

    /**
     * Есть ли у участника видео (камера или экран)
     *
     * @param identity Участник, null - я
     * @return true - есть что показать
     */
    fun hasVideo(identity: String?): Boolean {
        return videoTrackOf(identity)!=null
    }

    /**
     * Показывает ли участник экран (при смене экран ↔ камера увеличение сбрасывается)
     *
     * @param identity Участник, null - я
     * @return true - идёт демонстрация экрана
     */
    fun isScreenShare(identity: String?): Boolean {
        val p: Participant=if(identity==null)room.localParticipant else room.remoteParticipants[Participant.Identity(identity)]?:return false
        return p.isScreenShareEnabled
    }

    /**
     * Громкость участника только у себя (RemoteAudioTrack.setVolume)
     *
     * @param identity Участник
     * @param volume 0 - тишина, 1 - обычная, до 2 - громче
     */
    fun setVolume(identity: String,volume: Double) {
        volumes[identity]=volume
        applyVolume(identity)
    }

    private fun applyVolume(identity: String) {
        val v=volumes[identity]?:return
        val p=room.remoteParticipants[Participant.Identity(identity)]?:return
        (p.getTrackPublication(Track.Source.MICROPHONE)?.track as? RemoteAudioTrack)?.setVolume(v)
    }

    /**
     * Видео участника в контейнер (прежний рендер контейнера освобождается). Демонстрация экрана важнее камеры
     *
     * @param identity Участник, null - я
     * @param container Контейнер voiceTileVideo / voiceMiniVideo / voiceFocusVideo, в звонке callRemoteVideo / callSelfVideo
     * @param fit true - кадр целиком (крупно, демонстрация экрана), false - обрезать по плитке
     * @return true - видео есть и привязано
     */
    fun bindTileVideo(identity: String?,container: FrameLayout,fit: Boolean): Boolean {
        val track=videoTrackOf(identity)
        val old=tileRenderers[container]
        if(old!=null&&old.second===track)return true
        unbindTileVideo(container)
        if(track==null)return false
        val r=TextureViewRenderer(container.context)
        room.initVideoRenderer(r)
        r.setScalingType(if(fit)RendererCommon.ScalingType.SCALE_ASPECT_FIT else RendererCommon.ScalingType.SCALE_ASPECT_FILL)
        //Зеркалим только свою переднюю камеру (не экран)
        r.setMirror(identity==null&&localMirror&&!room.localParticipant.isScreenShareEnabled)
        container.addView(r,FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT,FrameLayout.LayoutParams.MATCH_PARENT))
        track.addRenderer(r)
        tileRenderers[container]=Pair(r,track)
        return true
    }

    fun unbindTileVideo(container: FrameLayout) {
        val (r,track)=tileRenderers.remove(container)?:return
        track.removeRenderer(r)
        container.removeView(r)
        r.release()
    }

    fun unbindAllTiles() {
        for(c in ArrayList(tileRenderers.keys))unbindTileVideo(c)
    }

    private fun videoTrackOf(identity: String?): VideoTrack? {
        val p: Participant=if(identity==null)room.localParticipant else room.remoteParticipants[Participant.Identity(identity)]?:return null
        if(p.isScreenShareEnabled)(p.getTrackPublication(Track.Source.SCREEN_SHARE)?.track as? VideoTrack)?.let { return it }
        if(p.isCameraEnabled)return p.getTrackPublication(Track.Source.CAMERA)?.track as? VideoTrack
        return null
    }

    /**
     * Выход из комнаты = положить трубку (статус звонка ставит вебхук сервера)
     */
    fun disconnect() {
        unbindAllTiles()
        room.disconnect()
        room.release()
        scope.cancel()
    }

    private fun onEvent(e: RoomEvent) {
        when(e) {
            is RoomEvent.DataReceived->{
                val identity=e.participant?.identity?.value?:return
                listener.onData(identity,e.topic,e.data)
            }
            is RoomEvent.ParticipantConnected->listener.onParticipantConnected(e.participant.identity?.value?:"")
            is RoomEvent.ParticipantDisconnected->listener.onParticipantDisconnected(e.participant.identity?.value?:"")
            is RoomEvent.TrackE2EEStateEvent->{
                Log.d(TAG,"Шифрование ${e.participant.identity?.value} ${e.publication.source}: ${e.state}")
                if(e.participant is LocalParticipant) {
                    if(e.state==E2EEState.OK||e.state==E2EEState.KEY_RATCHETED)encryptedSources.add(e.publication.source)
                    else encryptedSources.remove(e.publication.source)
                }
                if(e.state==E2EEState.ENCRYPTION_FAILED||e.state==E2EEState.DECRYPTION_FAILED||e.state==E2EEState.INTERNAL_ERROR)listener.onEncryptionError()
            }
            //TrackPublished приходит и о своей камере: превью появляется, не дожидаясь конца setCameraEnabled
            is RoomEvent.TrackPublished,is RoomEvent.TrackUnpublished,
            is RoomEvent.TrackSubscribed,is RoomEvent.TrackUnsubscribed,is RoomEvent.TrackMuted,is RoomEvent.TrackUnmuted->{
                if(e is RoomEvent.TrackSubscribed)e.participant.identity?.value?.let { applyVolume(it) }
                for((id,p) in room.remoteParticipants)Log.d(TAG,"Видео ${id.value}: камера ${p.isCameraEnabled}, экран ${p.isScreenShareEnabled}, дорожка ${hasVideo(id.value)}")
                listener.onVideoChanged()
            }
            is RoomEvent.TrackSubscriptionFailed->Log.e(TAG,"Нет подписки на дорожку ${e.participant.identity?.value}",e.exception)
            //PAUSED - сервер остановил видео: у нас не хватает канала на приём
            is RoomEvent.TrackStreamStateChanged->Log.w(TAG,"Поток ${e.trackPublication.source}: ${e.streamState}")
            is RoomEvent.ConnectionQualityChanged->Log.d(TAG,"Связь ${e.participant.identity?.value}: ${e.quality}")
            is RoomEvent.ActiveSpeakersChanged->listener.onSpeakersChanged(e.speakers.mapNotNull { it.identity?.value })
            is RoomEvent.Reconnecting->listener.onReconnecting()
            is RoomEvent.Reconnected->listener.onReconnected()
            is RoomEvent.Disconnected->listener.onDisconnected(e.reason?.name)
            else->{}
        }
    }

    companion object {
        private const val TAG="HCAVoiceRoom"
        private const val MIC_TRIES=3
        private const val MIC_RETRY_MS=1000L
        private const val CAMERA_TRIES=3
        private const val CAMERA_RETRY_MS=1000L
        private const val E2EE_WAIT_MS=3000
    }
}
