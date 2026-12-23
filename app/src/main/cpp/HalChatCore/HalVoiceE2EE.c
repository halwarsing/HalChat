#include <string.h>
#include <HalVoiceE2EE.h>
#include <mbedtls/ecdh.h>
#include <mbedtls/sha256.h>
#include <mbedtls/hkdf.h>
#include <mbedtls/md.h>
#include <mbedtls/platform_util.h>

// Логика receive/tick/startWithPeer повторяет halvoice-e2ee.js построчно. Отличия помечены "Отличие от JS".
// В JS всё асинхронно, здесь синхронно, поэтому проверка startingFor (гонка двух генераций ключа) не нужна.

static const char HVEHex[]="0123456789abcdef";

static void hveToHex(const unsigned char* b,size_t n,char* out) {
    size_t i;
    for(i=0;i<n;i++) {
        out[i*2]=HVEHex[b[i]>>4];
        out[i*2+1]=HVEHex[b[i]&15];
    }
    out[n*2]=0;
}

static int hveHexDigit(char c) {
    if(c>='0'&&c<='9')return c-'0';
    if(c>='a'&&c<='f')return c-'a'+10;
    if(c>='A'&&c<='F')return c-'A'+10;
    return -1;
}

// Отличие от JS: fromHex там превращает неверную строку в мусорные байты, здесь она просто не принимается.
// Ключ из мусора всё равно не сошёлся бы с commit или не прошёл бы importKey.
static int hveFromHex(const char* hex,unsigned char* out,size_t n) {
    size_t i;
    int hi,lo;
    if(strlen(hex)!=n*2)return -1;
    for(i=0;i<n;i++) {
        hi=hveHexDigit(hex[i*2]);
        lo=hveHexDigit(hex[i*2+1]);
        if(hi<0||lo<0)return -1;
        out[i]=(unsigned char)(hi<<4|lo);
    }
    return 0;
}

static int hveIs(const char* a,const char* b) {
    return a!=0&&strcmp(a,b)==0;
}

// Новая пара P-256: priv, myPubHex и myCommit = hex(SHA-256(pub)).
static int hveGenKey(HalVoiceE2EE* hv) {
    mbedtls_ecp_group grp;
    mbedtls_mpi d;
    mbedtls_ecp_point q;
    unsigned char pub[HVE2EE_PUB_SIZE],hash[32];
    size_t olen=0;
    int e;
    mbedtls_ecp_group_init(&grp);
    mbedtls_mpi_init(&d);
    mbedtls_ecp_point_init(&q);
    e=mbedtls_ecp_group_load(&grp,MBEDTLS_ECP_DP_SECP256R1);
    if(e==0)e=mbedtls_ecp_gen_keypair(&grp,&d,&q,mbedtls_ctr_drbg_random,&hv->drbg);
    if(e==0)e=mbedtls_mpi_write_binary(&d,hv->priv,sizeof(hv->priv));
    if(e==0)e=mbedtls_ecp_point_write_binary(&grp,&q,MBEDTLS_ECP_PF_UNCOMPRESSED,&olen,pub,sizeof(pub));
    if(e==0)e=mbedtls_sha256(pub,olen,hash,0);
    if(e==0) {
        hveToHex(pub,olen,hv->myPubHex);
        hveToHex(hash,sizeof(hash),hv->myCommit);
        hv->hasKey=1;
    } else {
        mbedtls_platform_zeroize(hv->priv,sizeof(hv->priv));
    }
    mbedtls_ecp_point_free(&q);
    mbedtls_mpi_free(&d);
    mbedtls_ecp_group_free(&grp);
    return e;
}

static void hveSendCommit(HalVoiceE2EE* hv) {
    if(hv->myCommit[0])hv->send(hv->user,"commit",hv->session,hv->peerSession,hv->myCommit,0);
}

static void hveSendReveal(HalVoiceE2EE* hv) {
    if(hv->myCommit[0]&&hv->hasPeerCommit)hv->send(hv->user,"reveal",hv->session,hv->peerSession,0,hv->myPubHex);
}

static void hveStartWithPeer(HalVoiceE2EE* hv,const char* peer) {
    strcpy(hv->peerSession,peer);
    hv->hasPeer=1;
    hv->hasPeerCommit=0;
    hv->ready=0;
    hv->myCommit[0]=0;
    hv->hasKey=0;
    mbedtls_platform_zeroize(hv->priv,sizeof(hv->priv));
    // Новый ключ на каждую сессию собеседника: раскрытый ключ нельзя коммитить повторно
    if(hveGenKey(hv)!=0)return;
    hveSendCommit(hv);
}

