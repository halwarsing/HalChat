//JNI HalChatCore (HalVoiceE2EE.c). Java: halwarsing.net.halchatandroid.main.HalVoiceE2EE
#include <jni.h>
#include <stdlib.h>
#include <stdint.h>
#include <HalVoiceE2EE.h>
#include <mbedtls/platform_util.h>

#define HVE_JNI(ret,name) JNIEXPORT ret JNICALL Java_halwarsing_net_halchatandroid_main_HalVoiceE2EE_##name

//env и obj задаются на время вызова receive/tick: колбэки C приходят только внутри них
typedef struct HVEJni {
    HalVoiceE2EE hv;
    JNIEnv* env;
    jobject obj;
} HVEJni;

static jstring hveJStr(JNIEnv* env,const char* s) {
    return s?(*env)->NewStringUTF(env,s):NULL;
}

static const char* hveCStr(JNIEnv* env,jstring s) {
    return s?(*env)->GetStringUTFChars(env,s,NULL):NULL;
}

static void hveCStrFree(JNIEnv* env,jstring s,const char* c) {
    if(c)(*env)->ReleaseStringUTFChars(env,s,c);
}

static void hveOnSend(void* user,const char* t,const char* s,const char* to,const char* h,const char* pub) {
    HVEJni* j=user;
    JNIEnv* env=j->env;
    jmethodID m;
    jstring jt,js,jto,jh,jpub;
    //После исключения в Java другие вызовы JNI запрещены
    if((*env)->ExceptionCheck(env))return;
    m=(*env)->GetMethodID(env,(*env)->GetObjectClass(env,j->obj),"onNativeSend","(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;)V");
    if(m==NULL)return;
    jt=hveJStr(env,t);
    js=hveJStr(env,s);
    jto=hveJStr(env,to);
    jh=hveJStr(env,h);
    jpub=hveJStr(env,pub);
    (*env)->CallVoidMethod(env,j->obj,m,jt,js,jto,jh,jpub);
    (*env)->DeleteLocalRef(env,jt);
    (*env)->DeleteLocalRef(env,js);
    if(jto)(*env)->DeleteLocalRef(env,jto);
    if(jh)(*env)->DeleteLocalRef(env,jh);
    if(jpub)(*env)->DeleteLocalRef(env,jpub);
}

static void hveOnReady(void* user,const char* key,const char* code) {
    HVEJni* j=user;
    JNIEnv* env=j->env;
    jmethodID m;
    jstring jkey,jcode;
    if((*env)->ExceptionCheck(env))return;
    m=(*env)->GetMethodID(env,(*env)->GetObjectClass(env,j->obj),"onNativeReady","(Ljava/lang/String;Ljava/lang/String;)V");
    if(m==NULL)return;
    jkey=hveJStr(env,key);
    jcode=hveJStr(env,code);
    (*env)->CallVoidMethod(env,j->obj,m,jkey,jcode);
    (*env)->DeleteLocalRef(env,jkey);
    (*env)->DeleteLocalRef(env,jcode);
}

/**
 * Создаёт pairing (HalVoiceE2EE_init)
 *
 * @return Указатель на pairing, 0 - не удалось запустить генератор случайных чисел
 */
HVE_JNI(jlong,nativeInit)(JNIEnv* env,jclass cls) {
    HVEJni* j=malloc(sizeof(HVEJni));
    if(j==NULL)return 0;
    if(HalVoiceE2EE_init(&j->hv,hveOnSend,hveOnReady,j)!=0) {
        HalVoiceE2EE_stop(&j->hv);
        free(j);
        return 0;
    }
    return (jlong)(intptr_t)j;
}

/**
 * Принятое сообщение (HalVoiceE2EE_receive), колбэки приходят в onNativeSend / onNativeReady этого объекта
 *
 * @param ptr Указатель из nativeInit
 * @param t Тип или null
 * @param s Сессия отправителя или null
 * @param to Сессия получателя или null
 * @param h Хэш commit или null
 * @param pub Открытый ключ reveal или null
 * @return void
 */
