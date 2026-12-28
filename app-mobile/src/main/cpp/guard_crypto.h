#ifndef KOREPLAY_GUARD_CRYPTO_H
#define KOREPLAY_GUARD_CRYPTO_H

#include <string.h>

// Minimal RSA PKCS#1 v1.5 verification (up to RSA-4096). Only verification is needed here: the issuing
// private key never leaves the release machine, so a plugin cannot be re-signed by anyone else.
namespace kp_guard {

namespace rsa {

const int kMaxLimbs = 128; // 128 * 32 = 4096-bit modulus

inline int compare(const unsigned int *left, const unsigned int *right, int limbs) {
    for (int i = limbs - 1; i >= 0; --i) {
        if (left[i] != right[i]) return left[i] < right[i] ? -1 : 1;
    }
    return 0;
}

inline void subtract(unsigned int *left, const unsigned int *right, int limbs) {
    unsigned long long borrow = 0;
    for (int i = 0; i < limbs; ++i) {
        unsigned long long diff = (unsigned long long) left[i] - right[i] - borrow;
        left[i] = (unsigned int) diff;
        borrow = (diff >> 32) & 1;
    }
}

inline bool isZero(const unsigned int *value, int limbs) {
    for (int i = 0; i < limbs; ++i) if (value[i] != 0) return false;
    return true;
}

inline void fromBigEndian(const unsigned char *bytes, int length, unsigned int *out, int limbs) {
    memset(out, 0, sizeof(unsigned int) * limbs);
    for (int i = 0; i < length; ++i) {
        int bit = (length - 1 - i) * 8;
        out[bit / 32] |= ((unsigned int) bytes[i]) << (bit % 32);
    }
}

inline void toBigEndian(const unsigned int *value, int limbs, unsigned char *out, int length) {
    for (int i = 0; i < length; ++i) {
        int bit = (length - 1 - i) * 8;
        out[i] = (unsigned char) ((value[bit / 32] >> (bit % 32)) & 0xff);
    }
}

inline void multiply(const unsigned int *left, const unsigned int *right, int limbs, unsigned int *product) {
    memset(product, 0, sizeof(unsigned int) * limbs * 2);
    for (int i = 0; i < limbs; ++i) {
        unsigned long long carry = 0;
        for (int j = 0; j < limbs; ++j) {
            unsigned long long current = (unsigned long long) product[i + j]
                + (unsigned long long) left[i] * right[j] + carry;
            product[i + j] = (unsigned int) current;
            carry = current >> 32;
        }
        product[i + limbs] = (unsigned int) carry;
    }
}

// Binary long division: shift the product bit by bit and subtract the modulus when it fits.
inline void reduce(const unsigned int *product, int limbs, const unsigned int *modulus, unsigned int *out) {
    unsigned int remainder[kMaxLimbs + 1];
    memset(remainder, 0, sizeof(remainder));
    for (int bit = limbs * 64 - 1; bit >= 0; --bit) {
        unsigned int carry = (product[bit / 32] >> (bit % 32)) & 1u;
        for (int i = 0; i <= limbs; ++i) {
            unsigned int next = remainder[i] >> 31;
            remainder[i] = (remainder[i] << 1) | carry;
            carry = next;
        }
        if (remainder[limbs] != 0 || compare(remainder, modulus, limbs) >= 0) {
            subtract(remainder, modulus, limbs);
            remainder[limbs] = 0;
        }
    }
    memcpy(out, remainder, sizeof(unsigned int) * limbs);
}

inline void multiplyModulo(const unsigned int *left, const unsigned int *right, const unsigned int *modulus,
                           unsigned int *product, unsigned int *out, int limbs) {
    multiply(left, right, limbs, product);
    reduce(product, limbs, modulus, out);
}

}  // namespace rsa

// Verifies a PKCS#1 v1.5 SHA-256 signature. modulus/exponent describe the issuing key.
inline bool verifyRsaSignature(const unsigned char *modulusBytes, int modulusLength, unsigned int exponent,
                               const unsigned char *signature, int signatureLength, const unsigned char *hash32) {
    if (modulusLength < 256 || signatureLength != modulusLength || modulusLength > rsa::kMaxLimbs * 4 || modulusLength % 4 != 0) return false;

    const int limbs = modulusLength / 4;
    const size_t bytes = static_cast<size_t>(modulusLength);
    unsigned int modulus[rsa::kMaxLimbs];
    unsigned int signatureValue[rsa::kMaxLimbs];
    unsigned int result[rsa::kMaxLimbs];
    unsigned int accumulator[rsa::kMaxLimbs];
    unsigned int base[rsa::kMaxLimbs];
    unsigned int product[rsa::kMaxLimbs * 2];

    rsa::fromBigEndian(modulusBytes, modulusLength, modulus, limbs);
    rsa::fromBigEndian(signature, signatureLength, signatureValue, limbs);
    if (rsa::isZero(modulus, limbs) || rsa::compare(signatureValue, modulus, limbs) >= 0) return false;

    // accumulator = 1, base = signature; square-and-multiply over the public exponent.
    memset(accumulator, 0, bytes);
    accumulator[0] = 1;
    memcpy(base, signatureValue, bytes);
    int highest = 31;
    while (highest > 0 && ((exponent >> highest) & 1u) == 0) --highest;
    for (int bit = highest; bit >= 0; --bit) {
        rsa::multiplyModulo(accumulator, accumulator, modulus, product, result, limbs);
        memcpy(accumulator, result, bytes);
        if (((exponent >> bit) & 1u) != 0) {
            rsa::multiplyModulo(accumulator, base, modulus, product, result, limbs);
            memcpy(accumulator, result, bytes);
        }
    }

    unsigned char encoded[rsa::kMaxLimbs * 4];
    rsa::toBigEndian(accumulator, limbs, encoded, modulusLength);

    // EM = 0x00 0x01 0xFF... 0x00 || DigestInfo(SHA-256) || hash
    static const unsigned char digestInfo[] = {
        0x30, 0x31, 0x30, 0x0d, 0x06, 0x09, 0x60, 0x86, 0x48, 0x01, 0x65, 0x03, 0x04, 0x02, 0x01, 0x05, 0x00, 0x04, 0x20
    };
    if (encoded[0] != 0x00 || encoded[1] != 0x01) return false;
    int offset = 2;
    while (offset < modulusLength && encoded[offset] == 0xff) ++offset;
    if (offset < 10) return false;
    if (offset >= modulusLength || encoded[offset] != 0x00) return false;
    ++offset;
    if (modulusLength - offset != (int) sizeof(digestInfo) + 32) return false;
    if (memcmp(encoded + offset, digestInfo, sizeof(digestInfo)) != 0) return false;
    return memcmp(encoded + offset + sizeof(digestInfo), hash32, 32) == 0;
}

}  // namespace kp_guard

#endif