int HalVoiceE2EE_init(HalVoiceE2EE* hv,void(*send)(void*,const char*,const char*,const char*,const char*,const char*),void(*onReady)(void*,const char*,const char*),void* user)
{
    static const char custom[]="halvoice-e2ee";
    unsigned char r[8];
    int e;
    memset(hv,0,sizeof(*hv));
    hv->send=send;
    hv->onReady=onReady;
    hv->user=user;
    mbedtls_entropy_init(&hv->entropy);
    mbedtls_ctr_drbg_init(&hv->drbg);
    e=mbedtls_ctr_drbg_seed(&hv->drbg,mbedtls_entropy_func,&hv->entropy,(const unsigned char*)custom,sizeof(custom)-1);
    // Сессия - 8 случайных байтов в hex, как randomHex(8)
    if(e==0)e=mbedtls_ctr_drbg_random(&hv->drbg,r,sizeof(r));
    if(e==0)hveToHex(r,sizeof(r),hv->session);
    return e;
}

void HalVoiceE2EE_receive(HalVoiceE2EE* hv,const char* t,const char* s,const char* to,const char* h,const char* pub)
{
    unsigned char peerPub[HVE2EE_PUB_SIZE],hash[32];
    char actual[65],key[HVE2EE_KEY_SIZE],code[HVE2EE_CODE_SIZE];
    if(s==0||strcmp(s,hv->session)==0)return;
    // Отличие от JS: сессия длиннее HVE2EE_SESSION_MAX не принимается (в JS любая строка)
    if(strlen(s)>HVE2EE_SESSION_MAX)return;

    if(hveIs(t,"hello")) {
        if(!hv->hasPeer||strcmp(s,hv->peerSession)!=0)hveStartWithPeer(hv,s);
        else hveSendCommit(hv);
        return;
    }
    if(to==0||strcmp(to,hv->session)!=0)return;
    if(!hv->hasPeer||strcmp(s,hv->peerSession)!=0)hveStartWithPeer(hv,s);

    if(hveIs(t,"commit")&&h!=0) {
        // Отличие от JS: h длиннее 64 не принимается. В JS он запомнился бы и не совпал ни с одним reveal
        if(strlen(h)>64)return;
        // Сессия коммитит один раз. Другой хэш в той же сессии - попытка подменить ключ
        if(hv->hasPeerCommit&&strcmp(hv->peerCommit,h)!=0)return;
        strcpy(hv->peerCommit,h);
        hv->hasPeerCommit=1;
        hveSendReveal(hv);
    } else if(hveIs(t,"reveal")&&pub!=0&&hv->hasPeerCommit&&!hv->ready&&hv->hasKey) {
        if(hveFromHex(pub,peerPub,sizeof(peerPub))!=0)return;
        if(mbedtls_sha256(peerPub,sizeof(peerPub),hash,0)!=0)return;
        hveToHex(hash,sizeof(hash),actual);
        if(strcmp(actual,hv->peerCommit)!=0)return;
        if(HalVoiceE2EE_deriveCallSecrets(hv,hv->priv,hv->myPubHex,pub,key,code)!=0)return;
        hv->ready=1;
        // Закрытый ключ больше не нужен: после ready reveal не принимается, новой сессии собеседника - новый ключ
        mbedtls_platform_zeroize(hv->priv,sizeof(hv->priv));
        hv->hasKey=0;
        hv->onReady(hv->user,key,code);
        mbedtls_platform_zeroize(key,sizeof(key));
        mbedtls_platform_zeroize(code,sizeof(code));
    }
}

void HalVoiceE2EE_tick(HalVoiceE2EE* hv)
{
    if(hv->ready)return;
    hv->send(hv->user,"hello",hv->session,0,0,0);
    hveSendCommit(hv);
    hveSendReveal(hv);
}

void HalVoiceE2EE_stop(HalVoiceE2EE* hv)
{
    mbedtls_ctr_drbg_free(&hv->drbg);
    mbedtls_entropy_free(&hv->entropy);
    mbedtls_platform_zeroize(hv,sizeof(*hv));
}

