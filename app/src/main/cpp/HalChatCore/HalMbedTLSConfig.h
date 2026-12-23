#ifndef HALMBEDTLSCONFIG_H
#define HALMBEDTLSCONFIG_H

//Конфиг mbedTLS 3.6 для HalChatCore: только то, что нужно HalVoiceE2EE (P-256 ECDH, SHA-256, HKDF, CTR-DRBG).
//Без MBEDTLS_HAVE_ASM: один ECDH на звонок.

//Случайные числа: энтропия ОС (getrandom / /dev/urandom, BCryptGenRandom на Windows) -> CTR-DRBG на AES
#define MBEDTLS_ENTROPY_C
#define MBEDTLS_CTR_DRBG_C
#define MBEDTLS_AES_C

//Хэши
#define MBEDTLS_MD_C
#define MBEDTLS_SHA256_C
#define MBEDTLS_HKDF_C

//Ключи
#define MBEDTLS_BIGNUM_C
#define MBEDTLS_ECP_C
#define MBEDTLS_ECDH_C
#define MBEDTLS_ECP_DP_SECP256R1_ENABLED
#define MBEDTLS_ECP_NIST_OPTIM

#endif