HVE_JNI(void,nativeReceive)(JNIEnv* env,jobject obj,jlong ptr,jstring t,jstring s,jstring to,jstring h,jstring pub) {
    HVEJni* j=(HVEJni*)(intptr_t)ptr;
    const char* ct=hveCStr(env,t);
    const char* cs=hveCStr(env,s);
    const char* cto=hveCStr(env,to);
    const char* ch=hveCStr(env,h);
    const char* cpub=hveCStr(env,pub);
    j->env=env;
    j->obj=obj;
    HalVoiceE2EE_receive(&j->hv,ct,cs,cto,ch,cpub);
    j->env=NULL;
    j->obj=NULL;
    hveCStrFree(env,t,ct);
    hveCStrFree(env,s,cs);
    hveCStrFree(env,to,cto);
    hveCStrFree(env,h,ch);
    hveCStrFree(env,pub,cpub);
}

/**
 * Повтор сообщений (HalVoiceE2EE_tick)
 *
 * @param ptr Указатель из nativeInit
 * @return void
 */
HVE_JNI(void,nativeTick)(JNIEnv* env,jobject obj,jlong ptr) {
    HVEJni* j=(HVEJni*)(intptr_t)ptr;
    j->env=env;
    j->obj=obj;
    HalVoiceE2EE_tick(&j->hv);
    j->env=NULL;
    j->obj=NULL;
}

/**
 * Стирает ключи и освобождает pairing (HalVoiceE2EE_stop)
 *
 * @param ptr Указатель из nativeInit
 * @return void
 */
HVE_JNI(void,nativeStop)(JNIEnv* env,jclass cls,jlong ptr) {
    HVEJni* j=(HVEJni*)(intptr_t)ptr;
    HalVoiceE2EE_stop(&j->hv);
    free(j);
}

/**
 * Ключ и код по заданным ключам (HalVoiceE2EE_deriveCallSecrets) - для тест-векторов из веба
 *
 * @param priv Свой закрытый ключ, 32 байта big-endian
 * @param myPubHex Свой открытый ключ, 130 hex
 * @param peerPubHex Открытый ключ собеседника, 130 hex
 * @return {key, code} или null при ошибке
 */
HVE_JNI(jobjectArray,nativeDeriveCallSecrets)(JNIEnv* env,jclass cls,jbyteArray priv,jstring myPubHex,jstring peerPubHex) {
    HalVoiceE2EE hv;
    unsigned char p[32];
    char key[HVE2EE_KEY_SIZE],code[HVE2EE_CODE_SIZE];
    const char* cmy;
    const char* cpeer;
    jobjectArray out=NULL;
    int e;
    if(priv==NULL||myPubHex==NULL||peerPubHex==NULL||(*env)->GetArrayLength(env,priv)!=32)return NULL;
    (*env)->GetByteArrayRegion(env,priv,0,32,(jbyte*)p);
    cmy=hveCStr(env,myPubHex);
    cpeer=hveCStr(env,peerPubHex);
    e=HalVoiceE2EE_init(&hv,NULL,NULL,NULL);
    if(e==0&&cmy&&cpeer)e=HalVoiceE2EE_deriveCallSecrets(&hv,p,cmy,cpeer,key,code);
    if(e==0&&cmy&&cpeer) {
        out=(*env)->NewObjectArray(env,2,(*env)->FindClass(env,"java/lang/String"),NULL);
        (*env)->SetObjectArrayElement(env,out,0,(*env)->NewStringUTF(env,key));
        (*env)->SetObjectArrayElement(env,out,1,(*env)->NewStringUTF(env,code));
    }
    HalVoiceE2EE_stop(&hv);
    mbedtls_platform_zeroize(p,sizeof(p));
    mbedtls_platform_zeroize(key,sizeof(key));
    mbedtls_platform_zeroize(code,sizeof(code));
    hveCStrFree(env,myPubHex,cmy);
    hveCStrFree(env,peerPubHex,cpeer);
    return out;
}