int HalVoiceE2EE_deriveCallSecrets(HalVoiceE2EE* hv,const unsigned char* priv,const char* myPubHex,const char* peerPubHex,char* key,char* code)
{
    static const char infoKey[]="halvoice-call-key-v1";
    static const char infoCode[]="halvoice-call-code-v1";
    const size_t pubHexLen=HVE2EE_PUB_SIZE*2;
    const mbedtls_md_info_t* md=mbedtls_md_info_from_type(MBEDTLS_MD_SHA256);
    mbedtls_ecp_group grp;
    mbedtls_mpi d,z;
    mbedtls_ecp_point q;
    unsigned char peerPub[HVE2EE_PUB_SIZE],shared[32],salt[32],okm[32],c[8];
    char saltStr[HVE2EE_PUB_SIZE*4+1],digits[12];
    const char* a,*b;
    unsigned long long n;
    int e,i,j;
    if(strlen(myPubHex)!=pubHexLen||hveFromHex(peerPubHex,peerPub,sizeof(peerPub))!=0)return -1;

    mbedtls_ecp_group_init(&grp);
    mbedtls_mpi_init(&d);
    mbedtls_mpi_init(&z);
    mbedtls_ecp_point_init(&q);
    e=mbedtls_ecp_group_load(&grp,MBEDTLS_ECP_DP_SECP256R1);
    if(e==0)e=mbedtls_mpi_read_binary(&d,priv,32);
    // importKey('raw') в WebCrypto тоже проверяет, что точка лежит на кривой
    if(e==0)e=mbedtls_ecp_point_read_binary(&grp,&q,peerPub,sizeof(peerPub));
    if(e==0)e=mbedtls_ecp_check_pubkey(&grp,&q);
    // deriveBits(ECDH, 256) - координата x общей точки, 32 байта
    if(e==0)e=mbedtls_ecdh_compute_shared(&grp,&z,&q,&d,mbedtls_ctr_drbg_random,&hv->drbg);
    if(e==0)e=mbedtls_mpi_write_binary(&z,shared,sizeof(shared));

    // Соль - SHA-256 строки [myPubHex,peerPubHex].sort().join(':'); для ASCII sort в JS = strcmp
    if(e==0) {
        if(strcmp(myPubHex,peerPubHex)<=0) {
            a=myPubHex;
            b=peerPubHex;
        } else {
            a=peerPubHex;
            b=myPubHex;
        }
        memcpy(saltStr,a,pubHexLen);
        saltStr[pubHexLen]=':';
        memcpy(saltStr+pubHexLen+1,b,pubHexLen);
        e=mbedtls_sha256((const unsigned char*)saltStr,pubHexLen*2+1,salt,0);
    }
    if(e==0)e=mbedtls_hkdf(md,salt,sizeof(salt),shared,sizeof(shared),(const unsigned char*)infoKey,sizeof(infoKey)-1,okm,sizeof(okm));
    if(e==0)e=mbedtls_hkdf(md,salt,sizeof(salt),shared,sizeof(shared),(const unsigned char*)infoCode,sizeof(infoCode)-1,c,sizeof(c));

    if(e==0) {
        hveToHex(okm,sizeof(okm),key);
        // 53 бита, как в JS: (getUint32(0) & 0x1fffff) * 2^32 + getUint32(4), затем % 10^12 и padStart(12,'0')
        n=((unsigned long long)c[0]<<24|(unsigned long long)c[1]<<16|(unsigned long long)c[2]<<8|c[3])&0x1fffffULL;
        n=n<<32|((unsigned long long)c[4]<<24|(unsigned long long)c[5]<<16|(unsigned long long)c[6]<<8|c[7]);
        n%=1000000000000ULL;
        for(i=11;i>=0;i--) {
            digits[i]=(char)('0'+n%10);
            n/=10;
        }
        // "xxxx xxxx xxxx", как replace(/(\d{4})(?=\d)/g,'$1 ')
        for(i=0,j=0;i<12;i++) {
            if(i>0&&i%4==0)code[j++]=' ';
            code[j++]=digits[i];
        }
        code[j]=0;
    }

    mbedtls_platform_zeroize(shared,sizeof(shared));
    mbedtls_platform_zeroize(okm,sizeof(okm));
    mbedtls_platform_zeroize(c,sizeof(c));
    mbedtls_platform_zeroize(digits,sizeof(digits));
    mbedtls_ecp_point_free(&q);
    mbedtls_mpi_free(&z);
    mbedtls_mpi_free(&d);
    mbedtls_ecp_group_free(&grp);
    return e;
}
