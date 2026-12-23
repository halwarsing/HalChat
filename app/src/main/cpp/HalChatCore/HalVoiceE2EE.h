#ifndef HALVOICEE2EE_H
#define HALVOICEE2EE_H

#include <mbedtls/entropy.h>
#include <mbedtls/ctr_drbg.h>

#define HALVOICEE2EE_VERSION "0.0.1"

//Согласование ключа личного звонка HalVoice, 1:1 с HalVoice/resources/js/halvoice-e2ee.js.
//Без JSON, сети и таймеров: сообщения приходят в receive() полями, уходят через send(),
//tick() вызывается снаружи каждые 1500 мс (RESEND_MS в JS).
//Сообщения (t - тип, s - сессия отправителя, to - сессия получателя):
//  hello  {t,s}
//  commit {t,s,to,h}   h = hex(SHA-256(pub))
//  reveal {t,s,to,pub} pub = hex(raw P-256, 65 байт), только после commit собеседника
//Один HalVoiceE2EE используется из одного потока.

#define HVE2EE_SESSION_MAX 64 //в JS сессия 16 hex-символов, длиннее не принимаем
#define HVE2EE_PUB_SIZE 65
#define HVE2EE_KEY_SIZE 65 //64 hex + 0
#define HVE2EE_CODE_SIZE 15 //"xxxx xxxx xxxx" + 0

typedef struct HalVoiceE2EE {
    //send: h и pub могут быть 0 (hello - только t и s)
    void(*send)(void* user,const char* t,const char* s,const char* to,const char* h,const char* pub);
    //Новый общий ключ (64 hex) и код для сверки; после вызова строки стираются
    void(*onReady)(void* user,const char* key,const char* code);
    void* user;

    char session[17];
    char peerSession[HVE2EE_SESSION_MAX+1];
    unsigned char hasPeer;

    unsigned char priv[32];
    unsigned char hasKey;
    char myPubHex[HVE2EE_PUB_SIZE*2+1];
    char myCommit[65]; //пустая строка - commit ещё нет

    char peerCommit[65];
    unsigned char hasPeerCommit;
    unsigned char ready;

    mbedtls_entropy_context entropy;
    mbedtls_ctr_drbg_context drbg;
} HalVoiceE2EE;

/**
 * Готовит pairing: генератор случайных чисел и своя сессия (как createPairing в JS)
 *
 * @param hv HalVoiceE2EE
 * @param send Отправка сообщения собеседнику
 * @param onReady Ключ согласован
 * @param user Передаётся в send и onReady
 * @return 0 - успешно, иначе код ошибки mbedTLS (после ошибки вызвать HalVoiceE2EE_stop)
 */
int HalVoiceE2EE_init(HalVoiceE2EE* hv,void(*send)(void*,const char*,const char*,const char*,const char*,const char*),void(*onReady)(void*,const char*,const char*),void* user);

/**
 * Принятое сообщение собеседника (receive в JS)
 *
 * @param hv HalVoiceE2EE
 * @param t Тип: hello, commit, reveal; 0 если нет
 * @param s Сессия отправителя; 0 если нет или не строка
 * @param to Сессия получателя; 0 если нет
 * @param h Хэш commit; 0 если нет
 * @param pub Открытый ключ reveal; 0 если нет
 * @return void
 */
void HalVoiceE2EE_receive(HalVoiceE2EE* hv,const char* t,const char* s,const char* to,const char* h,const char* pub);

/**
 * Повтор hello, commit и reveal, пока ключ не согласован (tick в JS, раз в 1500 мс)
 *
 * @param hv HalVoiceE2EE
 * @return void
 */
void HalVoiceE2EE_tick(HalVoiceE2EE* hv);

/**
 * Завершает pairing: стирает ключи и освобождает генератор. После вызова hv использовать нельзя
 *
 * @param hv HalVoiceE2EE
 * @return void
 */
void HalVoiceE2EE_stop(HalVoiceE2EE* hv);

/**
 * Ключ и код звонка по ECDH P-256 + HKDF-SHA-256 (deriveCallSecrets в JS)
 *
 * @param hv HalVoiceE2EE, нужен только генератор (маскирование умножения на кривой в mbedTLS)
 * @param priv Свой закрытый ключ, 32 байта big-endian
 * @param myPubHex Свой открытый ключ, hex 130 символов
 * @param peerPubHex Открытый ключ собеседника, hex 130 символов
 * @param key Буфер HVE2EE_KEY_SIZE: ключ 64 hex для keyProvider
 * @param code Буфер HVE2EE_CODE_SIZE: код "xxxx xxxx xxxx"
 * @return 0 - успешно, -1 - неверный hex ключа, иначе код ошибки mbedTLS
 */
int HalVoiceE2EE_deriveCallSecrets(HalVoiceE2EE* hv,const unsigned char* priv,const char* myPubHex,const char* peerPubHex,char* key,char* code);

#endif
